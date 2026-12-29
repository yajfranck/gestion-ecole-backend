package com.galactique.gestionecole;

import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.*;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.*;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.support.MailMessages;

@SpringBootTest(properties={"management.health.mail.enabled=false","spring.datasource.url=jdbc:h2:mem:student_details_reports;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc @ActiveProfiles("local")
class StudentDetailsAndReportsTests {
    private static final EmployeeActor ACTOR=new EmployeeActor("admin-tech");
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;
    @Autowired EstablishmentRepository schools;@Autowired LicenseApplicationService licenses;@Autowired AcademicYearRepository years;
    @Autowired StudentRepository students;@Autowired SchoolCatalogApplicationService catalog;@Autowired TuitionApplicationService tuition;
    @Autowired TuitionRepository fees;@Autowired PaymentScheduleManager schedules;@Autowired TuitionPaymentMethodProvisioningService methods;
    @Autowired com.galactique.gestionecole.enrollments.domain.EnrollmentRepository enrollments;
    @MockitoBean JavaMailSender mailSender;

    @org.junit.jupiter.api.BeforeEach
    void createRealMessages() { MailMessages.createRealMessages(mailSender); }
    private static RequestPostProcessor admin(String... only) {
        String[] permissions=only.length>0?only:new String[]{"can_student_read","can_student_create","can_student_update","can_student_health_read","can_guardian_link","can_guardian_read","can_guardian_update","can_tuition_read","can_payment_record","can_payment_refund","can_payment_schedule_read","can_student_report_read","can_enrollment_create"};
        return user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
    }
    private record Fixture(UUID school,UUID year,Student student,UUID classId,UUID room,StudentFeeCharge charge,UUID type) {
        String base(){return "/api/v1/establishments/"+school;}
        String yearBase(){return base()+"/school-years/"+year;}
        String studentBase(){return yearBase()+"/students/"+student.id();}
        String reports(){return yearBase()+"/reports/students";}
        String guardians(){return base()+"/students/"+student.id()+"/guardians";}
    }
    private Fixture fixture() {
        var school=LicensedEstablishmentFixture.create(schools,licenses,"DET-"+UUID.randomUUID().toString().substring(0,8),"Details School");
        methods.provision(school.id());
        var year=years.save(school.id(),"2026-27",LocalDate.of(2026,1,1),LocalDate.of(2027,12,31));
        var cl=catalog.createClass(school.id(),new CreateSchoolClassCommand("6","Sixième",null),ACTOR);
        var room=catalog.createClassroom(school.id(),year.id(),cl.id(),"A","Sixième A",40,ACTOR);
        var student=students.save(school.id(),"Report","Student");
        var type=tuition.createFeeType(school.id(),"TEST","Test tuition",ACTOR);
        var fee=tuition.createFee(school.id(),year.id(),new CreateTuitionFeeCommand("Scolarité",new BigDecimal("100"),"USD",LocalDate.of(2026,1,1),type.id(),null,null,null),ACTOR).fee();
        var charge=fees.saveCharge(fee,student);schedules.ensureLegacy(charge,ACTOR.username());
        return new Fixture(school.id(),year.id(),student,cl.id(),room.id(),charge,type.id());
    }
    private ResultActions pay(Fixture f,String method,String description,String key) throws Exception {
        Map<String,Object> body=new HashMap<>();body.put("amount",30);body.put("paymentMethodCode",method);if(description!=null)body.put("description",description);
        var req=post(f.studentBase()+"/tuition-fees/"+f.charge().id()+"/payments").with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if(key!=null)req.header("Idempotency-Key",key);return mvc.perform(req);
    }
    @Test void healthNotesCanBeSavedPreservedEditedAndClearedWithinStudentScope() throws Exception {
        var f=fixture();var other=fixture();
        var result=mvc.perform(post(f.base()+"/students").with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"firstName\":\"A\",\"lastName\":\"B\",\"healthNotes\":\"  Allergie arachide\\nTraitement prescrit  \"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.healthNotes").value("Allergie arachide\nTraitement prescrit")).andReturn();
        String id=JsonPath.read(result.getResponse().getContentAsString(),"$.id");
        mvc.perform(patch(f.base()+"/students/"+id).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"lastName\":\"New\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.healthNotes").value("Allergie arachide\nTraitement prescrit"));
        mvc.perform(get(f.base()+"/students/"+id).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.healthNotes").value("Allergie arachide\nTraitement prescrit"));
        mvc.perform(get(f.base()+"/students/"+id).with(admin("can_student_read"))).andExpect(status().isOk()).andExpect(jsonPath("$.healthNotes").isEmpty());
        mvc.perform(get(f.base()+"/students").with(admin())).andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Allergie"))));
        mvc.perform(patch(f.base()+"/students/"+id).with(admin("can_student_update")).contentType(MediaType.APPLICATION_JSON).content("{\"healthNotes\":\"Remplacé\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(patch(f.base()+"/students/"+id).with(admin("can_student_update")).contentType(MediaType.APPLICATION_JSON).content("{\"firstName\":\"C\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.healthNotes").isEmpty());
        mvc.perform(get(other.base()+"/students/"+id).with(admin())).andExpect(status().isNotFound());
        mvc.perform(patch(f.base()+"/students/"+id).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"healthNotes\":\"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.healthNotes").isEmpty());
        mvc.perform(patch(f.base()+"/students/"+id).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("healthNotes","x".repeat(4001)))))
            .andExpect(status().isBadRequest());
    }
    @Test void civilStatusIsNormalizedEditableAndItsNationalNumberIsUniqueWithinTheSchool() throws Exception {
        var f=fixture();var other=fixture();
        String body="{\"firstName\":\"Awa\",\"lastName\":\"Ngo\",\"gender\":\"FEMALE\",\"placeOfBirth\":\" Douala \",\"nationalStudentNumber\":\"ce 24-001a\"}";
        var created=mvc.perform(post(f.base()+"/students").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.gender").value("FEMALE")).andExpect(jsonPath("$.placeOfBirth").value("Douala"))
            .andExpect(jsonPath("$.nationalStudentNumber").value("CE24-001A")).andReturn();
        String url=f.base()+"/students/"+JsonPath.<String>read(created.getResponse().getContentAsString(),"$.id");
        mvc.perform(post(f.base()+"/students").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NATIONAL_STUDENT_NUMBER_TAKEN"));
        mvc.perform(patch(f.base()+"/students/"+f.student().id()).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"nationalStudentNumber\":\"CE24-001A\"}"))
            .andExpect(status().isConflict());
        mvc.perform(post(other.base()+"/students").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mvc.perform(get(f.base()+"/students").param("search","ce24-001").with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(patch(url).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"firstName\":\"Awa Marie\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nationalStudentNumber").value("CE24-001A")).andExpect(jsonPath("$.gender").value("FEMALE"));
        mvc.perform(patch(url).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"nationalStudentNumber\":\"\",\"placeOfBirth\":\"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nationalStudentNumber").isEmpty()).andExpect(jsonPath("$.placeOfBirth").isEmpty());
        for(String invalid:List.of("{\"nationalStudentNumber\":\"A;B\"}","{\"nationalStudentNumber\":\"-1\"}","{\"gender\":\"X\"}"))
            mvc.perform(patch(url).with(admin()).contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
    }
    @Test void guardianContactAndRelationshipBelongToEachStudentAndDoNotLeakAcrossSchools() throws Exception {
        var first=fixture();var second=fixture();String email="guardian-"+UUID.randomUUID()+"@example.org";
        String id=null;
        for(var f:List.of(first,second)) {
            var request=Map.of("firstName","Jean","lastName","Test","email",email,"phone",f==first?"+237 111":"+237 222","postalAddress",f==first?"BP 10":"BP 20","relationship",f==first?"FATHER":"UNCLE");
            var result=mvc.perform(post(f.guardians()).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.guardian.relationship").value(request.get("relationship"))).andReturn();
            var current=JsonPath.<String>read(result.getResponse().getContentAsString(),"$.guardian.id");if(id==null)id=current;else assertEquals(id,current);
        }
        mvc.perform(put(first.guardians()+"/"+id).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"+237 333\",\"postalAddress\":\"BP 30\",\"relationship\":\"OTHER\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.relationship").value("OTHER"));
        mvc.perform(get(second.guardians()).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$[0].phone").value("+237 222"))
            .andExpect(jsonPath("$[0].postalAddress").value("BP 20")).andExpect(jsonPath("$[0].relationship").value("UNCLE"));
        mvc.perform(put(first.guardians()+"/"+id).with(admin("can_guardian_read")).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(put(first.guardians()+"/"+id).with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"relationship\":\"UNKNOWN\"}"))
            .andExpect(status().isBadRequest());
    }
    @Test void otherRequiresDescriptionOnSingleIdempotentBatchAndEnrollmentChannels() throws Exception {
        var f=fixture();
        pay(f,"OTHER",null,null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_DESCRIPTION_REQUIRED"));
        pay(f,"OTHER","   ","key").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_DESCRIPTION_REQUIRED"));
        mvc.perform(post(f.studentBase()+"/payment-batches").with(admin()).header("Idempotency-Key","batch").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":10,\"currency\":\"USD\",\"paymentMethodCode\":\"OTHER\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_DESCRIPTION_REQUIRED"));
        mvc.perform(post(f.yearBase()+"/enrollments").with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("studentId",f.student().id(),"schoolClassId",f.classId(),"classroomId",f.room(),"acceptAdvance",true,"payments",List.of(Map.of("feeId",f.charge().feeId(),"amount",10,"paymentMethodCode","OTHER"))))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_DESCRIPTION_REQUIRED"));
        assertEquals(0,fees.sumPayments(f.charge().id()).signum());
        var paid=pay(f,"OTHER"," Chèque banque X ","valid").andExpect(status().isCreated()).andExpect(jsonPath("$.description").value("Chèque banque X")).andReturn();
        String payment=JsonPath.read(paid.getResponse().getContentAsString(),"$.id");
        mvc.perform(get(f.yearBase()+"/payments/"+payment+"/receipt").with(user("admin-tech").authorities(new SimpleGrantedAuthority("can_payment_receipt_read"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.description").value("Chèque banque X"));
        pay(f,"CASH",null,null).andExpect(status().isCreated());
        mvc.perform(post(f.studentBase()+"/payment-batches").with(admin()).header("Idempotency-Key","valid-batch").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":10,\"currency\":\"USD\",\"paymentMethodCode\":\"OTHER\",\"description\":\"Compensation\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.payments[0].description").value("Compensation"));
        mvc.perform(post(f.yearBase()+"/enrollments").with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("studentId",f.student().id(),"schoolClassId",f.classId(),"classroomId",f.room(),"payments",List.of(Map.of("feeId",f.charge().feeId(),"amount",30,"paymentMethodCode","OTHER","description","Chèque numéro 2"))))))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.payments[0].description").value("Chèque numéro 2"));
        assertEquals(new BigDecimal("100.00"),fees.sumPayments(f.charge().id()));
    }
    @Test void reportsFilterClassesReasonsMethodsAndPaymentStatesUsingNetRefundedAmounts() throws Exception {
        var f=fixture();var other=fixture();enrollments.save(f.school(),f.student().id(),f.year(),f.classId(),f.room(),false,ACTOR.username());
        var result=pay(f,"OTHER","Chèque banque X",null).andExpect(status().isCreated()).andReturn();String payment=JsonPath.read(result.getResponse().getContentAsString(),"$.id");
        mvc.perform(post(f.yearBase()+"/payments/"+payment+"/reversals").with(admin()).header("Idempotency-Key","refund").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10,\"kind\":\"REFUND\",\"reason\":\"Correction\"}"))
            .andExpect(status().isCreated());
        mvc.perform(get(f.reports()).with(admin()).param("schoolClassId",f.classId().toString()).param("paymentMethodCode","OTHER").param("paymentReason","Chèque").param("paymentStatus","PARTIALLY_PAID"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.totalStudents").value(1))
            .andExpect(jsonPath("$.content[0].className").value("Sixième")).andExpect(jsonPath("$.content[0].paid").value(20))
            .andExpect(jsonPath("$.content[0].remaining").value(80)).andExpect(jsonPath("$.totals[0].filteredPaid").value(20));
        mvc.perform(get(f.reports()).with(admin()).param("paymentMethodCode","CASH")).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(other.reports()).with(admin()).param("studentId",f.student().id().toString())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(f.reports()).with(admin("can_student_read","can_tuition_read"))).andExpect(status().isForbidden());
    }
    @Test void reportsPaginateWithoutDuplicatingTotalsAndCsvProtectsFormulaNames() throws Exception {
        var f=fixture();pay(f,"CASH",null,null).andExpect(status().isCreated());pay(f,"CASH",null,null).andExpect(status().isCreated());
        students.updateProfile(f.student().id(),f.school(),"=SUM(1)","Test");students.save(f.school(),"No fee","Student");
        mvc.perform(get(f.reports()).with(admin()).param("size","1")).andExpect(status().isOk()).andExpect(jsonPath("$.content",hasSize(1)))
            .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totals[0].amount").value(100)).andExpect(jsonPath("$.totals[0].paid").value(60));
        var csv=mvc.perform(get(f.reports()+"/export").with(admin())).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv")).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("'"+"=SUM(1)"));assertFalse(csv.contains("healthNotes"));
        mvc.perform(get(f.reports()).with(admin()).param("from","2027-01-02").param("to","2027-01-01")).andExpect(status().isBadRequest());
        mvc.perform(get(f.reports()).with(admin()).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(f.reports()).with(admin()).param("paymentStatus","INVALID")).andExpect(status().isBadRequest());
    }
    @Test void reportsDownloadAsPdfWithTheSameScopeTotalsAndPermissionsAsTheCsv() throws Exception {
        var f=fixture();pay(f,"CASH",null,null).andExpect(status().isCreated());pay(f,"CASH",null,null).andExpect(status().isCreated());
        var response=mvc.perform(get(f.reports()+"/export/pdf").with(admin())).andExpect(status().isOk())
            .andExpect(content().contentType(org.springframework.http.MediaType.APPLICATION_PDF))
            .andExpect(header().string("Cache-Control",containsString("no-store")))
            .andExpect(header().string("Content-Disposition",containsString("attachment")))
            .andExpect(header().string("Content-Disposition",containsString(".pdf")))
            .andReturn().getResponse();
        byte[] pdf=response.getContentAsByteArray();
        assertTrue(pdf.length>1000,"PDF anormalement petit : "+pdf.length+" octets");
        var reader=new org.openpdf.text.pdf.PdfReader(pdf);
        try {
            String text=new org.openpdf.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1)
                .replace('\u202f',' ').replace('\u00a0',' ').replaceAll("\\s+"," ");
            assertTrue(text.contains("RAPPORT ÉLÈVES"),()->text);
            assertTrue(text.contains(f.student().studentNumber()),()->text);
            assertTrue(text.contains("admin-tech"),()->text);
            // Les totaux imprimés doivent reproduire ceux du JSON : ils sont agrégés
            // depuis les lignes exportées, pas relus par une seconde requête.
            assertTrue(text.contains("100,00"),()->"Total facturé absent\n"+text);
            assertTrue(text.contains("60,00"),()->"Total payé absent\n"+text);
            // Un rapport imprimé doit dire ce qu'il montre.
            assertTrue(text.contains("Aucun filtre"),()->text);
            // Aucune donnée personnelle hors contrat ne doit apparaître.
            assertFalse(text.contains("healthNotes"),()->text);
        } finally { reader.close(); }
        // Mêmes contrôles que le CSV : permission, périmètre établissement, filtres.
        mvc.perform(get(f.reports()+"/export/pdf").with(admin("can_student_read","can_tuition_read"))).andExpect(status().isForbidden());
        var other=fixture();
        mvc.perform(get(other.reports()+"/export/pdf").with(admin()).param("studentId",f.student().id().toString()))
            .andExpect(status().isOk());
        mvc.perform(get(f.reports()+"/export/pdf").with(admin()).param("paymentStatus","INVALID")).andExpect(status().isBadRequest());
        mvc.perform(get(f.base()+"/school-years/"+UUID.randomUUID()+"/reports/students/export/pdf").with(admin()))
            .andExpect(status().isNotFound());
    }
}

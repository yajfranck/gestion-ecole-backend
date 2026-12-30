package com.galactique.gestionecole.tuition.api;

import static com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.application.*;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:fee_collection_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class FeeCollectionControllerTests {
    private static final EmployeeActor ACTOR=new EmployeeActor("admin-tech");
    private static final String[] CASHIER={"can_payment_record","can_tuition_read"};
    private static final String[] MANAGER={"can_payment_record","can_tuition_read","can_tuition_create","can_payment_schedule_override",
        "can_payment_schedule_read","can_payment_plan_create","can_payment_plan_read","can_enrollment_create","can_student_read"};
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired EstablishmentRepository schools;
    @Autowired LicenseApplicationService licenses;
    @Autowired AcademicYearRepository years;
    @Autowired SchoolCatalogApplicationService catalog;
    @Autowired StudentRepository students;
    @Autowired TuitionApplicationService tuition;
    @Autowired TuitionRepository fees;
    @TestConfiguration static class TimeConfiguration {
        @Bean @Primary Clock testCollectionClock() { return Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"),ZoneOffset.UTC); }
    }
    private UUID school,year,classId,otherClass,student;
    private int sequence;

    @BeforeEach void school() {
        var created=LicensedEstablishmentFixture.create(schools,licenses,"COL-"+UUID.randomUUID().toString().substring(0,8),"Collection School");
        school=created.id();
        jdbc.update("UPDATE platform_licenses SET valid_from=? WHERE establishment_id=?",java.sql.Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),school);
        year=years.save(school,"2026-2027",LocalDate.of(2026,9,1),LocalDate.of(2027,6,30)).id();
        classId=catalog.createClass(school,new CreateSchoolClassCommand("6","Sixième",null),ACTOR).id();
        otherClass=catalog.createClass(school,new CreateSchoolClassCommand("5","Cinquième",null),ACTOR).id();
        catalog.createClassroom(school,year,classId,"A","Sixième A",40,ACTOR);
        student=students.save(school,"Awa","Diallo").id();
        tuition.replacePaymentMethods(school,List.of(new TuitionApplicationService.PaymentMethodInput("CASH","Espèces")),ACTOR);
    }
    private static RequestPostProcessor as(String... permissions) {
        return user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
    }
    private String base() { return "/api/v1/establishments/"+school; }
    private String yearBase() { return base()+"/school-years/"+year; }
    private UUID type(DefaultTuitionFeeType type) { return fees.saveFeeType(new TuitionFeeTypeDraft(school,type.code(),type.label(),true)).id(); }
    private UUID fee(UUID type,String name,String amount) {
        return tuition.createFee(school,year,new CreateTuitionFeeCommand(name,new BigDecimal(amount),"XAF",LocalDate.of(2027,6,30),type,null,null,null),ACTOR).fee().id();
    }
    private ResultActions send(String url,Map<String,Object> body,String... permissions) throws Exception {
        return mvc.perform(post(url).with(as(permissions)).header("Idempotency-Key","key-"+(++sequence)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
    private ResultActions form(UUID type,UUID student) throws Exception {
        var request=get(yearBase()+"/fee-collections/form").param("feeTypeId",type.toString()).with(as(CASHIER));
        return mvc.perform(student==null?request:request.param("studentId",student.toString()));
    }
    private Map<String,Object> collection(UUID type,UUID fee,String amount) {
        Map<String,Object> body=new LinkedHashMap<>();
        body.put("studentId",student);body.put("feeTypeId",type);
        if(fee!=null) { body.put("feeId",fee); }
        body.put("amount",new BigDecimal(amount));body.put("paymentMethodCode","CASH");
        return body;
    }
    private static PaymentPlanTerms tranches(PartialPaymentPolicy policy,DiscountOffer offer) {
        return new PaymentPlanTerms(Mode.INSTALLMENTS,ChargeMode.ANNUAL,null,null,false,null,null,false,false,List.of(
            new Item("Tranche 1",new Value(null,new BigDecimal("50"),null),new DateRule(Anchor.FIXED,LocalDate.of(2026,12,15),null),false,5),
            new Item("Tranche 2",new Value(null,new BigDecimal("50"),null),new DateRule(Anchor.FIXED,LocalDate.of(2027,2,15),null),false,5)),
            null,null,null,null,null,5,policy,offer);
    }
    private ResultActions plan(UUID type,String name,PaymentPlanTerms terms,List<UUID> classes,List<UUID> targets) throws Exception {
        return send(base()+"/payment-plans",Map.of("feeTypeId",type,"name",name,"defaultPlan",true,"terms",terms,"schoolClassIds",classes,"studentIds",targets),MANAGER);
    }
    private ResultActions enroll(UUID id) throws Exception {
        return send(yearBase()+"/enrollments",Map.of("studentId",id,"schoolClassId",classId),MANAGER);
    }

    @Test void aModelTargetsSeveralClassesOrNamedStudentsAndTheNamedStudentWins() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        plan(type,"Classes",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(classId,otherClass),List.of()).andExpect(status().isCreated())
            .andExpect(jsonPath("$.schoolClassIds",containsInAnyOrder(classId.toString(),otherClass.toString()))).andExpect(jsonPath("$.schoolClassId").value(nullValue()));
        plan(type,"Élève",tranches(PartialPaymentPolicy.REFUSED,null),List.of(),List.of(student)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.studentIds[0]").value(student.toString()));
        plan(type,"Doublon",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(otherClass,classId),List.of()).andExpect(status().isConflict());
        UUID second=students.save(school,"Koffi","Mensah").id();
        enroll(student).andExpect(status().isCreated());enroll(second).andExpect(status().isCreated());
        fee(type,"Scolarité","1000");
        form(type,student).andExpect(status().isOk()).andExpect(jsonPath("$.options[0].allowedPlans[0].name").value("Élève"))
            .andExpect(jsonPath("$.options[0].partialPaymentPolicy").value("REFUSED")).andExpect(jsonPath("$.options[0].expectedAmount").value(500));
        form(type,second).andExpect(jsonPath("$.options[0].allowedPlans[0].name").value("Classes")).andExpect(jsonPath("$.options[0].partialPaymentPolicy").value("ALLOWED"));
    }

    @Test void aModelCreatedAfterTheChargeIsProposedAndAppliedAtCollection() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        form(type,student).andExpect(jsonPath("$.options[0].chargeId").value(notNullValue())).andExpect(jsonPath("$.options[0].installments",hasSize(1)));
        String plan=JsonPath.read(plan(type,"Deux tranches",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of()).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString(),"$.id");
        form(type,student).andExpect(jsonPath("$.options[0].selectedPlanId").value(plan)).andExpect(jsonPath("$.options[0].chargeId").value(notNullValue()))
            .andExpect(jsonPath("$.options[0].expectedAmount").value(500)).andExpect(jsonPath("$.options[0].installments",hasSize(2)))
            .andExpect(jsonPath("$.options[0].installments[1].label").value("Tranche 2"));
        // Consulter le formulaire n'engage rien.
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_schedules WHERE student_id=? AND plan_id IS NOT NULL",Integer.class,student));
        var request=collection(type,fee,"500");request.put("paymentPlanId",plan);
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(500));
        form(type,student).andExpect(jsonPath("$.options[0].installments",hasSize(1))).andExpect(jsonPath("$.options[0].installments[0].label").value("Tranche 2"))
            .andExpect(jsonPath("$.options[0].installments[0].dueOn").value("2027-02-15")).andExpect(jsonPath("$.options[0].expectedAmount").value(500));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_financial_events WHERE student_id=? AND kind='PLAN_CHANGED'",Integer.class,student));
        assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT amount FROM student_fee_charges WHERE student_id=?",BigDecimal.class,student));
        assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(amount) FROM student_payment_installments WHERE student_id=? AND lifecycle='ACTIVE'",BigDecimal.class,student));
        // Le même modèle reste accepté pour la suite.
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
    }

    @Test void aChargeAlreadyPaidInPartKeepsItsOriginalTerms() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        send(yearBase()+"/fee-collections",collection(type,fee,"300"),CASHIER).andExpect(status().isCreated());
        String plan=JsonPath.read(plan(type,"Tardif",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of()).andReturn().getResponse().getContentAsString(),"$.id");
        form(type,student).andExpect(jsonPath("$.options[0].allowedPlans",hasSize(0))).andExpect(jsonPath("$.options[0].expectedAmount").value(700));
        var request=collection(type,fee,"200");request.put("paymentPlanId",plan);
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,student));
    }

    @Test void severalModelsWithoutDefaultMustBeChosenForAnOpenCharge() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        enroll(student).andExpect(status().isCreated());
        fee(type,"Scolarité","1000");
        for(String name:List.of("Classe A","Classe B")) {
            send(base()+"/payment-plans",Map.of("feeTypeId",type,"name",name,"defaultPlan",false,"terms",tranches(PartialPaymentPolicy.ALLOWED,null),
                "schoolClassIds",List.of(),"studentIds",List.of()),MANAGER).andExpect(status().isCreated());
        }
        String body=form(type,student).andExpect(jsonPath("$.options[0].selectionRequired").value(true)).andExpect(jsonPath("$.options[0].allowedPlans",hasSize(2)))
            .andExpect(jsonPath("$.options[0].balance").value(nullValue())).andReturn().getResponse().getContentAsString();
        String chosen=JsonPath.read(body,"$.options[0].allowedPlans[1].id");
        mvc.perform(get(yearBase()+"/fee-collections/form").param("feeTypeId",type.toString()).param("studentId",student.toString()).param("paymentPlanId",chosen).with(as(CASHIER)))
            .andExpect(jsonPath("$.options[0].selectedPlanId").value(chosen)).andExpect(jsonPath("$.options[0].installments",hasSize(2)));
    }

    @Test void overlappingDefaultModelsAreOfferedInsteadOfBlockingEnrollment() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        plan(type,"Deux classes",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(classId,otherClass),List.of()).andExpect(status().isCreated());
        String narrow=JsonPath.read(plan(type,"Une classe",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(classId),List.of()).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString(),"$.id");
        UUID fee=fee(type,"Scolarité","1000");
        String preview=yearBase()+"/enrollment-finance/preview";
        send(preview,Map.of("studentId",student,"schoolClassId",classId),MANAGER).andExpect(status().isOk())
            .andExpect(jsonPath("$.fees[0].selectionRequired").value(true)).andExpect(jsonPath("$.fees[0].allowedPlans",hasSize(2))).andExpect(jsonPath("$.fees[0].calculation").value(nullValue()));
        // Un élève pas encore enregistré obtient le même aperçu que le nouvel élève enregistré.
        send(preview,Map.of("schoolClassId",classId),MANAGER).andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(nullValue()))
            .andExpect(jsonPath("$.fees[0].selectionRequired").value(true)).andExpect(jsonPath("$.fees[0].allowedPlans",hasSize(2)));
        // Hors du recoupement, le défaut s'applique toujours seul.
        send(preview,Map.of("studentId",student,"schoolClassId",otherClass),MANAGER).andExpect(jsonPath("$.fees[0].selectionRequired").value(false));
        enroll(student).andExpect(status().isBadRequest());
        send(yearBase()+"/enrollments",Map.of("studentId",student,"schoolClassId",classId,
            "financialSelections",List.of(Map.of("feeId",fee,"paymentPlanId",narrow))),MANAGER).andExpect(status().isCreated());
        form(type,student).andExpect(jsonPath("$.options[0].selectedPlanId").value(narrow));
    }

    @Test void overlappingDefaultModelsAreChosenAtCollectionForAnEnrolledStudent() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        enroll(student).andExpect(status().isCreated());
        UUID second=students.save(school,"Koffi","Mensah").id();
        plan(type,"Fratrie A",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of(student)).andExpect(status().isCreated());
        plan(type,"Fratrie B",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of(student,second)).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        String chosen=JsonPath.read(form(type,student).andExpect(status().isOk()).andExpect(jsonPath("$.options[0].selectionRequired").value(true))
            .andExpect(jsonPath("$.options[0].allowedPlans",hasSize(2))).andReturn().getResponse().getContentAsString(),"$.options[0].allowedPlans[0].id");
        var request=collection(type,fee,"500");request.put("paymentPlanId",chosen);
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(500));
    }

    @Test void aModelLinkedToAFeeExtendsItToItsNewClassesAndChargesTheirStudents() throws Exception {
        UUID type=type(DefaultTuitionFeeType.REGISTRATION);
        UUID sixth=student,fifth=students.save(school,"Koffi","Mensah").id();
        catalog.createClassroom(school,year,otherClass,"A","Cinquième A",40,ACTOR);
        enroll(sixth).andExpect(status().isCreated());
        send(yearBase()+"/enrollments",Map.of("studentId",fifth,"schoolClassId",otherClass),MANAGER).andExpect(status().isCreated());
        UUID fee=tuition.createFee(school,year,new CreateTuitionFeeCommand("Inscription",new BigDecimal("1000"),"XAF",LocalDate.of(2027,6,30),type,otherClass,null,null),ACTOR).fee().id();
        form(type,sixth).andExpect(jsonPath("$.options",hasSize(0)));
        Map<String,Object> request=new LinkedHashMap<>(Map.of("feeTypeId",type,"feeId",fee,"academicYearId",year,"name","Inscription","defaultPlan",true,
            "terms",tranches(PartialPaymentPolicy.ALLOWED,null),"schoolClassIds",List.of(otherClass,classId)));
        send(base()+"/payment-plans",request,"can_payment_plan_create").andExpect(status().isForbidden());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE fee_id=?",Integer.class,fee));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_plans WHERE fee_id=?",Integer.class,fee));

        send(base()+"/payment-plans",request,"can_payment_plan_create","can_tuition_create").andExpect(status().isCreated());
        form(type,sixth).andExpect(jsonPath("$.options[0].chargeId").value(notNullValue())).andExpect(jsonPath("$.options[0].balance").value(1000))
            .andExpect(jsonPath("$.options[0].installments",hasSize(2)));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE fee_id=?",Integer.class,fee));
    }

    @Test void aModelCannotTargetAStudentOfAnotherSchool() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        var foreign=LicensedEstablishmentFixture.create(schools,licenses,"FOR-"+UUID.randomUUID().toString().substring(0,8),"Foreign School");
        UUID outsider=students.save(foreign.id(),"Autre","Ecole").id();
        plan(type,"Interdit",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of(outsider)).andExpect(status().isNotFound());
        send(yearBase()+"/fee-collections",new LinkedHashMap<>(Map.of("studentId",outsider,"feeTypeId",type,"feeId",UUID.randomUUID(),"amount",1,"paymentMethodCode","CASH")),CASHIER)
            .andExpect(status().isNotFound());
    }

    @Test void aRefusingModelRejectsAPartialPaymentOnEveryChannel() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        plan(type,"Strict",tranches(PartialPaymentPolicy.REFUSED,null),List.of(),List.of()).andExpect(status().isCreated());
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        var request=collection(type,fee,"499.99");request.put("derogationReason","Accord de la direction");
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PARTIAL_PAYMENT_REFUSED")).andExpect(jsonPath("$.expectedAmount").value(500)).andExpect(jsonPath("$.currency").value("XAF"));
        send(yearBase()+"/students/"+student+"/payment-batches",Map.of("amount",100,"currency","XAF","paymentMethodCode","CASH"),MANAGER)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARTIAL_PAYMENT_REFUSED"));
        String charge=JsonPath.read(form(type,student).andReturn().getResponse().getContentAsString(),"$.options[0].chargeId");
        send(yearBase()+"/students/"+student+"/tuition-fees/"+charge+"/payments",Map.of("amount",100,"paymentMethodCode","CASH"),MANAGER)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARTIAL_PAYMENT_REFUSED"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,student));
        send(yearBase()+"/fee-collections",collection(type,fee,"500"),CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(500));
    }

    @Test void aDerogationNeedsItsPermissionAReasonAndIsTraced() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        plan(type,"Souple",tranches(PartialPaymentPolicy.DEROGATION_REQUIRED,null),List.of(),List.of()).andExpect(status().isCreated());
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        var request=collection(type,fee,"200");
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_DEROGATION_REQUIRED"));
        request.put("derogationReason","Accord de la direction");
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isForbidden());
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated()).andExpect(jsonPath("$.totalPaid").value(200));
        assertEquals("Accord de la direction",jdbc.queryForObject("SELECT reason FROM tuition_financial_events WHERE student_id=? AND kind='PARTIAL_PAYMENT_DEROGATION'",String.class,student));
        // La tranche entamée n'attend plus que son reste.
        form(type,student).andExpect(jsonPath("$.options[0].expectedAmount").value(300));
        send(yearBase()+"/fee-collections",collection(type,fee,"300"),CASHIER).andExpect(status().isCreated());
    }

    private BigDecimal paidOn(String label) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(a.amount),0) FROM tuition_payment_allocations a JOIN student_payment_installments i ON i.id=a.installment_id WHERE i.student_id=? AND i.label=?",BigDecimal.class,student,label);
    }

    @Test void payingALaterInstallmentFirstNeedsADerogationEvenWithAFlexibleModel() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        plan(type,"Souple",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(),List.of()).andExpect(status().isCreated());
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        // La tranche 1 est entamée, sans être soldée.
        send(yearBase()+"/fee-collections",collection(type,fee,"200"),CASHIER).andExpect(status().isCreated());
        var request=collection(type,fee,"500");request.put("installmentOrders",List.of(1));
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSTALLMENT_ORDER_DEROGATION_REQUIRED"));
        request.put("derogationReason","Accord de la direction");
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isForbidden());
        var tooMuch=new LinkedHashMap<>(request);tooMuch.put("amount",600);
        send(yearBase()+"/fee-collections",tooMuch,MANAGER).andExpect(status().isConflict());
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(300));
        assertEquals(0,new BigDecimal("200").compareTo(paidOn("Tranche 1")));
        assertEquals(0,new BigDecimal("500").compareTo(paidOn("Tranche 2")));
        assertEquals("Accord de la direction",jdbc.queryForObject("SELECT reason FROM tuition_financial_events WHERE student_id=? AND kind='INSTALLMENT_ORDER_DEROGATION'",String.class,student));
        form(type,student).andExpect(jsonPath("$.options[0].installments",hasSize(1))).andExpect(jsonPath("$.options[0].installments[0].label").value("Tranche 1"))
            .andExpect(jsonPath("$.options[0].expectedAmount").value(300));
        // Une tranche déjà soldée ne peut plus être désignée ; la première, si.
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isConflict());
        var rest=collection(type,fee,"300");rest.put("installmentOrders",List.of(0));
        send(yearBase()+"/fee-collections",rest,CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
    }

    @Test void aChosenInstallmentIsFoundWhenTheModelIsAppliedAtCollection() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        String plan=JsonPath.read(plan(type,"Strict",tranches(PartialPaymentPolicy.REFUSED,null),List.of(),List.of()).andReturn().getResponse().getContentAsString(),"$.id");
        var request=collection(type,fee,"400");
        request.put("paymentPlanId",plan);request.put("installmentOrders",List.of(1));request.put("derogationReason","Accord");
        // La dérogation d'ordre ne lève pas l'interdiction des versements partiels.
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PARTIAL_PAYMENT_REFUSED"));
        request.put("amount",500);
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated());
        assertEquals(0,new BigDecimal("500").compareTo(paidOn("Tranche 2")));
    }

    @Test void aProposedDiscountIsAppliedOnceAndOnlyWhenChosen() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        var offer=new DiscountOffer("Famille nombreuse",new Value(null,new BigDecimal("10"),null),LocalDate.of(2026,12,31),false);
        plan(type,"Remise",tranches(PartialPaymentPolicy.ALLOWED,offer),List.of(),List.of()).andExpect(status().isCreated());
        enroll(student).andExpect(status().isCreated());
        UUID fee=fee(type,"Scolarité","1000");
        form(type,student).andExpect(jsonPath("$.options[0].discountProposal.amount").value(100)).andExpect(jsonPath("$.options[0].net").value(1000));
        var request=collection(type,fee,"500");request.put("applyProposedDiscount",true);
        var first=mvc.perform(post(yearBase()+"/fee-collections").with(as(CASHIER)).header("Idempotency-Key","discount").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.discount").value(100)).andExpect(jsonPath("$.net").value(900)).andExpect(jsonPath("$.balance").value(400)).andReturn();
        var replay=mvc.perform(post(yearBase()+"/fee-collections").with(as(CASHIER)).header("Idempotency-Key","discount").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isCreated()).andReturn();
        assertEquals(first.getResponse().getContentAsString(),replay.getResponse().getContentAsString());
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isConflict());
        form(type,student).andExpect(jsonPath("$.options[0].discountProposal").value(nullValue()));
        assertEquals(new BigDecimal("900.00"),jdbc.queryForObject("SELECT SUM(amount) FROM student_payment_installments WHERE student_id=?",BigDecimal.class,student));
    }

    @Test void aDiscountCanRequireADerogation() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        var offer=new DiscountOffer("Geste commercial",new Value(new BigDecimal("50"),null,null),null,true);
        plan(type,"Remise",tranches(PartialPaymentPolicy.ALLOWED,offer),List.of(),List.of()).andExpect(status().isCreated());
        enroll(student).andExpect(status().isCreated());
        var request=collection(type,fee(type,"Scolarité","1000"),"500");request.put("applyProposedDiscount",true);
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("DISCOUNT_DEROGATION_REQUIRED")).andExpect(jsonPath("$.discountAmount").value(50));
        request.put("derogationReason","Accord du fondateur");
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated()).andExpect(jsonPath("$.net").value(950));
    }

    @Test void otherFeesNeedADescriptionAndCanRepeatAcrossAndWithinStudents() throws Exception {
        UUID type=type(DefaultTuitionFeeType.OTHER);
        enroll(student).andExpect(status().isCreated());
        UUID second=students.save(school,"Koffi","Mensah").id();enroll(second).andExpect(status().isCreated());
        form(type,student).andExpect(jsonPath("$.descriptionRequired").value(true)).andExpect(jsonPath("$.customFeeAllowed").value(true)).andExpect(jsonPath("$.options",hasSize(0)));
        var request=collection(type,null,"15000");
        request.put("otherFee",Map.of("amount",15000,"currency","XAF"));
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FEE_DESCRIPTION_REQUIRED"));
        request.put("otherFee",Map.of("description","Achat de tenue","amount",15000,"currency","XAF"));
        send(yearBase()+"/fee-collections",request,CASHIER).andExpect(status().isForbidden());
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated());
        request.put("studentId",second);
        send(yearBase()+"/fee-collections",request,MANAGER).andExpect(status().isCreated());
        assertEquals(List.of("Achat de tenue","Achat de tenue (2)"),jdbc.queryForList("SELECT name FROM student_fee_charges WHERE student_id=? ORDER BY name",String.class,student));
        // Un frais commun de type Autres suit la même règle, et son nom reste unique pour l'année.
        var catalogFee=new LinkedHashMap<String,Object>(Map.of("name","APE","amount",2000,"currency","XAF","dueDate","2027-01-31","feeTypeId",type));
        send(yearBase()+"/tuition-fees",catalogFee,MANAGER).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FEE_DESCRIPTION_REQUIRED"));
        catalogFee.put("description","Association des parents d'élèves");
        send(yearBase()+"/tuition-fees",catalogFee,MANAGER).andExpect(status().isCreated()).andExpect(jsonPath("$.fee.description").value("Association des parents d'élèves"));
        send(yearBase()+"/tuition-fees",catalogFee,MANAGER).andExpect(status().isConflict());
    }

    @Test void preRegistrationIsCollectedBeforeEnrollmentAndKeptWhenTheStudentEnrolls() throws Exception {
        UUID type=type(DefaultTuitionFeeType.PRE_REGISTRATION);UUID fee=fee(type,"Préinscription","5000");
        form(type,null).andExpect(jsonPath("$.nextStep").value("IDENTIFY_STUDENT")).andExpect(jsonPath("$.studentCreationAllowed").value(true));
        form(type,student).andExpect(jsonPath("$.nextStep").value("COLLECT")).andExpect(jsonPath("$.options[0].balance").value(5000)).andExpect(jsonPath("$.options[0].chargeId").value(nullValue()));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id=?",Integer.class,student));
        send(yearBase()+"/fee-collections",collection(type,fee,"5000"),CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
        enroll(student).andExpect(status().isCreated());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id=?",Integer.class,student));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,student));
    }

    @Test void classPreRegistrationIsDueAsSoonAsTheClassIsChosenAndListedForTheCashDesk() throws Exception {
        UUID type=type(DefaultTuitionFeeType.PRE_REGISTRATION);
        UUID fee=tuition.createFee(school,year,new CreateTuitionFeeCommand("Préinscription 6e",new BigDecimal("5000"),"XAF",LocalDate.of(2027,6,30),type,classId,null,null),ACTOR).fee().id();
        tuition.createFee(school,year,new CreateTuitionFeeCommand("Préinscription 5e",new BigDecimal("7000"),"XAF",LocalDate.of(2027,6,30),type,otherClass,null,null),ACTOR);
        String url=yearBase()+"/fee-collections/charges";
        var sixth=Map.<String,Object>of("studentId",student,"schoolClassId",classId);
        send(url,sixth,CASHIER).andExpect(status().isForbidden());
        send(url,Map.of("schoolClassId",classId),MANAGER).andExpect(status().isBadRequest());
        send(url,Map.of("studentId",student),MANAGER).andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(0));
        send(url,Map.of("studentId",UUID.randomUUID(),"schoolClassId",classId),MANAGER).andExpect(status().isNotFound());
        send(url,sixth,MANAGER).andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(1));
        // Répéter la demande n'ajoute rien ; changer de classe remplace le frais non payé.
        send(url,sixth,MANAGER).andExpect(jsonPath("$.chargesCreated").value(0));
        send(url,Map.of("studentId",student,"schoolClassId",otherClass),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        assertEquals(List.of("Préinscription 5e"),chargeNames());
        send(url,sixth,MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        mvc.perform(get(yearBase()+"/tuition-fees/outstanding").with(as("can_tuition_outstanding_read"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.content",hasSize(1))).andExpect(jsonPath("$.content[0].name").value("Préinscription 6e"))
            .andExpect(jsonPath("$.content[0].balance").value(5000));
        form(type,student).andExpect(jsonPath("$.nextStep").value("COLLECT")).andExpect(jsonPath("$.options[0].balance").value(5000));
        send(yearBase()+"/fee-collections",collection(type,fee,"5000"),CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
        // Payé, il est conservé et n'est pas facturé une seconde fois pour une autre classe.
        send(url,Map.of("studentId",student,"schoolClassId",otherClass),MANAGER).andExpect(jsonPath("$.chargesCreated").value(0));
        enroll(student).andExpect(status().isCreated());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id=? AND fee_id=?",Integer.class,student,fee));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id=?",Integer.class,student));
        send(url,sixth,MANAGER).andExpect(jsonPath("$.chargesCreated").value(0));
    }

    @Test void schoolWidePreRegistrationIsDueAsSoonAsTheStudentExistsAndTheClassOneFollows() throws Exception {
        UUID type=type(DefaultTuitionFeeType.PRE_REGISTRATION);fee(type,"Préinscription","5000");
        tuition.createFee(school,year,new CreateTuitionFeeCommand("Dossier 6e",new BigDecimal("2000"),"XAF",LocalDate.of(2027,6,30),type,classId,null,null),ACTOR);
        String url=yearBase()+"/fee-collections/charges";
        send(url,Map.of("studentId",student),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        send(url,Map.of("studentId",student),MANAGER).andExpect(jsonPath("$.chargesCreated").value(0));
        mvc.perform(get(yearBase()+"/tuition-fees/outstanding").with(as("can_tuition_outstanding_read")))
            .andExpect(jsonPath("$.content",hasSize(1))).andExpect(jsonPath("$.content[0].name").value("Préinscription"));
        send(url,Map.of("studentId",student,"schoolClassId",classId),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
    }

    @Test void anUnpaidPreRegistrationIsReusedWhenTheStudentEnrolls() throws Exception {
        UUID type=type(DefaultTuitionFeeType.PRE_REGISTRATION);fee(type,"Préinscription","5000");
        send(yearBase()+"/fee-collections/charges",Map.of("studentId",student,"schoolClassId",classId),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        enroll(student).andExpect(status().isCreated());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_fee_charges WHERE student_id=?",Integer.class,student));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_schedules WHERE student_id=?",Integer.class,student));
    }

    private List<String> chargeNames() { return jdbc.queryForList("SELECT name FROM student_fee_charges WHERE student_id=? ORDER BY name",String.class,student); }
    private void classFee(UUID type,String name,String amount,UUID schoolClass) {
        tuition.createFee(school,year,new CreateTuitionFeeCommand(name,new BigDecimal(amount),"XAF",LocalDate.of(2027,6,30),type,schoolClass,null,null),ACTOR);
    }

    @Test void everyConfiguredFeeIsOpenedAndFollowsTheIntendedClassUntilItIsPaid() throws Exception {
        UUID registration=type(DefaultTuitionFeeType.REGISTRATION),annual=type(DefaultTuitionFeeType.TUITION);
        UUID common=fee(registration,"Inscription","10000");
        classFee(annual,"Scolarité 6e","60000",classId);
        classFee(annual,"Scolarité 5e","70000",otherClass);
        plan(annual,"Tranches 6e",tranches(PartialPaymentPolicy.ALLOWED,null),List.of(classId),List.of()).andExpect(status().isCreated());
        String url=yearBase()+"/fee-collections/charges";
        send(url,Map.of("studentId",student),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        assertEquals(List.of("Inscription"),chargeNames());
        send(url,Map.of("studentId",student,"schoolClassId",otherClass),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        assertEquals(List.of("Inscription","Scolarité 5e"),chargeNames());
        send(yearBase()+"/fee-collections",collection(registration,common,"10000"),CASHIER).andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
        send(url,Map.of("studentId",student,"schoolClassId",classId),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        assertEquals(List.of("Inscription","Scolarité 6e"),chargeNames());
        // Le modèle de la classe est proposé à l'encaissement, même sans classe transmise.
        form(annual,student).andExpect(jsonPath("$.nextStep").value("COLLECT")).andExpect(jsonPath("$.options[0].installments",hasSize(2)));
        enroll(student).andExpect(status().isCreated());
        assertEquals(List.of("Inscription","Scolarité 6e"),chargeNames());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_installments WHERE student_id=? AND label LIKE 'Tranche%'",Integer.class,student));
    }

    @Test void enrollingInAnotherClassDropsTheUnpaidFeesOfTheIntendedOne() throws Exception {
        classFee(type(DefaultTuitionFeeType.TUITION),"Scolarité 5e","70000",otherClass);
        send(yearBase()+"/fee-collections/charges",Map.of("studentId",student,"schoolClassId",otherClass),MANAGER).andExpect(jsonPath("$.chargesCreated").value(1));
        enroll(student).andExpect(status().isCreated());
        assertEquals(List.of(),chargeNames());
    }

    @Test void aRecurringFeeWaitsForTheEnrollmentThatSetsItsAmount() throws Exception {
        UUID type=type(DefaultTuitionFeeType.TUITION);
        var monthly=new PaymentPlanTerms(Mode.PERIODIC,ChargeMode.RECURRING,null,null,false,null,null,false,false,List.of(),Periodicity.MONTHLY,LocalDate.of(2026,12,5),LocalDate.of(2027,5,5),null,5,0);
        plan(type,"Mensuel",monthly,List.of(),List.of()).andExpect(status().isCreated());
        fee(type,"Cantine","1000");
        send(yearBase()+"/fee-collections/charges",Map.of("studentId",student,"schoolClassId",classId),MANAGER).andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(0));
        enroll(student).andExpect(status().isCreated());
        assertEquals(List.of("Cantine"),chargeNames());
    }

    @Test void registrationAndTuitionRequireAnEnrollment() throws Exception {
        UUID registration=type(DefaultTuitionFeeType.REGISTRATION),annual=type(DefaultTuitionFeeType.TUITION);
        UUID fee=fee(registration,"Inscription","10000");
        form(registration,student).andExpect(jsonPath("$.nextStep").value("ENROLL_STUDENT")).andExpect(jsonPath("$.studentCreationAllowed").value(true));
        form(annual,student).andExpect(jsonPath("$.nextStep").value("ENROLL_STUDENT")).andExpect(jsonPath("$.studentCreationAllowed").value(false));
        send(yearBase()+"/fee-collections",collection(registration,fee,"10000"),CASHIER).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENROLLMENT_REQUIRED"));
        mvc.perform(get(yearBase()+"/fee-collections/form").param("feeTypeId",registration.toString()).with(as("can_tuition_read"))).andExpect(status().isForbidden());
    }

    @Test void findsStudentsByNameInEitherOrderOrByNumber() throws Exception {
        var koffi=students.save(school,"Koffi","Mensah");
        for(String search:List.of("koffi men","MENSAH K",koffi.studentNumber().toLowerCase(Locale.ROOT))) {
            mvc.perform(get(base()+"/students").param("search",search).with(as("can_student_read"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content",hasSize(1))).andExpect(jsonPath("$.content[0].id").value(koffi.id().toString()));
        }
        mvc.perform(get(base()+"/students").param("search","%").with(as("can_student_read"))).andExpect(status().isOk()).andExpect(jsonPath("$.content",hasSize(0)));
        mvc.perform(get(base()+"/students").param("search","x".repeat(101)).with(as("can_student_read"))).andExpect(status().isBadRequest());
    }
}

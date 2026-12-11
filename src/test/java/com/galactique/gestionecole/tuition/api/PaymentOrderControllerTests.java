package com.galactique.gestionecole.tuition.api;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:payment_order_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc @ActiveProfiles("local")
class PaymentOrderControllerTests {
    private static final EmployeeActor ACTOR=new EmployeeActor("admin-tech");
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired EstablishmentRepository schools; @Autowired LicenseApplicationService licenses;
    @Autowired com.galactique.gestionecole.schoolclasses.application.SchoolCatalogApplicationService catalog;
    @Autowired AcademicYearRepository years; @Autowired StudentRepository students;
    @Autowired TuitionApplicationService tuition; @Autowired TuitionRepository fees;
    @Autowired PaymentScheduleManager schedules; @Autowired PaymentOrderService order;
    private static RequestPostProcessor admin() { return user("admin-tech").authorities(
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_enrollment_create"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_tuition_fee_type_read"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_tuition_fee_type_update"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_tuition_read"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_record"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_allocate"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_schedule_read"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_schedule_update"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_schedule_override"),
        new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_refund")); }
    private record Fixture(UUID school,UUID year,UUID student,UUID firstType,UUID lastType,StudentFeeCharge first,StudentFeeCharge last) {
        String base() { return "/api/v1/establishments/"+school; }
        String studentBase() { return base()+"/school-years/"+year+"/students/"+student; }
        String configUrl() { return base()+"/tuition-fee-types/payment-order"; }
    }
    private Fixture fixture() {
        var school=LicensedEstablishmentFixture.create(schools,licenses,"ORD-"+UUID.randomUUID().toString().substring(0,8),"Order School");
        var year=years.save(school.id(),"2026-27",LocalDate.of(2026,1,1),LocalDate.of(2027,12,31));
        var student=students.save(school.id(),"Order","Student");
        var firstType=tuition.createFeeType(school.id(),"FIRST","First",ACTOR);
        var lastType=tuition.createFeeType(school.id(),"LAST","Last",ACTOR);
        tuition.replacePaymentMethods(school.id(),List.of(new TuitionApplicationService.PaymentMethodInput("CASH","Espèces")),ACTOR);
        List<StudentFeeCharge> charges=new ArrayList<>();
        for(var type:List.of(firstType,lastType)) {
            var fee=tuition.createFee(school.id(),year.id(),new CreateTuitionFeeCommand(type.name(),new BigDecimal("100"),"USD",LocalDate.of(2026,1,1),type.id(),null,null,null),ACTOR).fee();
            var charge=fees.saveCharge(fee,student);schedules.ensureLegacy(charge,ACTOR.username());charges.add(charge);
        }
        return new Fixture(school.id(),year.id(),student.id(),firstType.id(),lastType.id(),charges.get(0),charges.get(1));
    }
    private Map<String,Object> config(Fixture f,boolean enabled,String mode,boolean blocking) {
        return Map.of("enabled",enabled,"mode",mode,"version",order.configuration(f.school()).version(),
            "feeTypes",List.of(Map.of("feeTypeId",f.firstType(),"blocking",blocking),Map.of("feeTypeId",f.lastType(),"blocking",true)));
    }
    private void configure(Fixture f,boolean enabled,String mode,boolean blocking) throws Exception {
        mvc.perform(put(f.configUrl()).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(config(f,enabled,mode,blocking))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(enabled));
    }
    private ResultActions pay(Fixture f,StudentFeeCharge charge,String amount,String key) throws Exception {
        var request=post(f.studentBase()+"/tuition-fees/"+charge.id()+"/payments").with(admin()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":"+amount+",\"paymentMethodCode\":\"CASH\"}");
        if(key!=null) request.header("Idempotency-Key",key);
        return mvc.perform(request);
    }
    private ResultActions batch(Fixture f,String amount,List<Map<String,Object>> allocations,boolean credit) throws Exception {
        return mvc.perform(post(f.studentBase()+"/payment-batches").with(admin()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("amount",new BigDecimal(amount),"currency","USD","paymentMethodCode","CASH","allocations",allocations,"useCredit",credit))));
    }
    private UUID installment(Fixture f,StudentFeeCharge charge) {
        return jdbc.queryForObject("SELECT id FROM student_payment_installments WHERE charge_id=?",UUID.class,charge.id());
    }
    private ResultActions adjust(Fixture f,StudentFeeCharge charge,Map<String,Object> body) throws Exception {
        return mvc.perform(post(f.studentBase()+"/payment-schedules/"+charge.id()+"/adjustments").with(admin()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
    @Test void disabledByDefaultPreservesLegacyPaymentsAndCanBeDisabledAgain() throws Exception {
        var f=fixture();mvc.perform(get(f.configUrl()).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        pay(f,f.last(),"10",null).andExpect(status().isCreated());configure(f,true,"FULL_PAYMENT",true);
        pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ORDER_BLOCKED"));
        configure(f,false,"FULL_PAYMENT",true);pay(f,f.last(),"10",null).andExpect(status().isCreated());
    }
    @Test void partialPaymentDoesNotUnlockAndEveryDirectApiReturnsBlockers() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);
        for(String key:Arrays.asList(null,"idempotent")) {
            pay(f,f.last(),"10",key).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ORDER_BLOCKED"))
                .andExpect(jsonPath("$.blockingFees[0].remainingDue").value(100));
        }
        pay(f,f.first(),"40",null).andExpect(status().isCreated());
        pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.blockingFees[0].remainingDue").value(60));
        mvc.perform(get(f.studentBase()+"/tuition-fees").with(admin())).andExpect(status().isOk())
            .andExpect(jsonPath("$[1].paymentEligibility.blocked").value(true));
        pay(f,f.first(),"60",null).andExpect(status().isCreated());pay(f,f.last(),"10",null).andExpect(status().isCreated());
    }
    @Test void nonBlockingFeeDoesNotDependOnEnrollmentRequirement() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",false);
        pay(f,f.last(),"10",null).andExpect(status().isCreated());assertEquals(0,fees.sumPayments(f.first().id()).signum());
    }
    @Test void dueModeUsesActualDueDatesAndDeferralsRatherThanGraceOrTotalDebt() throws Exception {
        var f=fixture();configure(f,true,"DUE_INSTALLMENTS",true);
        adjust(f,f.first(),Map.of("kind","RESCHEDULE","reason","Tranches", "installments",List.of(
            Map.of("label","Exigible","amount",30,"dueOn","2026-01-01","graceDays",365),
            Map.of("label","Future","amount",70,"dueOn","2099-01-01","graceDays",0)))).andExpect(status().isOk());
        pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.blockingFees[0].remainingDue").value(30));
        pay(f,f.first(),"29",null).andExpect(status().isCreated());pay(f,f.last(),"10",null).andExpect(status().isConflict());
        pay(f,f.first(),"1",null).andExpect(status().isCreated());pay(f,f.last(),"10",null).andExpect(status().isCreated());
        configure(f,true,"FULL_PAYMENT",true);pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.blockingFees[0].remainingDue").value(70));
    }
    @Test void discountsWaiversCancellationsAndRefundsUseNetOutstandingDebt() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);
        adjust(f,f.first(),Map.of("kind","DISCOUNT","discountAmount",20,"reason","Réduction")).andExpect(status().isOk());
        pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.blockingFees[0].remainingDue").value(80));
        String payment=JsonPath.read(pay(f,f.first(),"80",null).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
        pay(f,f.last(),"10",null).andExpect(status().isCreated());
        mvc.perform(post(f.base()+"/school-years/"+f.year()+"/payments/"+payment+"/reversals").with(admin()).header("Idempotency-Key","refund").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":10,\"kind\":\"REFUND\",\"reason\":\"Remboursement\"}")).andExpect(status().isCreated());
        pay(f,f.last(),"10",null).andExpect(status().isConflict()).andExpect(jsonPath("$.blockingFees[0].remainingDue").value(10));
        adjust(f,f.first(),Map.of("kind","WAIVE","reason","Exonération du solde")).andExpect(status().isOk());
        pay(f,f.last(),"10",null).andExpect(status().isCreated());
        var cancelled=fixture();configure(cancelled,true,"FULL_PAYMENT",true);
        adjust(cancelled,cancelled.first(),Map.of("kind","CANCEL","reason","Non applicable")).andExpect(status().isOk());
        pay(cancelled,cancelled.last(),"10",null).andExpect(status().isCreated());
    }
    @Test void manualBatchCannotBypassRulesAndRollsBackPartialPrerequisite() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);
        batch(f,"20",List.of(Map.of("installmentId",installment(f,f.last()),"amount",10),Map.of("installmentId",installment(f,f.first()),"amount",10)),false)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ORDER_BLOCKED"));
        assertEquals(0,fees.sumPayments(f.first().id()).signum());
        batch(f,"110",List.of(Map.of("installmentId",installment(f,f.last()),"amount",10),Map.of("installmentId",installment(f,f.first()),"amount",100)),false).andExpect(status().isCreated());
        assertEquals(new BigDecimal("100.00"),fees.sumPayments(f.first().id()));
    }
    @Test void automaticBatchPaysPriorityBeforeOlderDueDatesAndCreditCannotBypassOrder() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);
        jdbc.update("UPDATE student_payment_installments SET due_on='2099-01-01',grace_ends_on='2099-01-01' WHERE charge_id=?",f.first().id());
        jdbc.update("INSERT INTO tuition_credit_entries(id,establishment_id,student_id,currency,amount,kind,receipt_number,reason,created_by,created_at) VALUES(?,?,?,'USD',100,'DEPOSIT','TEST','Test','admin-tech',CURRENT_TIMESTAMP)",UUID.randomUUID(),f.school(),f.student());
        batch(f,"10",List.of(Map.of("installmentId",installment(f,f.last()),"amount",10)),true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ORDER_BLOCKED"));
        batch(f,"100",List.of(),false).andExpect(status().isCreated());assertEquals(new BigDecimal("100.00"),fees.sumPayments(f.first().id()));
        assertEquals(0,fees.sumPayments(f.last().id()).signum());
    }
    @Test void permissionsTenantForeignTypesAndStaleConfigurationsAreRejected() throws Exception {
        var f=fixture();var other=fixture();var initial=config(f,true,"FULL_PAYMENT",true);
        mvc.perform(put(f.configUrl()).with(user("admin-tech").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("can_payment_record")))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(initial))).andExpect(status().isForbidden());
        var invalid=new HashMap<>(initial);invalid.put("feeTypes",List.of(Map.of("feeTypeId",other.firstType(),"blocking",true),Map.of("feeTypeId",f.lastType(),"blocking",true)));
        mvc.perform(put(f.configUrl()).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
        configure(f,true,"FULL_PAYMENT",true);
        mvc.perform(put(f.configUrl()).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(initial))).andExpect(status().isConflict());
        pay(other,other.last(),"10",null).andExpect(status().isCreated());
        mvc.perform(post(other.studentBase()+"/tuition-fees/"+f.first().id()+"/payments").with(admin()).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10,\"paymentMethodCode\":\"CASH\"}")).andExpect(status().isNotFound());
        mvc.perform(get(f.studentBase().replace(f.year().toString(),other.year().toString())+"/tuition-fees").with(admin())).andExpect(status().isNotFound());
    }
    @Test void enrollmentSortsItsPaymentsAndRollsBackWhenPrerequisitesRemainPartiallyPaid() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);
        var schoolClass=catalog.createClass(f.school(),new com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand("6","Sixième",null),ACTOR);
        var room=catalog.createClassroom(f.school(),f.year(),schoolClass.id(),"A","Sixième A",40,ACTOR);
        var body=new HashMap<String,Object>();body.put("studentId",f.student());body.put("schoolClassId",schoolClass.id());body.put("classroomId",room.id());body.put("acceptAdvance",true);
        body.put("payments",List.of(Map.of("feeId",f.last().feeId(),"amount",10,"paymentMethodCode","CASH"),Map.of("feeId",f.first().feeId(),"amount",10,"paymentMethodCode","CASH")));
        var url=f.base()+"/school-years/"+f.year()+"/enrollments";
        mvc.perform(post(url).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ORDER_BLOCKED"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM enrollments WHERE student_id=?",Integer.class,f.student()));
        assertEquals(0,fees.sumPayments(f.first().id()).signum());
        body.put("payments",List.of(Map.of("feeId",f.last().feeId(),"amount",100,"paymentMethodCode","CASH"),Map.of("feeId",f.first().feeId(),"amount",100,"paymentMethodCode","CASH")));
        mvc.perform(post(url).with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isCreated());
        assertEquals(new BigDecimal("100.00"),fees.sumPayments(f.first().id()));assertEquals(new BigDecimal("100.00"),fees.sumPayments(f.last().id()));
    }
    @Test void otherYearsAndUnassignedIndividualFeesNeverBlockThisStudent() throws Exception {
        var f=fixture();configure(f,true,"FULL_PAYMENT",true);pay(f,f.first(),"100",null).andExpect(status().isCreated());
        var otherYear=years.save(f.school(),"2027-28",LocalDate.of(2028,1,1),LocalDate.of(2028,12,31));
        var oldFee=tuition.createFee(f.school(),otherYear.id(),new CreateTuitionFeeCommand("Other year",new BigDecimal("100"),"USD",LocalDate.of(2028,1,1),f.firstType(),null,null,null),ACTOR).fee();
        var charge=fees.saveCharge(oldFee,students.findByIdAndEstablishmentId(f.student(),f.school()).orElseThrow());schedules.ensureLegacy(charge,ACTOR.username());
        var otherStudent=students.save(f.school(),"Other","Student");
        var individual=fees.saveFee(new TuitionFeeDraft(f.school(),f.year(),f.firstType(),"FIRST","First","Individual fee",new BigDecimal("100"),"USD",LocalDate.of(2026,1,1),List.of(),otherStudent.id()));
        var individualCharge=fees.saveCharge(individual,otherStudent);schedules.ensureLegacy(individualCharge,ACTOR.username());
        pay(f,f.last(),"10",null).andExpect(status().isCreated());
    }

    @Test void disabledEnrollmentPreservesTheSubmittedPaymentAndReceiptOrder() throws Exception {
        var f=fixture();
        var schoolClass=catalog.createClass(f.school(),new com.galactique.gestionecole.schoolclasses.application.CreateSchoolClassCommand("6","Sixième",null),ACTOR);
        var room=catalog.createClassroom(f.school(),f.year(),schoolClass.id(),"A","Sixième A",40,ACTOR);
        var body=Map.of("studentId",f.student(),"schoolClassId",schoolClass.id(),"classroomId",room.id(),"payments",List.of(
            Map.of("feeId",f.last().feeId(),"amount",100,"paymentMethodCode","CASH"),Map.of("feeId",f.first().feeId(),"amount",100,"paymentMethodCode","CASH")));
        mvc.perform(post(f.base()+"/school-years/"+f.year()+"/enrollments").with(admin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.payments[0].feeId").value(f.last().feeId().toString()))
            .andExpect(jsonPath("$.payments[1].feeId").value(f.first().feeId().toString()));
    }

}

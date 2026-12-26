package com.galactique.gestionecole.tuition.api;

import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import com.jayway.jsonpath.JsonPath;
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

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:payment_schedule_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class PaymentScheduleControllerTests {
    private static final EmployeeActor ACTOR=new EmployeeActor("admin-tech");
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
    @Autowired PaymentReminderService reminders;
    @TestConfiguration static class TimeConfiguration {
        @Bean @Primary Clock testFinancialClock() { return Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"),ZoneOffset.UTC); }
    }
    private static RequestPostProcessor admin(String... permissions) {
        return user("admin-tech").authorities(Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
    }
    private static RequestPostProcessor financialAdmin() { return admin("can_payment_plan_create","can_payment_plan_read","can_payment_plan_delete",
        "can_payment_schedule_read","can_payment_schedule_update","can_payment_schedule_override","can_payment_allocate","can_payment_record",
        "can_enrollment_create","can_enrollment_read","can_enrollment_cancel","can_payment_refund","can_payment_receipt_read","can_payment_reminder_update","can_guardian_read_children"); }
    private record Fixture(UUID school,UUID year,UUID classId,UUID student,UUID fee,UUID type) {
        String base() { return "/api/v1/establishments/"+school; }
        String yearBase() { return base()+"/school-years/"+year; }
        String studentBase() { return yearBase()+"/students/"+student; }
    }
    private Fixture fixture() {
        var school=LicensedEstablishmentFixture.create(schools,licenses,"SCH-"+UUID.randomUUID().toString().substring(0,8),"Schedule School");
        jdbc.update("UPDATE platform_licenses SET valid_from=? WHERE establishment_id=?",java.sql.Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),school.id());
        var year=years.save(school.id(),"2026-2027",LocalDate.of(2026,9,1),LocalDate.of(2027,6,30));
        var schoolClass=catalog.createClass(school.id(),new CreateSchoolClassCommand("6","Sixième",null),ACTOR);
        catalog.createClassroom(school.id(),year.id(),schoolClass.id(),"A","Sixième A",40,ACTOR);
        var student=students.save(school.id(),"Schedule","Student");
        var type=tuition.createFeeType(school.id(),"TUITION","Tuition",ACTOR);
        tuition.replacePaymentMethods(school.id(),List.of(new TuitionApplicationService.PaymentMethodInput("CASH","Espèces")),ACTOR);
        var fee=tuition.createFee(school.id(),year.id(),new CreateTuitionFeeCommand("Annual tuition",new BigDecimal("300.00"),"USD",LocalDate.of(2027,6,30),type.id(),null,null,null),ACTOR).fee();
        return new Fixture(school.id(),year.id(),schoolClass.id(),student.id(),fee.id(),type.id());
    }
    private static Value cash(String value) { return new Value(new BigDecimal(value),null,null); }
    private static DateRule fixed(String date) { return new DateRule(Anchor.FIXED,LocalDate.parse(date),null); }
    private static PaymentPlanTerms deferred(boolean approval) {
        return new PaymentPlanTerms(Mode.DEFERRED,ChargeMode.ANNUAL,null,null,false,null,null,approval,false,List.of(new Item("Solde",null,fixed("2027-01-15"),false,5)),null,null,null,null,null,5);
    }
    private static PaymentPlanTerms depositPlan() {
        return new PaymentPlanTerms(Mode.INSTALLMENTS,ChargeMode.ANNUAL,cash("75"),null,true,null,null,false,false,
            List.of(new Item("T1",cash("75"),fixed("2026-12-15"),false,5),new Item("T2",cash("75"),fixed("2027-01-15"),false,5),new Item("T3",cash("75"),fixed("2027-04-15"),false,5)),null,null,null,null,null,5);
    }
    private String plan(Fixture f,PaymentPlanTerms terms) throws Exception { return plan(f,terms,null); }
    private String plan(Fixture f,PaymentPlanTerms terms,String replaces) throws Exception {
        Map<String,Object> request=new LinkedHashMap<>();
        request.put("feeTypeId",f.type());request.put("feeId",f.fee());request.put("academicYearId",f.year());
        request.put("name","Modalité");request.put("defaultPlan",true);request.put("terms",terms);
        if(replaces!=null) { request.put("replacesPlanId",replaces); }
        return id(mvc.perform(post(f.base()+"/payment-plans").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isCreated()).andReturn(),"$.id");
    }
    private Map<String,Object> enrollment(Fixture f,String plan,String payment) {
        Map<String,Object> request=new LinkedHashMap<>();request.put("studentId",f.student());request.put("schoolClassId",f.classId());
        request.put("financialSelections",List.of(Map.of("feeId",f.fee(),"paymentPlanId",plan)));
        request.put("payments",payment==null?List.of():List.of(Map.of("feeId",f.fee(),"amount",new BigDecimal(payment),"paymentMethodCode","CASH")));
        return request;
    }
    private MvcResult enroll(Fixture f,String plan,String payment) throws Exception {
        return mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(enrollment(f,plan,payment))))
            .andExpect(status().isCreated()).andReturn();
    }
    private MvcResult summary(Fixture f) throws Exception {
        return mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk()).andReturn();
    }
    private static String id(MvcResult result,String path) throws Exception { return JsonPath.read(result.getResponse().getContentAsString(),path); }
    private String charge(Fixture f) throws Exception { return id(summary(f),"$.schedules[0].schedule.chargeId"); }
    private Map<String,Object> batchRequest(String amount) { return Map.of("amount",new BigDecimal(amount),"currency","USD","paymentMethodCode","CASH"); }
    private MvcResult batch(Fixture f,String amount,String key) throws Exception {
        return mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(batchRequest(amount))))
            .andExpect(status().isCreated()).andReturn();
    }
    private ResultActions adjustment(Fixture f,String charge,String key,Map<String,Object> request) throws Exception {
        return mvc.perform(post(f.studentBase()+"/payment-schedules/"+charge+"/adjustments").with(financialAdmin()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }
    private ResultActions reverse(Fixture f,String payment,String amount,String key) throws Exception {
        return mvc.perform(post(f.yearBase()+"/payments/"+payment+"/reversals").with(financialAdmin()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("amount",new BigDecimal(amount),"kind","REFUND","reason","Remboursement autorisé"))));
    }
    @Test void previewsWithoutWritesThenCollectsDepositAndThreeInstallmentsIdempotently() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());
        mvc.perform(post(f.yearBase()+"/enrollment-finance/preview").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("studentId",f.student(),"schoolClassId",f.classId()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fees[0].calculation.requiredAtEnrollment").value(75))
            .andExpect(jsonPath("$.fees[0].calculation.installments",hasSize(4)));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_schedules WHERE establishment_id=?",Integer.class,f.school()));
        enroll(f,plan,"75");
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].net").value(300)).andExpect(jsonPath("$.totals[0].paid").value(75)).andExpect(jsonPath("$.totals[0].remaining").value(225));
        var first=batch(f,"225","settle");var replay=batch(f,"225","settle");
        assertEquals(first.getResponse().getContentAsString(),replay.getResponse().getContentAsString());
        mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key","settle").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(batchRequest("1"))))
            .andExpect(status().isConflict());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].remaining").value(0)).andExpect(jsonPath("$.schedules[0].installments[*].status",everyItem(is("PAID"))));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,f.student()));
    }
    @Test void insufficientDepositRollsBackEnrollmentChargesSchedulesAndPayments() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(enrollment(f,plan,"50"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENROLLMENT_PAYMENT_REQUIRED"));
        for(String table:List.of("enrollments","student_fee_charges","student_payment_schedules","tuition_payments","student_payment_installments")) {
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE student_id=?",Integer.class,f.student()),table);
        }
    }
    @Test void deferralAllowsEnrollmentWithoutImmediatePaymentButApprovalRequiresAuthority() throws Exception {
        var f=fixture();var plan=plan(f,deferred(true));
        var request=enrollment(f,plan,null);
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        request.put("financialSelections",List.of(Map.of("feeId",f.fee(),"paymentPlanId",plan,"approveDeferral",true,"reason","Accord de la direction")));
        mvc.perform(post(f.yearBase()+"/enrollments").with(admin("can_enrollment_create")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isForbidden());
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isCreated());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,f.student()));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT amount FROM student_fee_charges WHERE student_id=?",BigDecimal.class,f.student()));
    }
    @Autowired com.galactique.gestionecole.enrollments.domain.EnrollmentRepository enrolledStudents;
    @Test void aFeeWithADeferralToApproveCanBeCreatedAndAppliedForEnrolledStudents() throws Exception {
        var f=fixture();
        UUID room=catalog.findClassrooms(f.school(),f.year(),f.classId(),ACTOR).getFirst().id();
        enrolledStudents.save(f.school(),f.student(),f.year(),f.classId(),room,false,"admin-tech");
        plan(f,deferred(true));
        String apply=f.yearBase()+"/tuition-fees/"+f.fee()+"/apply";
        mvc.perform(post(apply).with(admin("can_tuition_apply"))).andExpect(status().isBadRequest());
        String reason=json.writeValueAsString(Map.of("deferralApprovalReason","Accord de la direction"));
        mvc.perform(post(apply).with(admin("can_tuition_apply")).contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isForbidden());
        mvc.perform(post(apply).with(admin("can_tuition_apply","can_payment_schedule_override")).contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isOk());
        assertEquals("Accord de la direction",jdbc.queryForObject("SELECT reason FROM tuition_financial_events WHERE student_id=?",String.class,f.student()));

        Map<String,Object> request=new LinkedHashMap<>();
        request.put("name","Transport");request.put("amount",new BigDecimal("60"));request.put("currency","USD");request.put("dueDate","2027-01-15");
        request.put("feeTypeId",f.type());request.put("paymentTerms",deferred(true));
        String fees=f.yearBase()+"/tuition-fees";
        mvc.perform(post(fees).with(admin("can_tuition_create","can_payment_plan_create")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        request.put("deferralApprovalReason","Accord écrit");
        mvc.perform(post(fees).with(admin("can_tuition_create","can_payment_plan_create")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isForbidden());
        mvc.perform(post(fees).with(admin("can_tuition_create","can_payment_plan_create","can_payment_schedule_override")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isCreated());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM student_payment_schedules WHERE student_id=?",Integer.class,f.student()));
    }
    @Test void fullScholarshipWaivesTheDepositAndIsAudited() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());var request=enrollment(f,plan,null);
        request.put("financialSelections",List.of(Map.of("feeId",f.fee(),"paymentPlanId",plan,"discountAmount",new BigDecimal("300"),"reason","Bourse complète")));
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isCreated());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].gross").value(300)).andExpect(jsonPath("$.totals[0].discount").value(300)).andExpect(jsonPath("$.totals[0].net").value(0));
        assertEquals("Bourse complète",jdbc.queryForObject("SELECT reason FROM tuition_financial_events WHERE student_id=?",String.class,f.student()));
    }
    @Test void manualAllocationCanPayAFutureInstallmentAndRequiresItsOwnPermission() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());enroll(f,plan,"75");
        String target=id(summary(f),"$.schedules[0].installments[3].installment.id");
        var request=Map.of("amount",new BigDecimal("25"),"currency","USD","paymentMethodCode","CASH","allocations",List.of(Map.of("installmentId",target,"amount",new BigDecimal("25"))));
        mvc.perform(post(f.studentBase()+"/payment-batches").with(admin("can_payment_record")).header("Idempotency-Key","manual").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isForbidden());
        mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key","manual").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isCreated());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.schedules[0].installments[1].installment.paid").value(0))
            .andExpect(jsonPath("$.schedules[0].installments[3].installment.paid").value(25))
            .andExpect(jsonPath("$.schedules[0].installments[3].status").value("PARTIALLY_PAID"));
    }
    @Test void reschedulesOnlyTheBalanceAndARefundReopensTheCorrectAmount() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        String payment=id(batch(f,"100","first"),"$.payments[0].id");String charge=charge(f);
        adjustment(f,charge,"reschedule",Map.of("kind","RESCHEDULE","reason","Accord individuel","installments",List.of(
            Map.of("label","N1","amount",100,"dueOn","2027-02-01","graceDays",0),Map.of("label","N2","amount",100,"dueOn","2027-03-01","graceDays",0))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(100)).andExpect(jsonPath("$.remaining").value(200));
        reverse(f,payment,"50","refund").andExpect(status().isCreated());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].net").value(300)).andExpect(jsonPath("$.totals[0].paid").value(50)).andExpect(jsonPath("$.totals[0].remaining").value(250));
        assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT amount FROM tuition_payments WHERE id=?",BigDecimal.class,UUID.fromString(payment)));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT SUM(amount) FROM student_payment_installments WHERE charge_id=?",BigDecimal.class,UUID.fromString(charge)));
        reverse(f,payment,"51","too-much").andExpect(status().isConflict());
    }
    @Test void cancellingEnrollmentPreservesPaymentsReleasesCapacityAndAllowsRefundWithoutReopeningDebt() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));var enrollment=enroll(f,plan,null);
        String payment=id(batch(f,"100","first"),"$.payments[0].id");
        String enrollmentId=id(enrollment,"$.id");
        mvc.perform(post(f.yearBase()+"/enrollments/"+enrollmentId+"/cancellation").with(financialAdmin()).header("Idempotency-Key","cancel")
            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Départ de l’élève\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enrollment.status").value("CANCELLED"));
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk()).andExpect(jsonPath("$.totals[0].remaining").value(0));
        reverse(f,payment,"50","refund").andExpect(status().isCreated());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].net").value(50)).andExpect(jsonPath("$.totals[0].paid").value(50)).andExpect(jsonPath("$.totals[0].remaining").value(0));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,f.student()));
        assertTrue(catalog.findClassroomStatistics(f.school(),f.year(),ACTOR).values().stream().allMatch(s->s.enrolledStudentCount()==0));
    }
    private void cancel(Fixture f,String enrollment,String key) throws Exception {
        mvc.perform(post(f.yearBase()+"/enrollments/"+enrollment+"/cancellation").with(financialAdmin()).header("Idempotency-Key",key)
            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Départ annoncé puis annulé\"}")).andExpect(status().isOk());
    }
    private ResultActions preview(Fixture f) throws Exception {
        return mvc.perform(post(f.yearBase()+"/enrollment-finance/preview").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("studentId",f.student(),"schoolClassId",f.classId())))).andExpect(status().isOk());
    }
    private ResultActions charges(Fixture f) throws Exception {
        return mvc.perform(get(f.studentBase()+"/tuition-fees").with(admin("can_tuition_read"))).andExpect(status().isOk());
    }
    @Test void enrollingAgainAfterACancellationReopensTheDebtAndKeepsPreviousPaymentsAndHistory() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());
        String first=id(enroll(f,plan,"100"),"$.id");
        cancel(f,first,"cancel-1");
        charges(f).andExpect(jsonPath("$[0].amount").value(100)).andExpect(jsonPath("$[0].balance").value(0)).andExpect(jsonPath("$[0].closedByCancellation").value(true));
        preview(f).andExpect(jsonPath("$.fees[0].locked").value(false)).andExpect(jsonPath("$.fees[0].calculation.net").value(300));

        String second=id(enroll(f,plan,null),"$.id");
        assertNotEquals(first,second);
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].net").value(300)).andExpect(jsonPath("$.totals[0].paid").value(100)).andExpect(jsonPath("$.totals[0].remaining").value(200))
            .andExpect(jsonPath("$.schedules[0].schedule.enrollmentId").value(second)).andExpect(jsonPath("$.schedules[0].schedule.lifecycle").value("ACTIVE"));
        charges(f).andExpect(jsonPath("$[0].closedByCancellation").value(false)).andExpect(jsonPath("$[0].nextDueDate").value("2026-12-15"));
        var charge=UUID.fromString(charge(f));
        assertEquals(new BigDecimal("300.00"),jdbc.queryForObject("SELECT SUM(amount) FROM student_payment_installments WHERE charge_id=?",BigDecimal.class,charge));
        assertEquals(List.of("REOPENED"),jdbc.queryForList("SELECT kind FROM tuition_financial_events WHERE charge_id=? AND kind='REOPENED'",String.class,charge));
        mvc.perform(get(f.yearBase()+"/enrollments").with(admin("can_enrollment_read","can_tuition_read"))).andExpect(status().isOk())
            .andExpect(jsonPath("$",hasSize(2))).andExpect(jsonPath("$[0].status").value("CANCELLED")).andExpect(jsonPath("$[0].paymentStatus").isEmpty())
            .andExpect(jsonPath("$[1].status").value("ACTIVE")).andExpect(jsonPath("$[1].paymentStatus").value("PARTIALLY_PAID"));
        mvc.perform(get(f.yearBase()+"/enrollments").with(admin("can_enrollment_read"))).andExpect(jsonPath("$[1].paymentStatus").isEmpty());
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(enrollment(f,plan,null))))
            .andExpect(status().isConflict());

        // Une seconde annulation suivie d'une réinscription reste cohérente, et le solde se règle normalement.
        cancel(f,second,"cancel-2");enroll(f,plan,null);batch(f,"200","solde");
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(jsonPath("$.totals[0].net").value(300)).andExpect(jsonPath("$.totals[0].remaining").value(0));
        assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM enrollments WHERE student_id=?",Integer.class,f.student()));
    }
    @Test void enrollingAgainStillRequiresTheMinimumThatPreviousPaymentsDoNotCover() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());
        var enrollment=enroll(f,plan,"75");String payment=id(enrollment,"$.payments[0].id");
        cancel(f,id(enrollment,"$.id"),"cancel");
        reverse(f,payment,"50","refund").andExpect(status().isCreated());
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(enrollment(f,plan,null))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENROLLMENT_PAYMENT_REQUIRED"));
        enroll(f,plan,"50");
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(jsonPath("$.totals[0].net").value(300))
            .andExpect(jsonPath("$.totals[0].paid").value(75)).andExpect(jsonPath("$.totals[0].remaining").value(225));
    }
    @Test void aChargeCancelledByHandStaysClosedWhenTheStudentEnrollsAgain() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));String enrollment=id(enroll(f,plan,null),"$.id");
        adjustment(f,charge(f),"manual",Map.of("kind","CANCEL","reason","Bourse complète")).andExpect(status().isOk());
        cancel(f,enrollment,"cancel");enroll(f,plan,null);
        charges(f).andExpect(jsonPath("$[0].amount").value(0)).andExpect(jsonPath("$[0].closedByCancellation").value(false));
    }
    @Test void overdueAmountNextDueDateAndReversalsAreExposedPerCharge() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());String payment=id(enroll(f,plan,"75"),"$.payments[0].id");String charge=charge(f);
        adjustment(f,charge,"plan",Map.of("kind","RESCHEDULE","reason","Accord","installments",List.of(
            Map.of("label","Passée","amount",25,"dueOn","2026-11-01","graceDays",0),Map.of("label","Future","amount",200,"dueOn","2027-03-01","graceDays",0)))).andExpect(status().isOk());
        charges(f).andExpect(jsonPath("$[0].overdue").value(true)).andExpect(jsonPath("$[0].overdueBalance").value(25)).andExpect(jsonPath("$[0].balance").value(225))
            .andExpect(jsonPath("$[0].nextDueDate").value("2026-11-01")).andExpect(jsonPath("$[0].dueDate").value("2027-06-30"))
            .andExpect(jsonPath("$[0].payments[0].reversedAmount").value(0));
        reverse(f,payment,"30","part").andExpect(status().isCreated());
        charges(f).andExpect(jsonPath("$[0].payments[0].reversedAmount").value(30)).andExpect(jsonPath("$[0].payments[0].amount").value(75));
        mvc.perform(get(f.yearBase()+"/payments/"+payment+"/receipt").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.amountPaid").value(75)).andExpect(jsonPath("$.reversedAmount").value(30));
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(jsonPath("$.payments[0].reversedAmount").value(30));
    }
    private ResultActions payments(Fixture f,String query) throws Exception {
        return mvc.perform(get(f.yearBase()+"/payments?"+query).with(admin("can_tuition_read")));
    }
    @Test void paymentHistoryIsFilteredTotalledAndPagedByTheServer() throws Exception {
        var f=fixture();var plan=plan(f,depositPlan());String payment=id(enroll(f,plan,"75"),"$.payments[0].id");
        batch(f,"25","a");batch(f,"50","b");reverse(f,payment,"30","part").andExpect(status().isCreated());
        String number=students.findByIdAndEstablishmentId(f.student(),f.school()).orElseThrow().studentNumber();
        LocalDate day=LocalDate.now(ZoneOffset.UTC);
        for(String match:List.of("","search=sched","search=student schedule","search="+number,"schoolClassId="+f.classId(),"feeTypeId="+f.type(),
            "from="+day.minusDays(1)+"&to="+day.plusDays(1),"from="+day.minusDays(1),"to="+day.plusDays(1))) {
            payments(f,match).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totals[0].received").value(150))
                .andExpect(jsonPath("$.totals[0].reversed").value(30));
        }
        for(String none:List.of("search=%","search=zzz","schoolClassId="+UUID.randomUUID(),"feeTypeId="+UUID.randomUUID(),"from="+day.plusDays(2),"to="+day.minusDays(2))) {
            payments(f,none).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.totals",hasSize(0)));
        }
        payments(f,"size=2&page=1").andExpect(jsonPath("$.content",hasSize(1))).andExpect(jsonPath("$.last").value(true)).andExpect(jsonPath("$.totalPages").value(2));
        payments(f,"search=sched").andExpect(jsonPath("$.content[0].schoolClassName").value("Sixième")).andExpect(jsonPath("$.content[0].feeName").value("Annual tuition"))
            .andExpect(jsonPath("$.content[0].paymentMethodName").value("Espèces"));
        // Deux inscriptions la même année ne dupliquent pas les versements.
        cancel(f,jdbc.queryForObject("SELECT id FROM enrollments WHERE student_id=?",UUID.class,f.student()).toString(),"cancel");enroll(f,plan,null);
        payments(f,"schoolClassId="+f.classId()).andExpect(jsonPath("$.totalElements").value(3));
        for(String invalid:List.of("size=0","size=101","page=-1","from=x","from=2026-12-04&to=2026-12-01","search="+"a".repeat(101))) { payments(f,invalid).andExpect(status().isBadRequest()); }
        mvc.perform(get(f.yearBase()+"/payments").with(admin("can_payment_receipt_read"))).andExpect(status().isForbidden());
        var other=fixture();
        mvc.perform(get(other.base()+"/school-years/"+f.year()+"/payments").with(admin("can_tuition_read"))).andExpect(status().isNotFound());
        mvc.perform(get(other.yearBase()+"/payments").with(admin("can_tuition_read"))).andExpect(jsonPath("$.totalElements").value(0));
    }
    @Test void overpaymentCreatesCreditWhichCanBeUsedAndRefundedWithoutDoubleCollection() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        Map<String,Object> request=new LinkedHashMap<>(batchRequest("350"));request.put("acceptOverpayment",true);
        mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key","overpay").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.appliedAmount").value(300)).andExpect(jsonPath("$.creditedAmount").value(50));
        String payment=id(summary(f),"$.payments[0].id");reverse(f,payment,"25","refund-charge").andExpect(status().isCreated());
        mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key","credit-use").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":25,\"currency\":\"USD\",\"useCredit\":true}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.fromCredit").value(true));
        mvc.perform(post(f.base()+"/students/"+f.student()+"/credit-refunds").with(financialAdmin()).header("Idempotency-Key","credit-refund").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":25,\"currency\":\"USD\",\"reason\":\"Restitution du crédit\"}"))
            .andExpect(status().isCreated());
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totals[0].credit").value(0)).andExpect(jsonPath("$.totals[0].remaining").value(0));
    }
    @Test void newerPlanVersionDoesNotChangeAnExistingStudentSchedule() throws Exception {
        var f=fixture();String original=plan(f,depositPlan());enroll(f,original,"75");String replacement=plan(f,deferred(false),original);
        assertNotEquals(original,replacement);
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.schedules[0].schedule.planId").value(original)).andExpect(jsonPath("$.schedules[0].installments",hasSize(4)));
        var newStudent=students.save(f.school(),"Next","Student");
        mvc.perform(post(f.yearBase()+"/enrollment-finance/preview").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("studentId",newStudent.id(),"schoolClassId",f.classId()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fees[0].selectedPlanId").value(replacement));
    }
    @Test void simultaneousPaymentsCannotPayTheSameBalanceTwice() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        String body=json.writeValueAsString(batchRequest("200"));
        var start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> tasks=new ArrayList<>();
            for(int index=0;index<2;index++) {
                String key="concurrent-"+index;
                tasks.add(executor.submit(()->{ start.await();return mvc.perform(post(f.studentBase()+"/payment-batches").with(financialAdmin()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus(); }));
            }
            start.countDown();
            List<Integer> statuses=new ArrayList<>();for(var task:tasks) { statuses.add(task.get(10,TimeUnit.SECONDS)); }
            Collections.sort(statuses);assertEquals(List.of(201,409),statuses);
        }
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,f.student()));
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk()).andExpect(jsonPath("$.totals[0].remaining").value(100));
    }
    @Test void tenantScopeAndPermissionsProtectPlansSummariesAndReversals() throws Exception {
        var f=fixture();var other=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        String payment=id(batch(f,"100","p"),"$.payments[0].id");
        mvc.perform(get(other.yearBase()+"/students/"+f.student()+"/financial-summary").with(financialAdmin())).andExpect(status().isNotFound());
        mvc.perform(post(other.yearBase()+"/payments/"+payment+"/reversals").with(financialAdmin()).header("Idempotency-Key","foreign").contentType(MediaType.APPLICATION_JSON)
            .content("{\"amount\":10,\"kind\":\"REFUND\",\"reason\":\"Test\"}")).andExpect(status().isNotFound());
        mvc.perform(get(f.base()+"/payment-plans").with(admin("can_payment_record"))).andExpect(status().isForbidden());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_reversals WHERE establishment_id=?",Integer.class,other.school()));
    }
    @Test void receiptRemainsIdenticalAfterDiscountCancellationAndRefund() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        String payment=id(batch(f,"100","first"),"$.payments[0].id");
        String url=f.yearBase()+"/payments/"+payment+"/receipt";
        String original=mvc.perform(get(url).with(financialAdmin())).andExpect(status().isOk()).andExpect(jsonPath("$.chargeAmount").value(300))
            .andExpect(jsonPath("$.balanceAfterPayment").value(200)).andReturn().getResponse().getContentAsString();
        adjustment(f,charge(f),"waive",Map.of("kind","WAIVE","reason","Exonération du solde")).andExpect(status().isOk());
        reverse(f,payment,"50","refund").andExpect(status().isCreated());
        String after=mvc.perform(get(url).with(financialAdmin())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // Le montant remboursé est signalé ; tout ce qui décrit le versement d'origine reste inchangé.
        assertTrue(original.contains("\"reversedAmount\":0"));assertTrue(after.contains("\"reversedAmount\":50"));
        assertEquals(original.replaceAll("\"reversedAmount\":[0-9.]+",""),after.replaceAll("\"reversedAmount\":[0-9.]+",""));
    }
    @Test void legacyPaymentRouteSupportsAnOptionalIdempotencyKey() throws Exception {
        var f=fixture();var plan=plan(f,deferred(false));enroll(f,plan,null);
        String url=f.studentBase()+"/tuition-fees/"+charge(f)+"/payments";
        String body="{\"amount\":100,\"paymentMethodCode\":\"CASH\"}";
        String original=mvc.perform(post(url).with(financialAdmin()).header("Idempotency-Key","single").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String replay=mvc.perform(post(url).with(financialAdmin()).header("Idempotency-Key","single").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertEquals(original,replay);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,f.student()));
    }
    @Test void aPartiallyPaidInstallmentCanBeOverdueAndRemindersRespectCurrentGuardianLinks() throws Exception {
        var f=fixture();
        var terms=new PaymentPlanTerms(Mode.DEFERRED,ChargeMode.ANNUAL,null,null,false,null,null,false,false,
            List.of(new Item("Solde",null,fixed("2026-11-25"),false,5)),null,null,null,null,null,5);
        var plan=plan(f,terms);enroll(f,plan,null);batch(f,"50","part");
        mvc.perform(get(f.yearBase()+"/payment-installments").with(financialAdmin()).param("status","PARTIALLY_PAID").param("overdueOnly","true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(1))).andExpect(jsonPath("$[0].status").value("PARTIALLY_PAID"))
            .andExpect(jsonPath("$[0].overdue").value(true)).andExpect(jsonPath("$[0].remaining").value(250));
        mvc.perform(put(f.base()+"/payment-reminder-settings").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"enabled\":true,\"daysBefore\":7,\"repeatDays\":1,\"zoneId\":\"UTC\"}"))
            .andExpect(status().isOk());
        reminders.generate(f.school());reminders.generate(f.school());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_notifications WHERE establishment_id=?",Integer.class,f.school()));
        UUID guardian=UUID.randomUUID();UUID link=UUID.randomUUID();
        UUID account=jdbc.queryForObject("SELECT id FROM security_user_accounts WHERE username='admin-tech'",UUID.class);
        jdbc.update("INSERT INTO guardians(id,first_name,last_name,email,user_account_id,created_at) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP)",guardian,"Parent","Test",guardian+"@example.org",account);
        jdbc.update("INSERT INTO guardian_student_links(id,guardian_id,student_id,created_at) VALUES(?,?,?,CURRENT_TIMESTAMP)",link,guardian,f.student());
        mvc.perform(get("/api/v1/guardian/payment-notifications").with(financialAdmin())).andExpect(status().isOk()).andExpect(jsonPath("$.notifications",hasSize(1)));
        jdbc.update("DELETE FROM guardian_student_links WHERE id=?",link);
        mvc.perform(get("/api/v1/guardian/payment-notifications").with(financialAdmin())).andExpect(status().isOk()).andExpect(jsonPath("$.notifications",hasSize(0)));
    }
    @Test void gracePreventsPrematureOverdueStatusAndDeferralIsAudited() throws Exception {
        var f=fixture();var terms=new PaymentPlanTerms(Mode.DEFERRED,ChargeMode.ANNUAL,null,null,false,null,null,false,false,
            List.of(new Item("Solde",null,fixed("2026-12-01"),false,5)),null,null,null,null,null,5);
        var plan=plan(f,terms);enroll(f,plan,null);
        mvc.perform(get(f.yearBase()+"/payment-installments").with(financialAdmin()).param("overdueOnly","true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(0)));
        String charge=charge(f);String installment=id(summary(f),"$.schedules[0].installments[0].installment.id");
        adjustment(f,charge,"defer",Map.of("kind","DEFER","installmentId",installment,"dueOn","2027-01-20","graceDays",10,"reason","Délai supplémentaire"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.installments[0].installment.deferred").value(true))
            .andExpect(jsonPath("$.installments[0].installment.graceEndsOn").value("2027-01-30"));
        mvc.perform(get(f.studentBase()+"/payment-schedules/"+charge+"/events").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.events[?(@.kind == 'DEFER')].reason",contains("Délai supplémentaire")));
    }

    @Test void enrollmentPaymentSettlesMandatoryDepositEvenWhenItsDateFollowsOtherInstallments() throws Exception {
        var f=fixture();var original=depositPlan();
        var terms=new PaymentPlanTerms(original.mode(),original.chargeMode(),original.deposit(),fixed("2027-05-01"),true,
            original.minimumAtEnrollment(),original.maximumDeferred(),false,false,original.installments(),null,null,null,null,null,0);
        String plan=plan(f,terms);enroll(f,plan,"75");
        mvc.perform(get(f.studentBase()+"/financial-summary").with(financialAdmin())).andExpect(status().isOk())
            .andExpect(jsonPath("$.schedules[0].installments[?(@.installment.deposit == true)].status",contains("PAID")))
            .andExpect(jsonPath("$.schedules[0].installments[?(@.installment.deposit == false)].installment.paid",everyItem(is(0))));
    }

    @Test void previewPreservesAnExistingPrepaidScheduleAndRejectsReplacingItsRules() throws Exception {
        var f=fixture();var fee=fees.findFee(f.fee(),f.school(),f.year()).orElseThrow();
        var student=students.findByIdAndEstablishmentId(f.student(),f.school()).orElseThrow();
        var charge=fees.saveCharge(fee,student);
        tuition.recordPayment(f.school(),f.year(),f.student(),charge.id(),new BigDecimal("100"),"CASH",null,ACTOR);
        String plan=plan(f,deferred(false));
        mvc.perform(post(f.yearBase()+"/enrollment-finance/preview").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("studentId",f.student(),"schoolClassId",f.classId()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fees[0].locked").value(true))
            .andExpect(jsonPath("$.fees[0].calculation.requiredAtEnrollment").value(300));
        mvc.perform(post(f.yearBase()+"/enrollments").with(financialAdmin()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(enrollment(f,plan,null))))
            .andExpect(status().isConflict());
        assertEquals(new BigDecimal("100.00"),fees.sumPayments(charge.id()));
    }

}

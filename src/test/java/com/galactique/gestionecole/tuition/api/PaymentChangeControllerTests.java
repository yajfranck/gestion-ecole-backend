package com.galactique.gestionecole.tuition.api;

import static com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.security.application.AuthorizationResolver;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.support.SchoolWorld;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:payment_change_tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class PaymentChangeControllerTests {
    private static final String[] CASHIER={"can_payment_record","can_tuition_read","can_payment_plan_read","can_payment_schedule_read","can_payment_change_create","can_payment_change_read"};
    private static final String[] REVIEWER={"can_payment_change_read","can_payment_change_review"};
    private static final String[] ADMIN={"can_payment_change_read","can_payment_change_review","can_payment_change_settings_update","can_payment_plan_create","can_payment_record"};
    private static final String ADMIN_NAME="admin-tech";
    @Autowired ApplicationContext context;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private SchoolWorld world;
    private SchoolWorld.School school;
    private SchoolWorld.Person cashier;
    private UUID student,type,fee;
    private String plan;
    private int sequence;

    @BeforeEach void school() throws Exception {
        world=new SchoolWorld(context);school=world.school();cashier=world.employee(school);
        var tuition=world.bean(TuitionApplicationService.class);
        tuition.replacePaymentMethods(school.id(),List.of(new TuitionApplicationService.PaymentMethodInput("CASH","Espèces")),SchoolWorld.PLATFORM);
        var kind=DefaultTuitionFeeType.TUITION;
        type=world.bean(TuitionRepository.class).saveFeeType(new TuitionFeeTypeDraft(school.id(),kind.code(),kind.label(),true)).id();
        plan=id(world.send(post(school.url()+"/payment-plans"),ADMIN_NAME,json.writeValueAsString(plan("Scolarité",PartialPaymentPolicy.DEROGATION_REQUIRED,null)),ADMIN)
            .andExpect(status().isCreated()));
        student=world.student(school);
        fee=tuition.createFee(school.id(),school.yearId(),new CreateTuitionFeeCommand("Scolarité",new BigDecimal("1000"),"XAF",LocalDate.of(2039,6,30),type,null,null,null),SchoolWorld.PLATFORM).fee().id();
    }
    private Map<String,Object> plan(String name,PartialPaymentPolicy policy,String replaces) {
        var terms=new PaymentPlanTerms(Mode.INSTALLMENTS,ChargeMode.ANNUAL,null,null,false,null,null,false,false,List.of(
            new Item("Tranche 1",new Value(null,new BigDecimal("50"),null),new DateRule(Anchor.FIXED,LocalDate.of(2038,12,15),null),false,5),
            new Item("Tranche 2",new Value(null,new BigDecimal("50"),null),new DateRule(Anchor.FIXED,LocalDate.of(2039,2,15),null),false,5)),
            null,null,null,null,null,5,policy,null);
        Map<String,Object> body=new LinkedHashMap<>(Map.of("feeTypeId",type,"name",name,"defaultPlan",true,"terms",terms));
        if(replaces!=null) { body.put("replacesPlanId",replaces); }
        return body;
    }
    private static String id(ResultActions result) throws Exception { return JsonPath.read(result.andReturn().getResponse().getContentAsString(),"$.id"); }
    private String changes() { return school.url()+"/payment-changes"; }
    private String changesOfYear() { return changes()+"/school-years/"+school.yearId(); }
    private ResultActions ask(String url,Object body) throws Exception { return ask(url,body,"key-"+(++sequence)); }
    private ResultActions ask(String url,Object body,String key) throws Exception {
        return world.send(post(url).header("Idempotency-Key",key),cashier.email(),json.writeValueAsString(body),CASHIER);
    }
    private ResultActions askPlan(String name) throws Exception {
        return ask(changes()+"/payment-plans",Map.of("plan",plan(name,PartialPaymentPolicy.ALLOWED,plan),"reason","Demande des parents"));
    }
    private Map<String,Object> collection(String amount) {
        return new LinkedHashMap<>(Map.of("studentId",student,"feeTypeId",type,"feeId",fee,"amount",new BigDecimal(amount),"paymentMethodCode","CASH","derogationReason","Accord oral"));
    }
    private ResultActions askCollection(String amount) throws Exception { return ask(changesOfYear()+"/fee-collections",collection(amount)); }
    private ResultActions review(String change,String action,String username,String comment) throws Exception {
        return world.send(post(changes()+"/"+change+"/"+action),username,comment==null?"{}":"{\"comment\":\""+comment+"\"}",REVIEWER);
    }
    private ResultActions settings(boolean required,UUID delegate) throws Exception {
        return world.send(put(changes()+"/settings"),ADMIN_NAME,"{\"approvalRequired\":"+required+",\"delegateEmployeeId\":"+(delegate==null?"null":"\""+delegate+"\"")+"}",ADMIN);
    }
    private ResultActions list(String username,String... permissions) throws Exception { return world.send(get(changes()),username,null,permissions); }
    private int payments() { return jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payments WHERE student_id=?",Integer.class,student); }
    private boolean planEnabled(String id) { return jdbc.queryForObject("SELECT enabled FROM tuition_payment_plans WHERE id=?",Boolean.class,UUID.fromString(id)); }
    private String charge() { return jdbc.queryForObject("SELECT id FROM student_fee_charges WHERE student_id=? AND fee_id=?",UUID.class,student,fee).toString(); }
    /** Paiement ordinaire de la caisse, sans double validation. */
    private String pay(String amount) throws Exception {
        var body=collection(amount);body.remove("derogationReason");
        String response=world.send(post(school.yearUrl()+"/fee-collections").header("Idempotency-Key","pay-"+(++sequence)),cashier.email(),json.writeValueAsString(body),CASHIER)
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response,"$.payment.id");
    }

    @Test void aPlanChangeWaitsForAnotherPersonAndShowsEveryDifference() throws Exception {
        String change=id(askPlan("Scolarité souple").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.details",hasSize(2)))
            .andExpect(jsonPath("$.details[?(@.label=='Versement partiel')].before").value("sur dérogation"))
            .andExpect(jsonPath("$.details[?(@.label=='Versement partiel')].after").value("accepté")));
        assertTrue(planEnabled(plan));
        askPlan("Autre").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_CHANGE_PENDING"));
        world.send(post(changes()+"/"+change+"/approval"),cashier.email(),"{}",CASHIER).andExpect(status().isForbidden());
        review(change,"approval",cashier.email(),null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_CHANGE_SELF_APPROVAL"));
        String created=JsonPath.read(review(change,"approval",ADMIN_NAME,"Vu").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPLIED"))
            .andExpect(jsonPath("$.reviewedBy").value(ADMIN_NAME)).andExpect(jsonPath("$.requestedBy").value(cashier.email())).andReturn().getResponse().getContentAsString(),"$.resultId");
        assertFalse(planEnabled(plan));assertTrue(planEnabled(created));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isConflict());
    }

    @Test void aRejectionNeedsAReasonAndChangesNothing() throws Exception {
        String change=id(askPlan("Refusé"));
        review(change,"rejection",ADMIN_NAME,null).andExpect(status().isBadRequest());
        review(change,"rejection",ADMIN_NAME,"Non prévu").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.reviewComment").value("Non prévu"));
        assertTrue(planEnabled(plan));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isConflict());
        askPlan("Nouvel essai").andExpect(status().isCreated());
    }

    @Test void theCashierCannotRunSensitiveOperationsDirectly() throws Exception {
        String key="Idempotency-Key";
        world.send(post(school.url()+"/payment-plans"),cashier.email(),json.writeValueAsString(plan("X",PartialPaymentPolicy.ALLOWED,plan)),CASHIER).andExpect(status().isForbidden());
        world.send(post(school.yearUrl()+"/fee-collections").header(key,"a"),cashier.email(),json.writeValueAsString(collection("200")),CASHIER).andExpect(status().isForbidden());
        world.send(put(changes()+"/settings"),cashier.email(),"{\"approvalRequired\":false}",CASHIER).andExpect(status().isForbidden());
    }

    @Test void aDerogationIsCollectedOnlyOnceApprovedInTheNameOfTheCashier() throws Exception {
        String change=id(askCollection("200").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")));
        assertEquals(0,payments());
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        assertEquals(1,payments());
        assertEquals(cashier.email(),jdbc.queryForObject("SELECT recorded_by FROM tuition_payments WHERE student_id=?",String.class,student));
    }

    @Test void payingALaterInstallmentFirstWaitsForApproval() throws Exception {
        var body=collection("500");body.put("installmentOrders",List.of(1));
        String change=id(ask(changesOfYear()+"/fee-collections",body).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.details[?(@.label=='Tranches réglées')].after",contains(startsWith("Tranche 2"))))
            .andExpect(jsonPath("$.details[?(@.label=='Tranches précédentes non soldées')].after",contains(startsWith("Tranche 1")))));
        assertEquals(0,payments());
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        assertEquals("Tranche 2",jdbc.queryForObject("SELECT i.label FROM tuition_payment_allocations a JOIN student_payment_installments i ON i.id=a.installment_id WHERE i.student_id=?",String.class,student));
    }

    @Test void aDebtAdjustmentWaitsAndInapplicableOnesAreRefusedImmediately() throws Exception {
        pay("500");
        String url=changesOfYear()+"/students/"+student+"/payment-schedules/"+charge()+"/adjustments";
        ask(url,Map.of("kind","DISCOUNT","discountAmount",5000,"reason","Trop")).andExpect(status().is4xxClientError());
        String change=id(ask(url,Map.of("kind","DISCOUNT","discountAmount",100,"reason","Fratrie")).andExpect(status().isCreated()));
        assertEquals(0,new BigDecimal("1000").compareTo(jdbc.queryForObject("SELECT amount FROM student_fee_charges WHERE id=?",BigDecimal.class,UUID.fromString(charge()))));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        assertEquals(0,new BigDecimal("900").compareTo(jdbc.queryForObject("SELECT amount FROM student_fee_charges WHERE id=?",BigDecimal.class,UUID.fromString(charge()))));
    }

    @Test void aPaymentCorrectionWaitsForApproval() throws Exception {
        String payment=pay("500");
        String change=id(ask(changesOfYear()+"/payments/"+payment+"/reversals",Map.of("amount",500,"kind","VOID","reason","Erreur de saisie")).andExpect(status().isCreated()));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_reversals WHERE payment_id=?",Integer.class,UUID.fromString(payment)));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tuition_payment_reversals WHERE payment_id=?",Integer.class,UUID.fromString(payment)));
    }

    @Test void aCreditRefundWaitsAndCannotExceedTheCredit() throws Exception {
        String url=changes()+"/students/"+student+"/credit-refunds";
        ask(url,Map.of("currency","XAF","amount",10,"reason","Départ")).andExpect(status().isConflict());
        world.send(post(school.yearUrl()+"/students/"+student+"/payment-batches").header("Idempotency-Key","over"),cashier.email(),
            json.writeValueAsString(Map.of("amount",1300,"currency","XAF","paymentMethodCode","CASH","acceptOverpayment",true)),CASHIER).andExpect(status().isCreated());
        String change=id(ask(url,Map.of("currency","XAF","amount",300,"reason","Départ")).andExpect(status().isCreated()));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        ask(url,Map.of("currency","XAF","amount",1,"reason","Départ")).andExpect(status().isConflict());
    }

    @Test void withoutDoubleValidationTheCashierAppliesImmediatelyAndTheTraceRemains() throws Exception {
        settings(false,null).andExpect(status().isOk()).andExpect(jsonPath("$.approvalRequired").value(false));
        String url=changesOfYear()+"/fee-collections";
        for(int i=0;i<2;i++) {
            ask(url,collection("200"),"same").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("APPLIED")).andExpect(jsonPath("$.reviewedBy").value(nullValue()));
        }
        assertEquals(1,payments());
        ask(url,collection("250"),"same").andExpect(status().isConflict());
        askPlan("Direct").andExpect(jsonPath("$.status").value("APPLIED"));
        assertFalse(planEnabled(plan));
        settings(true,null).andExpect(status().isOk());
        askCollection("50").andExpect(jsonPath("$.status").value("PENDING"));
        assertEquals(1,payments());
    }

    @Test void theDelegateReviewsUntilReplacedAndOnlyInTheSchool() throws Exception {
        var delegate=world.employee(school);var other=world.school();
        var resolver=world.bean(AuthorizationResolver.class);
        var account=world.bean(CallerScopeService.class).requireAccount(delegate.email());
        assertFalse(resolver.resolve(account,school.id()).contains("can_payment_change_review"));
        settings(true,delegate.id()).andExpect(status().isOk()).andExpect(jsonPath("$.delegateName").value("Emma Ployee"));
        assertTrue(resolver.resolve(account,school.id()).containsAll(List.of(REVIEWER)));
        assertFalse(resolver.resolve(account,school.id()).contains("can_payment_change_settings_update"));
        assertFalse(resolver.resolve(account,other.id()).contains("can_payment_change_review"));
        review(id(askPlan("Par délégation")),"approval",delegate.email(),null).andExpect(status().isOk()).andExpect(jsonPath("$.reviewedBy").value(delegate.email()));
        settings(true,null).andExpect(status().isOk());
        assertFalse(resolver.resolve(account,school.id()).contains("can_payment_change_review"));
        settings(true,world.employee(other).id()).andExpect(status().isNotFound());
    }

    private ResultActions pendingCount(String username,String... permissions) throws Exception { return world.send(get(changes()+"/pending-count"),username,null,permissions); }

    @Test void theReviewerIsAlertedOfPendingRequestsExceptOwnOnes() throws Exception {
        pendingCount(ADMIN_NAME,REVIEWER).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
        String change=id(askPlan("À traiter"));
        askCollection("200").andExpect(status().isCreated());
        pendingCount(ADMIN_NAME,REVIEWER).andExpect(jsonPath("$.count").value(2));
        pendingCount(cashier.email(),REVIEWER).andExpect(jsonPath("$.count").value(0));
        pendingCount(cashier.email(),CASHIER).andExpect(status().isForbidden());
        pendingCount(world.employee(world.school()).email(),REVIEWER).andExpect(status().is4xxClientError());
        review(change,"rejection",ADMIN_NAME,"Non").andExpect(status().isOk());
        pendingCount(ADMIN_NAME,REVIEWER).andExpect(jsonPath("$.count").value(1));
    }

    @Test void theCashierSeesOwnRequestsAndOtherSchoolsSeeNothing() throws Exception {
        String change=id(askPlan("Visible"));
        var colleague=world.employee(school);
        list(cashier.email(),CASHIER).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].ownRequest").value(true));
        list(colleague.email(),CASHIER).andExpect(jsonPath("$.totalElements").value(0));
        list(colleague.email(),REVIEWER).andExpect(jsonPath("$.content[0].id").value(change)).andExpect(jsonPath("$.content[0].ownRequest").value(false));
        var other=world.school();var stranger=world.employee(other);
        list(stranger.email(),REVIEWER).andExpect(status().is4xxClientError());
        world.send(post(other.url()+"/payment-changes/"+change+"/approval"),stranger.email(),"{}",REVIEWER).andExpect(status().isNotFound());
    }
}

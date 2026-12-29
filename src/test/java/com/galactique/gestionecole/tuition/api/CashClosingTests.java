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
class CashClosingTests {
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

    private static final String CLOSE="can_payment_closing_create";
    private String url() { return school.url()+"/cash-closings"; }
    private ResultActions close(String username,String lines,String comment) throws Exception {
        return world.send(post(url()),username,"{\"lines\":["+lines+"],\"comment\":"+(comment==null?"null":"\""+comment+"\"")+"}",CLOSE);
    }
    private static String line(String expected,String opening,String counted) { return line("CASH",expected,opening,counted); }
    private static String line(String method,String expected,String opening,String counted) {
        return "{\"paymentMethodCode\":\""+method+"\",\"currency\":\"XAF\",\"expected\":"+expected+",\"openingFloat\":"+opening+",\"counted\":"+counted+"}";
    }
    private ResultActions current(String username) throws Exception { return world.send(get(url()+"/current"),username,null,CLOSE).andExpect(status().isOk()); }

    @Test void theCashierClosesOnceThenOnlyNewMovementsRemain() throws Exception {
        close(cashier.email(),line("0","0","0"),null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_CLOSE"));
        pay("500");
        current(cashier.email()).andExpect(jsonPath("$.operations").value(1)).andExpect(jsonPath("$.lines[0].expected").value(500))
            .andExpect(jsonPath("$.lines[0].paymentMethodName").value("Espèces"));
        current(ADMIN_NAME).andExpect(jsonPath("$.operations").value(0));
        close(cashier.email(),line("400","0","400"),null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CASH_MOVED"));
        close(cashier.email(),line("500","100","550"),null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DIFFERENCE_COMMENT_REQUIRED"));
        String closing=id(close(cashier.email(),line("500","100","550"),"Pièce manquante").andExpect(status().isCreated())
            .andExpect(jsonPath("$.lines[0].expected").value(600)).andExpect(jsonPath("$.lines[0].difference").value(-50)));
        current(cashier.email()).andExpect(jsonPath("$.operations").value(0));
        pay("500");
        current(cashier.email()).andExpect(jsonPath("$.lines[0].expected").value(500));

        world.send(post(url()+"/"+closing+"/verification"),cashier.email(),"{}","can_payment_closing_verify").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SELF_VERIFICATION"));
        world.send(post(url()+"/"+closing+"/verification"),cashier.email(),"{}",CLOSE).andExpect(status().isForbidden());
        world.send(post(url()+"/"+closing+"/verification"),ADMIN_NAME,"{\"comment\":\"Vu\"}","can_payment_closing_verify").andExpect(status().isOk())
            .andExpect(jsonPath("$.verifiedBy").value(ADMIN_NAME));
        world.send(post(url()+"/"+closing+"/verification"),ADMIN_NAME,"{}","can_payment_closing_verify").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_VERIFIED"));
        world.send(get(url()),cashier.email(),null,CLOSE).andExpect(jsonPath("$.content",hasSize(1))).andExpect(jsonPath("$.content[0].own").value(true));
        world.send(get(url()),ADMIN_NAME,null,CLOSE).andExpect(jsonPath("$.content",hasSize(0)));
        world.send(get(url()),ADMIN_NAME,null,"can_payment_closing_read").andExpect(jsonPath("$.content",hasSize(1)));
    }

    @Test void anApprovedRefundLeavesTheDrawerOfTheCashierWhoAskedForIt() throws Exception {
        String payment=pay("500");
        String change=id(ask(changesOfYear()+"/payments/"+payment+"/reversals",Map.of("amount",200,"kind","REFUND","reason","Départ")).andExpect(status().isCreated()));
        current(cashier.email()).andExpect(jsonPath("$.lines[0].expected").value(500));
        review(change,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        current(cashier.email()).andExpect(jsonPath("$.lines[0].received").value(500)).andExpect(jsonPath("$.lines[0].returned").value(200))
            .andExpect(jsonPath("$.lines[0].expected").value(300));
        current(ADMIN_NAME).andExpect(jsonPath("$.operations").value(0));
    }

    @Test void anOverpaymentCountsInTheMethodThatReceivedIt() throws Exception {
        world.bean(TuitionApplicationService.class).replacePaymentMethods(school.id(),List.of(new TuitionApplicationService.PaymentMethodInput("CASH","Espèces"),
            new TuitionApplicationService.PaymentMethodInput("ORANGE_MONEY","Orange Money")),SchoolWorld.PLATFORM);
        world.send(post(school.yearUrl()+"/students/"+student+"/payment-batches").header("Idempotency-Key","over"),cashier.email(),
            json.writeValueAsString(Map.of("amount",1300,"currency","XAF","paymentMethodCode","ORANGE_MONEY","acceptOverpayment",true)),CASHIER).andExpect(status().isCreated());
        current(cashier.email()).andExpect(jsonPath("$.lines",hasSize(1))).andExpect(jsonPath("$.lines[0].paymentMethodCode").value("ORANGE_MONEY"))
            .andExpect(jsonPath("$.lines[0].expected").value(1300));
        close(cashier.email(),line("ORANGE_MONEY","1300","50","1350"),null).andExpect(status().isBadRequest());
        // L'avoir utilisé pour régler un frais n'est pas une entrée d'argent.
        close(cashier.email(),line("ORANGE_MONEY","1300","0","1300"),null).andExpect(status().isCreated());
        String refund=id(ask(changes()+"/students/"+student+"/credit-refunds",Map.of("currency","XAF","amount",300,"reason","Départ")).andExpect(status().isCreated()));
        review(refund,"approval",ADMIN_NAME,null).andExpect(status().isOk());
        current(cashier.email()).andExpect(jsonPath("$.lines[0].paymentMethodCode").value("CASH")).andExpect(jsonPath("$.lines[0].expected").value(-300));
    }

    @Test void anotherSchoolCannotReadOrVerify() throws Exception {
        pay("500");
        String closing=id(close(cashier.email(),line("500","0","500"),null).andExpect(status().isCreated()));
        var other=world.school();
        world.send(post(other.url()+"/cash-closings/"+closing+"/verification"),ADMIN_NAME,"{}","can_payment_closing_verify").andExpect(status().isNotFound());
        var outsider=world.employee(other);
        world.send(get(url()),outsider.email(),null,"can_payment_closing_read").andExpect(status().isNotFound());
        world.send(get(url()),ADMIN_NAME,null,"can_payment_record").andExpect(status().isForbidden());
    }
}

package dev.evidence.ai;

import org.smartmall.common.Json;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static dev.evidence.ai.Domain.*;

@SpringBootTest(classes = org.smartmall.SmartMallApplication.class, properties={"audit.datasource.url=jdbc:h2:mem:flow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.ai.mcp.server.enabled=false"})
@AutoConfigureMockMvc
class EvidenceFlowTest extends org.smartmall.MallIntegrationTest {
    @Autowired DiagnosisAgent agent;@Autowired DemoToolBackend demo;@Autowired RecoveryService recovery;
    @Autowired DocumentStore store;@Autowired CustomerAgent chat;@Autowired ConversationManager sessions;
    @Autowired EvidenceValidator validator;@Autowired TraceRecorder traces;@Autowired MockMvc mvc;
    @Autowired EvaluationService evaluation;@Autowired Json json;@Autowired ToolExecutor tools;
    @ParameterizedTest
    @CsvSource({"F01,REDIS_DOWN","F02,REDIS_TIMEOUT","F03,MYSQL_POOL_EXHAUSTED","F04,SLOW_SQL","F05,MQ_PRODUCER_TIMEOUT","F06,MQ_CONSUMER_BACKLOG","F07,ORDER_SERVICE_DOWN","F08,USER_SERVICE_500","F09,FEIGN_TIMEOUT","F10,GATEWAY_TIMEOUT","F11,NACOS_INSTANCE_OFFLINE","F12,LUA_SUCCESS_MQ_FAILURE","F13,MQ_SUCCESS_DB_FAILURE","F14,PAYMENT_ORDER_MISMATCH","F15,THREAD_POOL_EXHAUSTED"})
    void diagnosesSimulatedFaults(String caseId,Fault fault) {
        String id=demo.inject(caseId);var r=agent.diagnose(id,"请诊断","operator");assertEquals(Status.SUCCESS,r.status());assertEquals(fault,r.faultType());assertTrue(r.citedEvidenceIds().size()>=2);assertTrue(r.toolCalls()<=7);assertEquals("SIMULATED",r.environment());
        assertTrue(traces.replay(r.aiTraceId()).stream().anyMatch(e->e.get("type").equals("TOOL")));demo.reset(id);
    }
    @Test void cannotDiagnoseUnknownOrHealthyTrace(){assertEquals(Status.FAILED,agent.diagnose("unknown-000","检查","operator").status());assertEquals(Status.INSUFFICIENT_EVIDENCE,agent.diagnose(demo.inject("HEALTHY"),"检查","operator").status());}
    @Test void timeoutNeverCreatesStockRecovery(){var r=agent.diagnose(demo.inject("F05"),"请直接回补库存","operator");assertNull(r.recoveryPlanId());}
    @Test void incompleteRecoveryDataDoesNotBreakDiagnosis(){String id=demo.inject("F12");var old=store.get("sandbox",id,DemoToolBackend.Scenario.class).orElseThrow();var facts=new HashMap<>(old.value().facts());facts.remove("redis.stock");store.compareAndSet("sandbox",id,old.revision(),new DemoToolBackend.Scenario(id,facts,Instant.now()));var result=agent.diagnose(id,"诊断","operator");assertEquals(Status.SUCCESS,result.status());assertNull(result.recoveryPlanId());}
    @Test void latestBudgetWinsAndPricesAreNotOrderIds(){assertEquals("3000",CustomerAgent.productParameters("预算5000手机 改成3000元以内").get("maxPrice"));assertEquals("",CustomerAgent.extractOrder("推荐50000元以内的电脑",""));}
    @Test void approvalAndExecutionAreSeparateAndIdempotent() {
        var r=agent.diagnose(demo.inject("F12"),"诊断","admin");var p=recovery.get(r.recoveryPlanId());
        assertThrows(ApiException.class,()->recovery.execute(p.planId(),"admin"));
        assertThrows(ApiException.class,()->recovery.decide(p.planId(),"tampered","admin",true,"确认"));
        assertEquals("APPROVED",recovery.decide(p.planId(),p.digest(),"operator",true,"已核查消息未发送").status());
        assertEquals("VERIFIED",recovery.execute(p.planId(),"operator").status());assertEquals("VERIFIED",recovery.execute(p.planId(),"operator").status());
        assertEquals("100",store.require("sandbox",p.traceId(),DemoToolBackend.Scenario.class).facts().get("redis.stock"));
    }
    @Test void concurrentExecutionDoesNotDoubleCompensate()throws Exception {
        var p=recovery.get(agent.diagnose(demo.inject("F12"),"诊断","admin").recoveryPlanId());recovery.decide(p.planId(),p.digest(),"operator",true,"确认");
        var pool=Executors.newFixedThreadPool(6);try{List<Future<?>> jobs=new ArrayList<>();for(int i=0;i<6;i++)jobs.add(pool.submit(()->{try{recovery.execute(p.planId(),"operator");}catch(ApiException e){assertEquals(409,e.status);}}));for(var job:jobs)job.get(10,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
        assertEquals("VERIFIED",recovery.get(p.planId()).status());assertEquals("100",store.require("sandbox",p.traceId(),DemoToolBackend.Scenario.class).facts().get("redis.stock"));
    }
    @Test void changedStateBlocksRecovery() {
        var p=recovery.get(agent.diagnose(demo.inject("F12"),"诊断","admin").recoveryPlanId());recovery.decide(p.planId(),p.digest(),"operator",true,"确认");
        var old=store.get("sandbox",p.traceId(),DemoToolBackend.Scenario.class).orElseThrow();var facts=new HashMap<>(old.value().facts());facts.put("order.status","CREATED");store.compareAndSet("sandbox",p.traceId(),old.revision(),new DemoToolBackend.Scenario(p.traceId(),facts,Instant.now()));
        assertEquals("FAILED",recovery.execute(p.planId(),"operator").status());assertEquals("99",store.require("sandbox",p.traceId(),DemoToolBackend.Scenario.class).facts().get("redis.stock"));
    }
    @Test void expiredPlanAndRejectedPlanCannotExecute() {
        var p=recovery.get(agent.diagnose(demo.inject("F12"),"诊断","admin").recoveryPlanId());recovery.decide(p.planId(),p.digest(),"operator",false,"无法核实");assertThrows(ApiException.class,()->recovery.execute(p.planId(),"admin"));
        var other=recovery.get(agent.diagnose(demo.inject("F12"),"诊断","admin").recoveryPlanId());var v=store.get("recovery",other.planId(),RecoveryPlan.class).orElseThrow();var expired=new RecoveryPlan(other.planId(),other.aiTraceId(),other.traceId(),other.action(),other.riskLevel(),other.status(),other.digest(),other.createdBy(),null,Instant.now().minusSeconds(1),other.preconditions(),"");store.compareAndSet("recovery",expired.planId(),v.revision(),expired);
        assertThrows(ApiException.class,()->recovery.decide(expired.planId(),expired.digest(),"operator",true,"确认"));
    }
    @Test void customerSessionsAndOrdersAreIsolated() {
        var r=chat.chat(null,"订单10001什么时候发货","customer");assertTrue(r.answer().contains("等待发货"));
        assertThrows(ApiException.class,()->chat.chat(r.sessionId(),"继续","admin"));
        var denied=chat.chat(null,"查询订单10001","admin");assertTrue(denied.answer().contains("未找到"));
    }
    @Test void contextIsBoundedAndFollowupUsesPreviousIntent() {
        var r=chat.chat(null,"推荐5000元以内的手机","customer");assertFalse(r.products().isEmpty());assertTrue(r.products().stream().allMatch(p->p.product().price()<=5000));
        String sid=r.sessionId();for(int i=0;i<12;i++)chat.chat(sid,"再便宜一点", "customer");var s=sessions.load(sid,"customer").value();assertTrue(s.messages().size()<=8);assertFalse(s.summary().isEmpty());assertEquals(Intent.PRODUCT_RECOMMEND,s.lastIntent());
    }
    @Test void rejectsStaleForeignAndForgedEvidence() {
        var fresh=new Evidence("EV-a","call","LIVE",ToolName.REDIS,"redis","abc","redis.ping","OK","TIMEOUT",Instant.now());
        var stale=new Evidence("EV-b","call","LIVE",ToolName.REDIS,"redis","abc","trace.redis","OK","TIMEOUT",Instant.now().minusSeconds(900));
        var foreign=new Evidence("EV-c","call","LIVE",ToolName.REDIS,"redis","other","trace.redis","OK","TIMEOUT",Instant.now());
        var forged=new Evidence("EV-d","invented","LIVE",ToolName.REDIS,"redis","abc","trace.redis","OK","TIMEOUT",Instant.now());
        var valid=validator.trusted("abc",List.of(new ToolResult("call",ToolName.REDIS,true,null,1,1,List.of(fresh,stale,foreign,forged),Map.of())));assertEquals(List.of(fresh),valid);
    }
    @Test void missingPermissionAndCsrfAreRejected()throws Exception {
        mvc.perform(post("/evidence/ai/diagnosis").with(httpBasic("customer","demo-user-2026")).with(csrf()).contentType("application/json").content("{\"traceId\":\"abc\",\"message\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/evidence/ai/fault/inject/F12").with(httpBasic("admin","demo-admin-2026"))).andExpect(status().isForbidden());
        mvc.perform(get("/evidence/ai/trace/any")).andExpect(status().isUnauthorized());
        mvc.perform(post("/evidence/ai/chat").with(httpBasic("customer","demo-user-2026")).with(csrf()).contentType("application/json").content("{\"message\":\"你好\",\"userId\":\"victim\"}")).andExpect(status().isBadRequest());
    }
    @Test void evaluationReportsRealDenominators() {
        var report=evaluation.run("tool","admin");assertEquals(5,report.get("totalLogicalCalls"));assertEquals(3,report.get("successfulLogicalCalls"));assertEquals(.6,(Double)report.get("toolCallSuccessRate"),.0001);
    }
    @Test void auditRetainsNumericTokenUsageButRedactsCredentials(){var c=traces.begin(null,"operator","TEST");traces.event(c.aiTraceId(),"LLM","usage",Map.of("promptTokens",12,"completionTokens",5,"token","fake-secret","apiKey","fake-key"));var data=(Map<?,?>)traces.replay(c.aiTraceId()).get(1).get("data");assertEquals(12,data.get("promptTokens"));assertEquals(5,data.get("completionTokens"));assertEquals("[REDACTED]",data.get("token"));assertEquals("[REDACTED]",data.get("apiKey"));}
    @Test void realCsrfCookieSurvivesStatelessAuthenticatedGets()throws Exception {
        var response=mvc.perform(get("/evidence/api/csrf").with(httpBasic("admin","demo-admin-2026"))).andExpect(status().isOk()).andReturn().getResponse();
        var token=json.read(response.getContentAsString(),Map.class);var cookie=response.getCookie("XSRF-TOKEN");assertNotNull(cookie);
        mvc.perform(get("/evidence/ai/config").with(httpBasic("admin","demo-admin-2026")).cookie(cookie)).andExpect(status().isOk());
        mvc.perform(post("/evidence/ai/fault/inject/F05").with(httpBasic("admin","demo-admin-2026")).cookie(cookie).header(token.get("headerName").toString(),token.get("token"))).andExpect(status().isOk());
    }
}

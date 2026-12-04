package dev.evidence.ai;

import org.smartmall.common.Json;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import dev.evidence.contract.ProbeContract.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.evidence.ai.Domain.*;

@SpringBootTest(classes = org.smartmall.SmartMallApplication.class, properties="audit.datasource.url=jdbc:h2:mem:resilience;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
class ResilienceTest extends org.smartmall.MallIntegrationTest {
    @Autowired TraceRecorder trace;@Autowired Json json;
    AppProperties config(){return new AppProperties("demo",true,"test","secret","a","u","o",25,30,5,8192,768,300,300);}
    abstract static class Backend implements ToolBackend {public RecoveryReceipt recover(RecoveryCommand c){throw new UnsupportedOperationException();}}
    abstract static class Model implements ModelProvider {public boolean available(){return true;}}
    @Test void transientReadRetriesOnlyOnce() {
        var count=new AtomicInteger();var backend=new Backend(){public Snapshot query(ToolName n,CallContext c,Map<String,String> p){if(count.incrementAndGet()==1)throw new ToolFailure("HTTP_503",true);return new Snapshot("TEST",c.businessTraceId(),List.of(),Map.of());}};
        var executor=new ToolExecutor(backend,trace,config(),new SimpleMeterRegistry());try{var r=executor.execute(ToolName.TRACE,trace.begin("abc","operator","TEST"),Map.of());assertTrue(r.success());assertEquals(2,r.attempts());}finally{executor.close();}
    }
    @Test void invalidArgumentsAndNotFoundAreNotRetried() {
        var count=new AtomicInteger();var backend=new Backend(){public Snapshot query(ToolName n,CallContext c,Map<String,String> p){count.incrementAndGet();throw new ToolFailure("NOT_FOUND",false);}};
        var executor=new ToolExecutor(backend,trace,config(),new SimpleMeterRegistry());try{var r=executor.execute(ToolName.TRACE,trace.begin("abc","operator","TEST"),Map.of());assertFalse(r.success());assertEquals(1,count.get());assertEquals("NOT_FOUND",r.errorType());}finally{executor.close();}
    }
    @Test void hangingToolIsCancelledAndBounded() {
        var backend=new Backend(){public Snapshot query(ToolName n,CallContext c,Map<String,String> p){try{Thread.sleep(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}return new Snapshot("TEST",c.businessTraceId(),List.of(),Map.of());}};
        var executor=new ToolExecutor(backend,trace,config(),new SimpleMeterRegistry());long start=System.nanoTime();try{var r=executor.execute(ToolName.TRACE,trace.begin("abc","operator","TEST"),Map.of());assertFalse(r.success());assertEquals("TIMEOUT",r.errorType());assertTrue(Duration.ofNanos(System.nanoTime()-start).toMillis()<1500);}finally{executor.close();}
    }
    @Test void circuitAllowsOneHalfOpenProbe(){var g=new CircuitGate(2,100);assertTrue(g.acquire(0));g.complete(false,0);assertTrue(g.acquire(1));g.complete(false,1);assertFalse(g.acquire(2));assertTrue(g.acquire(102));assertFalse(g.acquire(103));g.complete(true,104);assertTrue(g.acquire(105));}
    @Test void malformedOutputRepairedExactlyOnce() {
        var n=new AtomicInteger();var provider=new Model(){public ModelReply call(String s,String u,List<org.springframework.ai.tool.ToolCallback> t){return new ModelReply(n.incrementAndGet()==1?"not json":"{\"intent\":\"ORDER_QUERY\"}",List.of(),List.of(),5,3);}};
        var gateway=new ModelGateway(provider,new TokenBudget(config()),json,trace,config(),new SimpleMeterRegistry());try{var r=gateway.structured(trace.begin(null,"customer","TEST"),"intent","intent enum",Map.of(),IntentClassifier.Output.class,x->x!=null&&x.intent()!=null);assertEquals(Intent.ORDER_QUERY,r.orElseThrow().intent());assertEquals(2,n.get());}finally{gateway.close();}
    }
    @Test void fabricatedStructuredFieldsAreRejected() {
        var n=new AtomicInteger();var provider=new Model(){public ModelReply call(String s,String u,List<org.springframework.ai.tool.ToolCallback> t){n.incrementAndGet();return new ModelReply("{\"intent\":\"ROOT_ACCESS\"}",List.of(),List.of(),5,3);}};
        var gateway=new ModelGateway(provider,new TokenBudget(config()),json,trace,config(),new SimpleMeterRegistry());try{assertTrue(gateway.structured(trace.begin(null,"customer","TEST"),"intent","intent enum",Map.of(),IntentClassifier.Output.class,x->x!=null&&x.intent()!=null).isEmpty());assertEquals(2,n.get());}finally{gateway.close();}
    }
    @Test void modelTimeoutFallsBack() {
        var provider=new Model(){public ModelReply call(String s,String u,List<org.springframework.ai.tool.ToolCallback> t){try{Thread.sleep(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}return new ModelReply("{}",List.of(),List.of(),0,0);}};
        var gateway=new ModelGateway(provider,new TokenBudget(config()),json,trace,config(),new SimpleMeterRegistry());try{assertTrue(gateway.structured(trace.begin(null,"customer","TEST"),"intent","intent enum",Map.of(),IntentClassifier.Output.class,x->x!=null&&x.intent()!=null).isEmpty());}finally{gateway.close();}
    }
    @Test void tokenBudgetPreservesUnicodeAndRejectsOversizedPayload(){var b=new TokenBudget(config());String clipped=b.clip("你好😀abcd",10);assertTrue(b.estimate(clipped)<=10);assertFalse(clipped.contains("�"));assertThrows(IllegalArgumentException.class,()->b.prompt("system","x".repeat(9000),100));}
    @Test void ambiguousOrConflictingEvidenceCannotProveCause() {
        var book=new RuleBook();var v=new EvidenceValidator(config());
        Evidence a=new Evidence("a","c","TEST",ToolName.REDIS,"redis","abc","redis.ping","OK","TIMEOUT",Instant.now());
        Evidence b=new Evidence("b","c","TEST",ToolName.REDIS,"redis","abc","redis.ping","OK","OK",Instant.now());
        assertTrue(v.trusted("abc",List.of(new ToolResult("c",ToolName.REDIS,true,null,1,1,List.of(a,b),Map.of()))).isEmpty());
        assertFalse(v.supports(book.rules.get(1),List.of(a),List.of("made-up-a","made-up-b")));
    }
}

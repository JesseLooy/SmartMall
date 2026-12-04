package dev.evidence.ai;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import io.micrometer.core.instrument.MeterRegistry;
import static dev.evidence.ai.Domain.*;
import dev.evidence.contract.ProbeContract.*;

@Service
public class ToolExecutor {
    private final ToolBackend backend; private final TraceRecorder traces; private final AppProperties cfg;
    private final MeterRegistry metrics;
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(8,8,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.AbortPolicy());
    private final Map<ToolName,CircuitGate> circuits=new ConcurrentHashMap<>();
    public ToolExecutor(ToolBackend b,TraceRecorder t,AppProperties c,MeterRegistry m) { backend=b;traces=t;cfg=c;metrics=m; }
    public ToolResult execute(ToolName tool,CallContext context,Map<String,String> parameters) {
        long start=System.nanoTime();String callId="CALL-"+UUID.randomUUID();int attempts=0;String error="UNKNOWN";
        traces.event(context.aiTraceId(),"TOOL_INPUT",tool.name(),Map.of("callId",callId,"traceId",Objects.toString(context.businessTraceId(),""),"parameters",parameters==null?Map.of():parameters));
        var gate=circuits.computeIfAbsent(tool,k->new CircuitGate(4,10000));
        if(parameters==null || parameters.size()>12 || parameters.values().stream().anyMatch(v->v==null||v.length()>2048))
            return finish(context,new ToolResult(callId,tool,false,"BAD_ARGUMENTS",0,0,List.of(),Map.of()));
        if(!gate.acquire(System.currentTimeMillis())) return finish(context,new ToolResult(callId,tool,false,"CIRCUIT_OPEN",0,0,List.of(),Map.of()));
        long timeout=cfg.timeoutFor(tool);
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeout*2+150);
        boolean transientFailure=false;
        while(attempts<2 && System.nanoTime()<deadline) {
            attempts++;Future<Snapshot> future=null;
            try {
                future=pool.submit(()->backend.query(tool,context,Map.copyOf(parameters)));
                long remaining=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
                Snapshot snapshot=future.get(Math.max(1,Math.min(timeout,remaining)),TimeUnit.MILLISECONDS);
                if(snapshot==null || snapshot.source()==null || snapshot.facts()==null || snapshot.data()==null || snapshot.facts().size()>60)
                    throw new ToolFailure("INVALID_RESULT",false);
                if(context.businessTraceId()!=null && !context.businessTraceId().equals(snapshot.traceId())) throw new ToolFailure("TRACE_MISMATCH",false);
                List<Evidence> evidence=new ArrayList<>();
                for(Fact f:snapshot.facts()) {
                    if(f==null||f.metric()==null||f.actual()==null||f.observedAt()==null||f.actual().length()>2048) throw new ToolFailure("INVALID_RESULT",false);
                    evidence.add(new Evidence("EV-"+UUID.randomUUID(),callId,snapshot.source(),tool,f.service(),snapshot.traceId(),f.metric(),f.expected(),f.actual(),f.observedAt()));
                }
                gate.complete(true,System.currentTimeMillis());
                return finish(context,new ToolResult(callId,tool,true,null,attempts,elapsed(start),List.copyOf(evidence),snapshot.data()));
            } catch(RejectedExecutionException e) { error="BULKHEAD_FULL";break;
            } catch(TimeoutException e) { error="TIMEOUT";transientFailure=true;
            } catch(InterruptedException e) { Thread.currentThread().interrupt();error="INTERRUPTED";break;
            } catch(ExecutionException e) {
                Throwable root=e.getCause();error=root instanceof ToolFailure f?f.code:"TOOL_ERROR";
                transientFailure=root instanceof ToolFailure f && f.retryable;
                if(!transientFailure) break;
            } catch(ToolFailure e) { error=e.code;transientFailure=e.retryable;if(!transientFailure)break;
            } finally { if(future!=null&&!future.isDone()) future.cancel(true); }
            if(attempts<2) {
                metrics.counter("tool_retry", "tool",tool.name()).increment();
                try { Thread.sleep(ThreadLocalRandom.current().nextLong(30,81)); } catch(InterruptedException e) { Thread.currentThread().interrupt();break; }
            }
        }
        gate.complete(!transientFailure,System.currentTimeMillis());
        return finish(context,new ToolResult(callId,tool,false,error,attempts,elapsed(start),List.of(),Map.of()));
    }
    private ToolResult finish(CallContext c,ToolResult r) {
        metrics.counter("tool_call","tool",r.tool().name(),"status",r.success()?"success":"failure").increment();
        metrics.timer("tool_call_latency","tool",r.tool().name()).record(r.latencyMs(),TimeUnit.MILLISECONDS);
        traces.event(c.aiTraceId(),"TOOL",r.tool().name(),r);return r;
    }
    private long elapsed(long s) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-s); }
    @PreDestroy void close() { pool.shutdownNow(); }
}

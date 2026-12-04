package dev.evidence.ai;

import org.smartmall.common.Json;

import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.stereotype.Service;
import static dev.evidence.ai.Domain.*;
import dev.evidence.contract.ProbeContract.*;

@Service
public class RecoveryService {
    private final DocumentStore store;private final Json json;private final AppProperties cfg;
    private final TraceRecorder traces;private final ToolExecutor tools;private final ToolBackend backend;private final EvidenceValidator validator;
    public RecoveryService(DocumentStore s,Json j,AppProperties c,TraceRecorder t,ToolExecutor e,ToolBackend b,EvidenceValidator v){store=s;json=j;cfg=c;traces=t;tools=e;backend=b;validator=v;}
    public RecoveryPlan propose(CallContext context,List<Evidence> evidence) {
        Map<String,String> preconditions=new TreeMap<>();
        for(Evidence e:evidence)if(Set.of("redis.stock","redis.reservation","mq.delivery","order.status").contains(e.metric()))preconditions.put(e.metric(),e.actualValue());
        if(!preconditions.keySet().containsAll(Set.of("redis.stock","redis.reservation","mq.delivery","order.status")))throw new ApiException(409,"MISSING_PRECONDITION","恢复条件不完整");
        String id="PLAN-"+UUID.randomUUID();Instant expires=Instant.now().plusSeconds(cfg.approvalTtlSeconds());
        String digest=sha256(id+"|"+context.businessTraceId()+"|ROLLBACK_SECKILL_STOCK|"+json.write(preconditions)+"|"+expires);
        var plan=new RecoveryPlan(id,context.aiTraceId(),context.businessTraceId(),"ROLLBACK_SECKILL_STOCK","HIGH_RISK","PROPOSED",digest,context.actor(),null,expires,Map.copyOf(preconditions),"需审批，执行前将复查业务状态");
        store.create("recovery",id,context.actor(),plan);traces.event(context.aiTraceId(),"RECOVERY","proposed",plan);return plan;
    }
    public RecoveryPlan get(String id){return store.require("recovery",id,RecoveryPlan.class);}
    public RecoveryPlan decide(String id,String digest,String actor,boolean approve,String reason) {
        var old=version(id);var p=old.value();
        if(!"PROPOSED".equals(p.status()))throw conflict("只能审批待确认计划");
        if(Instant.now().isAfter(p.expiresAt()))throw conflict("计划已过期，请重新诊断");
        if(!MessageDigest.isEqual(p.digest().getBytes(StandardCharsets.UTF_8),Objects.toString(digest,"").getBytes(StandardCharsets.UTF_8)))throw conflict("计划摘要不匹配，请刷新计划");
        var next=change(p,approve?"APPROVED":"REJECTED",actor,reason);
        save(old,next);traces.event(p.aiTraceId(),"APPROVAL",next.status(),Map.of("planId",id,"actor",actor,"reason",reason,"digest",digest));return next;
    }
    public RecoveryPlan execute(String id,String actor) {
        var old=version(id);var p=old.value();
        if(Set.of("VERIFIED","EXECUTING","UNKNOWN").contains(p.status()))return p;
        if(!"APPROVED".equals(p.status()))throw conflict("执行前必须人工批准");
        if(Instant.now().isAfter(p.expiresAt()))throw conflict("审批已过期，请重新诊断");
        var running=change(p,"EXECUTING",p.approvedBy(),"正在复查条件");save(old,running);
        CallContext c=new CallContext(p.aiTraceId(),p.traceId(),actor);
        List<ToolResult> checks=List.of(tools.execute(ToolName.REDIS,c,Map.of()),tools.execute(ToolName.ORDER,c,Map.of()),tools.execute(ToolName.MQ,c,Map.of()));
        Map<String,String> observed=new HashMap<>();validator.trusted(p.traceId(),checks).forEach(e->observed.put(e.metric(),e.actualValue()));
        if(!p.preconditions().entrySet().stream().allMatch(e->e.getValue().equals(observed.get(e.getKey()))))return transition(id,"FAILED","执行前条件已变化或证据不足；未发起写操作");
        try {
            var receipt=backend.recover(new RecoveryCommand(p.planId(),p.traceId(),p.action(),actor,p.digest()));
            traces.event(p.aiTraceId(),"ACTION",p.action(),receipt);
            if(!Set.of("APPLIED","ALREADY_APPLIED").contains(receipt.status()))return transition(id,"FAILED",receipt.message());
            return verify(id,actor);
        } catch(RuntimeException error) {
            // Network timeout may mean the operation committed. Never automatically retry a write.
            return transition(id,"UNKNOWN","写操作结果未知；请查询操作记录并调用 verify，禁止盲目重试");
        }
    }
    public RecoveryPlan verify(String id,String actor) {
        var p=get(id);if(!Set.of("EXECUTING","UNKNOWN","VERIFIED").contains(p.status()))throw conflict("当前计划不能验证");
        CallContext c=new CallContext(p.aiTraceId(),p.traceId(),actor);
        var fresh=validator.trusted(p.traceId(),List.of(tools.execute(ToolName.REDIS,c,Map.of())));
        boolean cancelled=fresh.stream().anyMatch(e->e.metric().equals("redis.reservation")&&e.actualValue().equals("CANCELLED"));
        boolean marker=fresh.stream().anyMatch(e->e.metric().equals("redis.compensation")&&e.actualValue().equals(id));
        return transition(id,cancelled&&marker?"VERIFIED":"UNKNOWN",cancelled&&marker?"已重新查询：预留已取消，幂等补偿标记匹配此计划":"未获得充分执行后证据，需要业务侧核查");
    }
    private RecoveryPlan transition(String id,String status,String message) {
        var old=version(id);var p=change(old.value(),status,old.value().approvedBy(),message);save(old,p);traces.event(p.aiTraceId(),"RECOVERY",status,p);return p;
    }
    private DocumentStore.Versioned<RecoveryPlan> version(String id){return store.get("recovery",id,RecoveryPlan.class).orElseThrow(()->new ApiException(404,"NOT_FOUND","计划不存在"));}
    private void save(DocumentStore.Versioned<RecoveryPlan> old,RecoveryPlan next){if(!store.compareAndSet("recovery",next.planId(),old.revision(),next))throw conflict("计划被并发修改，请刷新");}
    private RecoveryPlan change(RecoveryPlan p,String state,String approver,String result){return new RecoveryPlan(p.planId(),p.aiTraceId(),p.traceId(),p.action(),p.riskLevel(),state,p.digest(),p.createdBy(),approver,p.expiresAt(),p.preconditions(),result);}
    private ApiException conflict(String message){return new ApiException(409,"RECOVERY_CONFLICT",message);}
    private String sha256(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}

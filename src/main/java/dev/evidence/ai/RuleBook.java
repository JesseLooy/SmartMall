package dev.evidence.ai;

import java.util.*;
import org.springframework.stereotype.Component;
import static dev.evidence.ai.Domain.*;

/** Deterministic evidence policy: a model proposal alone never establishes a root cause. */
@Component
public class RuleBook {
    public record Rule(Fault fault,String title,Map<String,String> required,List<String> suggestions) {}
    private static Rule rule(Fault f,String title,String advice,String... kv) {
        Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);
        return new Rule(f,title,Collections.unmodifiableMap(m),List.of(advice));
    }
    public final List<Rule> rules=List.of(
        rule(Fault.LUA_SUCCESS_MQ_FAILURE,"库存预留成功，但消息明确未发送且订单未创建","仅在业务服务完成取消栅栏与幂等校验后，审批库存回补。","trace.lua","SUCCESS","redis.reservation","RESERVED","mq.delivery","CONFIRMED_NOT_SENT","order.status","NOT_FOUND"),
        rule(Fault.REDIS_DOWN,"Redis 连接被拒绝","检查 Redis 进程、监听端口与网络连通性；连接拒绝本身不能证明进程宕机。","trace.redis","ERROR","redis.ping","CONNECTION_REFUSED"),
        rule(Fault.REDIS_TIMEOUT,"Redis 调用超时","检查网络、慢命令与连接池；不能仅凭超时判断服务器故障。","trace.redis","TIMEOUT","redis.ping","TIMEOUT"),
        rule(Fault.MYSQL_POOL_EXHAUSTED,"数据库连接池获取连接超时","检查连接泄漏、长事务、慢 SQL 与池容量。","trace.mysql","POOL_TIMEOUT","mysql.pool","EXHAUSTED"),
        rule(Fault.SLOW_SQL,"数据库查询耗时异常","通过慢日志与 EXPLAIN ANALYZE 定位；避免直接在生产执行写语句分析。","trace.mysql","SLOW","mysql.slowQuery","TRUE"),
        rule(Fault.MQ_PRODUCER_TIMEOUT,"RocketMQ 生产者发送超时，投递结果未知","按消息业务键核查 Broker、Outbox 与消费记录；不得直接回补库存。","trace.mq","TIMEOUT","mq.producer","TIMEOUT"),
        rule(Fault.MQ_CONSUMER_BACKLOG,"消息消费积压","核查消费速率、失败重试与下游耗时。","trace.order","DELAYED","mq.consumer","BACKLOG"),
        rule(Fault.ORDER_SERVICE_DOWN,"订单服务不可达","检查实例健康状态与网络路由。","trace.order","UNREACHABLE","health.order","DOWN"),
        rule(Fault.USER_SERVICE_500,"用户服务返回服务端错误","关联异常日志确认具体原因。","trace.user","ERROR","health.user","HTTP_500"),
        rule(Fault.FEIGN_TIMEOUT,"Feign 下游调用超时","检查下游处理耗时与超时配置。","trace.feign","TIMEOUT","log.exception","FEIGN_TIMEOUT"),
        rule(Fault.GATEWAY_TIMEOUT,"网关请求超时","继续排查下游；网关 504 不足以确定底层根因。","trace.gateway","TIMEOUT","gateway.status","504"),
        rule(Fault.NACOS_INSTANCE_OFFLINE,"服务发现未找到健康实例","检查服务名、分组、命名空间与实例注册状态。","trace.discovery","NO_INSTANCE","nacos.healthyInstances","0"),
        rule(Fault.MQ_SUCCESS_DB_FAILURE,"消息发送成功，但消费端写入数据库失败","检查消费错误与幂等表，核实事务后再重放。","trace.mq","SUCCESS","mq.consumer","DB_INSERT_FAILED","mysql.write","FAILED"),
        rule(Fault.PAYMENT_ORDER_MISMATCH,"支付成功但订单状态未同步","查询支付回调验签与幂等处理；不要直接依赖聊天结果修改订单。","payment.status","PAID","order.status","PENDING"),
        rule(Fault.THREAD_POOL_EXHAUSTED,"业务线程池拒绝任务","检查队列积压、线程数与下游阻塞。","trace.thread","REJECTED","health.executor","REJECTED")
    );
    public Map<String,Evidence> index(List<Evidence> evidence) {
        Map<String,Evidence> out=new LinkedHashMap<>();
        for(Evidence e:evidence)out.merge(e.metric(),e,(a,b)->b.timestamp().isAfter(a.timestamp())?b:a);
        return out;
    }
    public Optional<Rule> match(List<Evidence> evidence) {
        var map=index(evidence);
        // More than one supported diagnosis is ambiguous; do not silently pick the first.
        var matches=rules.stream().filter(r->r.required().entrySet().stream().allMatch(e->map.containsKey(e.getKey())&&e.getValue().equals(map.get(e.getKey()).actualValue()))).toList();
        return matches.size()==1?Optional.of(matches.get(0)):Optional.empty();
    }
    public List<ToolName> candidates(List<Evidence> evidence,Set<ToolName> used) {
        if(!used.contains(ToolName.TRACE)) return List.of(ToolName.TRACE);
        var map=index(evidence);String stage=Optional.ofNullable(map.get("trace.failedStage")).map(Evidence::actualValue).orElse("UNKNOWN");
        List<ToolName> next=switch(stage) {
            case "REDIS" -> List.of(ToolName.REDIS,ToolName.LOG);
            case "MYSQL" -> List.of(ToolName.MYSQL,ToolName.LOG);
            case "MQ" -> {
                if(!used.contains(ToolName.MQ))yield List.of(ToolName.MQ);
                String consumer=Optional.ofNullable(map.get("mq.consumer")).map(Evidence::actualValue).orElse("");
                String delivery=Optional.ofNullable(map.get("mq.delivery")).map(Evidence::actualValue).orElse("");
                if(consumer.equals("DB_INSERT_FAILED"))yield List.of(ToolName.MYSQL);
                if(delivery.equals("CONFIRMED_NOT_SENT"))yield List.of(ToolName.REDIS,ToolName.ORDER);
                yield List.of(ToolName.LOG);
            }
            case "PAYMENT" -> List.of(ToolName.PAYMENT,ToolName.ORDER,ToolName.LOG);
            case "HEALTH" -> List.of(ToolName.HEALTH,ToolName.NACOS,ToolName.LOG);
            case "NACOS" -> List.of(ToolName.NACOS,ToolName.HEALTH);
            case "GATEWAY" -> List.of(ToolName.GATEWAY,ToolName.HEALTH,ToolName.LOG);
            case "LOG" -> List.of(ToolName.LOG,ToolName.HEALTH);
            default -> List.of();
        };
        return next.stream().filter(t->!used.contains(t)).toList();
    }
}

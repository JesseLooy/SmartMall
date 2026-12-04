package dev.evidence.ai;

import org.springframework.ai.tool.annotation.Tool;
import static dev.evidence.ai.Domain.*;
import java.util.Map;

/** Per-request, no-argument tools. Trace and actor are server-bound, never model-supplied. */
public final class ScopedTools {
    private final ToolExecutor executor;private final CallContext context;
    public ScopedTools(ToolExecutor e,CallContext c){executor=e;context=c;}
    private ToolResult run(ToolName name){return executor.execute(name,context,Map.of());}
    @Tool(name="query_trace",description="查询当前业务 Trace 的阶段事件") public ToolResult trace(){return run(ToolName.TRACE);}
    @Tool(name="query_redis",description="查询当前 Trace 关联 Redis 状态和库存预留") public ToolResult redis(){return run(ToolName.REDIS);}
    @Tool(name="query_mysql",description="查询数据库池、慢 SQL 和写入观测") public ToolResult mysql(){return run(ToolName.MYSQL);}
    @Tool(name="query_mq",description="查询消息发送、消费和可靠投递状态") public ToolResult mq(){return run(ToolName.MQ);}
    @Tool(name="query_nacos",description="查询服务发现中的健康实例") public ToolResult nacos(){return run(ToolName.NACOS);}
    @Tool(name="query_gateway",description="查询网关响应码与超时观测") public ToolResult gateway(){return run(ToolName.GATEWAY);}
    @Tool(name="query_log",description="查询当前 Trace 的已脱敏异常日志指标") public ToolResult log(){return run(ToolName.LOG);}
    @Tool(name="query_health",description="查询相关业务服务和线程池健康状态") public ToolResult health(){return run(ToolName.HEALTH);}
    @Tool(name="query_order",description="查询当前 Trace 对应订单状态") public ToolResult order(){return run(ToolName.ORDER);}
    @Tool(name="query_payment",description="查询当前 Trace 对应支付状态") public ToolResult payment(){return run(ToolName.PAYMENT);}
}

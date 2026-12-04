package dev.evidence.ai;

import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.security.core.context.SecurityContextHolder;
import static dev.evidence.ai.Domain.*;
import java.util.Map;

@Configuration
@ConditionalOnProperty(name="spring.ai.mcp.server.enabled",havingValue="true")
public class McpConfiguration {
    @Bean ToolCallbackProvider diagnosticMcpTools(ToolExecutor executor,TraceRecorder traces){return MethodToolCallbackProvider.builder().toolObjects(new McpTools(executor,traces)).build();}
    public static class McpTools {
        private final ToolExecutor executor;private final TraceRecorder traces;
        McpTools(ToolExecutor e,TraceRecorder t){executor=e;traces=t;}
        private ToolResult query(ToolName name,String traceId) {
            var auth=SecurityContextHolder.getContext().getAuthentication();
            if(auth==null||auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_OPERATOR")||a.getAuthority().equals("ROLE_ADMIN")))throw new ApiException(403,"FORBIDDEN","需要诊断权限");
            if(traceId==null||!traceId.matches("[A-Za-z0-9_-]{3,128}"))throw new ApiException(400,"INVALID_TRACE","无效 TraceId");
            return executor.execute(name,traces.begin(traceId,auth.getName(),"MCP_READ"),Map.of());
        }
        @Tool(name="query_trace",description="只读查询业务调用链事件") public ToolResult trace(@ToolParam(description="业务 TraceId")String traceId){return query(ToolName.TRACE,traceId);}
        @Tool(name="query_redis",description="只读查询 Redis 观测") public ToolResult redis(String traceId){return query(ToolName.REDIS,traceId);}
        @Tool(name="query_order",description="只读查询 Trace 关联订单") public ToolResult order(String traceId){return query(ToolName.ORDER,traceId);}
        @Tool(name="query_mq",description="只读查询 MQ 发送与消费状态") public ToolResult mq(String traceId){return query(ToolName.MQ,traceId);}
        @Tool(name="query_log",description="只读查询结构化异常指标") public ToolResult log(String traceId){return query(ToolName.LOG,traceId);}
        @Tool(name="query_service_health",description="只读查询服务健康观测") public ToolResult health(String traceId){return query(ToolName.HEALTH,traceId);}
    }
}

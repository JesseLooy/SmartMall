package dev.evidence.ai;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.ai.support.ToolCallbacks;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the real Spring AI HTTP serializer against a local protocol fixture, not an LLM. */
@SpringBootTest(classes = org.smartmall.SmartMallApplication.class, properties={"audit.datasource.url=jdbc:h2:mem:ollama;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.ai.model.chat=ollama","app.llm-enabled=true"})
class OllamaProtocolTest extends org.smartmall.MallIntegrationTest {
    static HttpServer server;static final AtomicInteger calls=new AtomicInteger();
    static {
        try {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/api/chat",exchange->{
                var tree=new ObjectMapper().readTree(exchange.getRequestBody().readAllBytes());calls.incrementAndGet();
                String message=tree.path("tools").isArray()&&!tree.path("tools").isEmpty()?"{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"function\":{\"name\":\"query_mq\",\"arguments\":{}}}]}":"{\"role\":\"assistant\",\"content\":\"{\\\"intent\\\":\\\"ORDER_QUERY\\\"}\"}";
                byte[] bytes=("{\"model\":\"qwen2.5:7b\",\"created_at\":\"2026-09-23T00:00:00Z\",\"message\":"+message+",\"done\":true,\"done_reason\":\"stop\",\"prompt_eval_count\":24,\"eval_count\":8}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
            });server.start();
        }catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.ai.ollama.base-url",()->"http://127.0.0.1:"+server.getAddress().getPort());}
    @Autowired SpringAiModelProvider provider;@Autowired ToolExecutor executor;@Autowired TraceRecorder trace;
    @Test void realSpringAiParsesUsageAndStructuredText(){var r=provider.call("输出 JSON","查询订单",List.of());assertTrue(r.text().contains("ORDER_QUERY"));assertEquals(24,r.promptTokens());assertEquals(8,r.outputTokens());}
    @Test void toolSelectionDoesNotExecuteAutomatically(){var c=trace.begin("unknown","operator","TEST");var callbacks=Arrays.stream(ToolCallbacks.from(new ScopedTools(executor,c))).filter(t->t.getToolDefinition().name().equals("query_mq")).toList();int before=calls.get();var r=provider.call("选择工具","消息超时",callbacks);assertEquals(List.of("query_mq"),r.toolNames());assertEquals(1,calls.get()-before);assertTrue(trace.replay(c.aiTraceId()).stream().noneMatch(e->e.get("type").equals("TOOL")));}
    @AfterAll static void shutdown(){server.stop(0);}
}

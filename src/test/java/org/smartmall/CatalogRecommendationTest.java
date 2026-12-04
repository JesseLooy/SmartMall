package org.smartmall;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.agent.ai_service.entity.VectorSearchResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "spring.datasource.url=jdbc:h2:mem:recommend;MODE=MySQL;NON_KEYWORDS=USER")
class CatalogRecommendationTest extends MallIntegrationTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicReference<String> rankingPrompt = new AtomicReference<>();
    private static HttpServer ollama;

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate businessJdbcTemplate;
    @MockitoBean(name = "pgJdbcTemplate") JdbcTemplate vectors;

    @DynamicPropertySource
    static void modelEndpoint(DynamicPropertyRegistry properties) throws IOException {
        ollama = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ollama.createContext("/api/chat", CatalogRecommendationTest::chat);
        ollama.createContext("/api/embed", exchange ->
                reply(exchange, Map.of("model", "test", "embeddings", List.of(List.of(0.25, 0.5)))));
        ollama.start();
        properties.add("spring.ai.ollama.base-url", () -> "http://127.0.0.1:" + ollama.getAddress().getPort());
    }

    private static void chat(HttpExchange exchange) throws IOException {
        var messages = JSON.readTree(exchange.getRequestBody()).path("messages");
        String instruction = messages.path(0).path("content").asText();
        String content;
        if (instruction.contains("意图分类器")) {
            content = "PRODUCT_RECOMMEND";
        } else if (instruction.contains("semanticQuery")) {
            content = "{\"semanticQuery\":\"keyboard\",\"brand\":\"Acme\",\"maxPrice\":100}";
        } else {
            rankingPrompt.set(messages.toString());
            content = "[{\"productId\":999,\"reason\":\"invented\"},{\"productId\":11,\"reason\":\"within budget\"}]";
        }
        reply(exchange, Map.of("model", "test", "created_at", "2026-01-01T00:00:00Z", "done", true,
                "message", Map.of("role","assistant","content",content)));
    }

    private static void reply(HttpExchange exchange, Object body) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(body);
        try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @AfterAll
    static void stopModel() {
        if (ollama != null) ollama.stop(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storefrontChecksDatabaseConstraintsAndDiscardsInventedIds() {
        businessJdbcTemplate.update("""
                INSERT INTO product(product_id, product_name, price, stock, status, brand) VALUES
                (11,'allowed-keyboard',90,1,1,'Acme'), (12,'over-budget',101,1,1,'Acme'),
                (13,'wrong-brand',80,1,1,'Other'), (14,'out-of-stock',70,0,1,'Acme')
                """);
        doReturn(List.of(new VectorSearchResult(14L,0.1), new VectorSearchResult(12L,0.2),
                new VectorSearchResult(13L,0.3), new VectorSearchResult(11L,0.4)))
                .when(vectors).query(contains("embedding <=>"), any(PreparedStatementSetter.class), any(RowMapper.class));
        var response = http.postForEntity("/ai/chat", Map.of("msg","Acme keyboard under 100"), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().path("code").asInt()).isEqualTo(200);
        var products = response.getBody().at("/data/products");
        assertThat(products.size()).isEqualTo(1);
        assertThat(products.path(0).at("/product/productId").asLong()).isEqualTo(11L);
        assertThat(rankingPrompt.get()).contains("allowed-keyboard").doesNotContain("over-budget","wrong-brand","out-of-stock");
    }
}

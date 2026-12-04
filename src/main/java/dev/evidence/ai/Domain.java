package dev.evidence.ai;

import java.time.Instant;
import java.util.*;

public final class Domain {
    private Domain() {
    }

    public enum Intent {PRODUCT_RECOMMEND, ORDER_QUERY, PAYMENT_QUERY, COUPON_QUERY, AFTER_SALES, SYSTEM_DIAGNOSIS, FAQ}

    public enum Status {SUCCESS, INSUFFICIENT_EVIDENCE, FAILED}

    public enum ToolName {TRACE, REDIS, MYSQL, MQ, NACOS, GATEWAY, LOG, HEALTH, PRODUCT, ORDER, PAYMENT, COUPON, AFTER_SALES}

    public enum Fault {
        REDIS_DOWN, REDIS_TIMEOUT, MYSQL_POOL_EXHAUSTED, SLOW_SQL,
        MQ_PRODUCER_TIMEOUT, MQ_CONSUMER_BACKLOG, ORDER_SERVICE_DOWN,
        USER_SERVICE_500, FEIGN_TIMEOUT, GATEWAY_TIMEOUT, NACOS_INSTANCE_OFFLINE,
        LUA_SUCCESS_MQ_FAILURE, MQ_SUCCESS_DB_FAILURE, PAYMENT_ORDER_MISMATCH, THREAD_POOL_EXHAUSTED
    }

    public record CallContext(String aiTraceId, String businessTraceId, String actor) {
    }

    public record Evidence(String evidenceId, String callId, String source, ToolName toolName,
                           String serviceName, String traceId, String metric, String expectedValue,
                           String actualValue, Instant timestamp) {
    }

    public record ToolResult(String callId, ToolName tool, boolean success, String errorType,
                             int attempts, long latencyMs, List<Evidence> evidences, Map<String, Object> data) {
    }

    public record DiagnosisResult(String aiTraceId, String traceId, Status status, Fault faultType,
                                  String rootCause, Double confidence, String confidenceMeaning,
                                  List<String> citedEvidenceIds, List<Evidence> evidences,
                                  List<String> affectedServices,
                                  List<String> suggestions, int toolCalls, long latencyMs, String engine,
                                  String environment,
                                  String recoveryPlanId) {
    }

    public record Product(int productId, String name, String category, double price, String description) {
    }

    public record RecommendProduct(int productId, String reason, Product product) {
    }

    public record ChatResult(String aiTraceId, String sessionId, Intent intent, String answer,
                             List<RecommendProduct> products, List<ToolResult> tools, boolean fallback, String model) {
    }

    public record IntentDecision(Intent intent, String engine) {
    }

    public record Message(String role, String content, Instant time) {
    }

    public record Session(String sessionId, String userId, String summary, List<Message> messages,
                          Intent lastIntent, String lastOrderId, Instant updatedAt) {
    }

    public record RecoveryPlan(String planId, String aiTraceId, String traceId, String action,
                               String riskLevel, String status, String digest, String createdBy, String approvedBy,
                               Instant expiresAt, Map<String, String> preconditions, String result) {
    }

    public record FaultCase(String caseId, Fault faultType, String title, Set<String> expectedMetrics,
                            Set<ToolName> expectedTools) {
    }
}

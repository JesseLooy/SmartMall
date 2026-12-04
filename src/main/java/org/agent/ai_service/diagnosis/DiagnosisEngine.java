package org.agent.ai_service.diagnosis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A deliberately conservative baseline; rules are auditable and produce exact evidence IDs. */
public final class DiagnosisEngine {
    private static final Map<ObservationKind, RootCause> DIRECT_RULES = new EnumMap<>(ObservationKind.class);
    static {
        DIRECT_RULES.put(ObservationKind.REDIS_CONNECTION_FAILED, RootCause.REDIS_CONNECTION_FAILED);
        DIRECT_RULES.put(ObservationKind.REDIS_REQUEST_TIMEOUT, RootCause.REDIS_REQUEST_TIMEOUT);
        DIRECT_RULES.put(ObservationKind.MYSQL_POOL_EXHAUSTED, RootCause.MYSQL_POOL_EXHAUSTED);
        DIRECT_RULES.put(ObservationKind.MYSQL_SLOW_QUERY, RootCause.MYSQL_SLOW_QUERY);
        DIRECT_RULES.put(ObservationKind.MQ_SEND_FAILED, RootCause.MQ_SEND_FAILED);
        DIRECT_RULES.put(ObservationKind.MQ_CONSUMER_BACKLOG, RootCause.MQ_CONSUMER_BACKLOG);
        DIRECT_RULES.put(ObservationKind.USER_SERVICE_UNAVAILABLE, RootCause.USER_SERVICE_UNAVAILABLE);
        DIRECT_RULES.put(ObservationKind.ORDER_SERVICE_HTTP_500, RootCause.ORDER_SERVICE_HTTP_500);
        DIRECT_RULES.put(ObservationKind.GATEWAY_TIMEOUT, RootCause.GATEWAY_TIMEOUT);
        DIRECT_RULES.put(ObservationKind.FEIGN_TIMEOUT, RootCause.FEIGN_TIMEOUT);
        DIRECT_RULES.put(ObservationKind.NACOS_INSTANCE_MISSING, RootCause.NACOS_INSTANCE_MISSING);
        DIRECT_RULES.put(ObservationKind.SERVICE_THREAD_POOL_EXHAUSTED, RootCause.SERVICE_THREAD_POOL_EXHAUSTED);
    }

    public DiagnosisResult diagnose(String traceId, List<Evidence> toolObservations) {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("traceId is required");
        }
        if (toolObservations == null) {
            throw new IllegalArgumentException("toolObservations is required");
        }
        List<Evidence> accepted = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Evidence evidence : toolObservations) {
            if (evidence != null && traceId.equals(evidence.traceId()) && ids.add(evidence.observationId())) {
                accepted.add(evidence);
            }
        }
        accepted.sort(Comparator.comparing(Evidence::timestamp));
        Map<String, Map<ObservationKind, Evidence>> groups = new LinkedHashMap<>();
        for (Evidence evidence : accepted) {
            if (evidence.correlationId() != null && !evidence.correlationId().isBlank()) {
                groups.computeIfAbsent(evidence.correlationId(), ignored -> new EnumMap<>(ObservationKind.class))
                        .putIfAbsent(evidence.kind(), evidence);
            }
        }
        List<DiagnosisResult> compositeResults = new ArrayList<>();
        for (Map<ObservationKind, Evidence> first : groups.values()) {
            addIfPresent(compositeResults, composite(first, RootCause.MQ_SEND_FAILED_AFTER_LUA,
                    ObservationKind.REDIS_LUA_STOCK_DECREMENTED,
                    ObservationKind.MQ_SEND_FAILED,
                    ObservationKind.ORDER_NOT_FOUND));
            addIfPresent(compositeResults, composite(first, RootCause.PAYMENT_STATE_NOT_UPDATED,
                    ObservationKind.PAYMENT_CONFIRMED,
                    ObservationKind.ORDER_STATUS_UNPAID_AFTER_SLA));
            addIfPresent(compositeResults, composite(first, RootCause.ORDER_CREATE_FAILED_AFTER_LUA,
                    ObservationKind.REDIS_LUA_STOCK_DECREMENTED,
                    ObservationKind.ORDER_CREATE_FAILED));
        }
        if (compositeResults.size() == 1) return compositeResults.get(0);
        if (compositeResults.size() > 1) return insufficient();

        List<Evidence> direct = accepted.stream().filter(e -> DIRECT_RULES.containsKey(e.kind())).toList();
        Set<RootCause> causes = new HashSet<>();
        direct.forEach(e -> causes.add(DIRECT_RULES.get(e.kind())));
        if (causes.size() == 1) {
            return result(causes.iterator().next(), direct);
        }
        return insufficient();
    }

    private static void addIfPresent(List<DiagnosisResult> results, DiagnosisResult result) {
        if (result != null) results.add(result);
    }

    private static DiagnosisResult insufficient() {
        return new DiagnosisResult(RootCause.INSUFFICIENT_EVIDENCE, null,
                List.of(), List.of(), List.of("当前证据不足或存在多个故障信号，无法确定根因；请检查该 TraceId 的结构化事件和对应服务日志"));
    }

    private DiagnosisResult composite(Map<ObservationKind, Evidence> first, RootCause cause,
                                      ObservationKind... required) {
        if (!Arrays.stream(required).allMatch(first::containsKey)) return null;
        List<Evidence> proof = Arrays.stream(required).map(first::get).toList();
        // A trace may contain multiple business operations; joining by trace alone is unsafe.
        String key = proof.get(0).correlationId();
        if (key == null || key.isBlank() || proof.stream().anyMatch(e -> !key.equals(e.correlationId()))) {
            return null;
        }
        for (int i = 1; i < proof.size(); i++) {
            if (proof.get(i).timestamp().isBefore(proof.get(i - 1).timestamp())) return null;
        }
        if (Duration.between(proof.get(0).timestamp(), proof.get(proof.size() - 1).timestamp()).toMinutes() > 30) {
            return null;
        }
        return result(cause, proof);
    }

    private DiagnosisResult result(RootCause cause, List<Evidence> proof) {
        List<String> services = proof.stream().map(Evidence::source).distinct().toList();
        List<String> suggestions = switch (cause) {
            case MQ_SEND_FAILED, MQ_SEND_FAILED_AFTER_LUA -> List.of(
                    "核对消息发送结果和该请求的订单写入状态", "检查失败请求的库存补偿或重试记录，避免直接重复扣减");
            case PAYMENT_STATE_NOT_UPDATED -> List.of(
                    "核对支付回调幂等日志与数据库订单状态更新记录");
            default -> List.of("检查关联 Tool 记录和服务日志中的原始错误及时间范围");
        };
        return new DiagnosisResult(cause, null, proof, services, suggestions);
    }
}

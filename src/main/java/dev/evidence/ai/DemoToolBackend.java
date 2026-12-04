package dev.evidence.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import dev.evidence.contract.ProbeContract.*;

import static dev.evidence.ai.Domain.*;

import java.time.*;
import java.util.*;

/**
 * Isolated, explicitly simulated fixtures. Never used by live tools.
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "demo", matchIfMissing = true)
public class DemoToolBackend implements ToolBackend {
    private final DocumentStore store;

    public record Scenario(String traceId, Map<String, String> facts, Instant timestamp) {
    }

    public DemoToolBackend(DocumentStore store) {
        this.store = store;
    }

    public static final List<Product> PRODUCTS = List.of(
            new Product(1001, "星河 S12 手机", "手机", 3999, "256GB，长续航，日常摄影"),
            new Product(1002, "极光 Pro 手机", "手机", 5299, "512GB，高性能，游戏"),
            new Product(1003, "轻羽 Air 笔记本", "电脑", 4599, "16GB 内存，轻薄办公"),
            new Product(1004, "视界 27 显示器", "显示器", 1799, "27 英寸，2K，165Hz，游戏"),
            new Product(1005, "疾风 G5 鼠标", "鼠标", 199, "轻量无线，游戏"),
            new Product(1006, "静音 K8 键盘", "键盘", 299, "机械轴，无线办公"),
            new Product(1007, "云声耳机", "耳机", 499, "主动降噪，蓝牙"),
            new Product(1008, "星河 S10 手机", "手机", 2399, "128GB，入门，长续航"));

    public String inject(String caseId) {
        String id = "demo-" + UUID.randomUUID();
        Map<String, String> f = new LinkedHashMap<>();
        f.put("trace.failedStage", "NONE");
        f.put("trace.lua", "SUCCESS");
        f.put("redis.ping", "OK");
        f.put("redis.reservation", "NONE");
        f.put("redis.stock", "100");
        f.put("mq.producer", "SUCCESS");
        f.put("mq.delivery", "DELIVERED");
        f.put("order.status", "CREATED");
        f.put("mysql.write", "SUCCESS");
        f.put("payment.status", "UNPAID");
        f.put("nacos.healthyInstances", "1");
        switch (caseId) {
            case "F01" ->
                    put(f, "trace.failedStage", "REDIS", "trace.redis", "ERROR", "redis.ping", "CONNECTION_REFUSED");
            case "F02" -> put(f, "trace.failedStage", "REDIS", "trace.redis", "TIMEOUT", "redis.ping", "TIMEOUT");
            case "F03" ->
                    put(f, "trace.failedStage", "MYSQL", "trace.mysql", "POOL_TIMEOUT", "mysql.pool", "EXHAUSTED");
            case "F04" -> put(f, "trace.failedStage", "MYSQL", "trace.mysql", "SLOW", "mysql.slowQuery", "TRUE");
            case "F05" ->
                    put(f, "trace.failedStage", "MQ", "trace.mq", "TIMEOUT", "mq.producer", "TIMEOUT", "mq.delivery", "UNKNOWN");
            case "F06" -> put(f, "trace.failedStage", "MQ", "trace.order", "DELAYED", "mq.consumer", "BACKLOG");
            case "F07" -> put(f, "trace.failedStage", "HEALTH", "trace.order", "UNREACHABLE", "health.order", "DOWN");
            case "F08" -> put(f, "trace.failedStage", "HEALTH", "trace.user", "ERROR", "health.user", "HTTP_500");
            case "F09" ->
                    put(f, "trace.failedStage", "LOG", "trace.feign", "TIMEOUT", "log.exception", "FEIGN_TIMEOUT");
            case "F10" -> put(f, "trace.failedStage", "GATEWAY", "trace.gateway", "TIMEOUT", "gateway.status", "504");
            case "F11" ->
                    put(f, "trace.failedStage", "NACOS", "trace.discovery", "NO_INSTANCE", "nacos.healthyInstances", "0");
            case "F12" ->
                    put(f, "trace.failedStage", "MQ", "trace.mq", "FAILED", "mq.producer", "FAILED", "mq.delivery", "CONFIRMED_NOT_SENT", "redis.reservation", "RESERVED", "redis.stock", "99", "order.status", "NOT_FOUND");
            case "F13" ->
                    put(f, "trace.failedStage", "MQ", "trace.mq", "SUCCESS", "mq.consumer", "DB_INSERT_FAILED", "mysql.write", "FAILED");
            case "F14" -> put(f, "trace.failedStage", "PAYMENT", "payment.status", "PAID", "order.status", "PENDING");
            case "F15" ->
                    put(f, "trace.failedStage", "HEALTH", "trace.thread", "REJECTED", "health.executor", "REJECTED");
            case "HEALTHY" -> {
            }
            default -> throw new ApiException(400, "UNKNOWN_CASE", "未知故障用例");
        }
        store.create("sandbox", id, "admin", new Scenario(id, Map.copyOf(f), Instant.now()));
        return id;
    }

    private static void put(Map<String, String> m, String... kv) {
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
    }

    public void reset(String traceId) {
        store.delete("sandbox", traceId);
    }

    @Override
    public Snapshot query(ToolName tool, CallContext c, Map<String, String> p) {
        if (tool == ToolName.PRODUCT) return products(p);
        if (c.businessTraceId() == null || c.businessTraceId().isBlank()) return customer(tool, c, p);
        Scenario scene = store.get("sandbox", c.businessTraceId(), Scenario.class).map(DocumentStore.Versioned::value).orElseThrow(() -> new ToolFailure("NOT_FOUND", false));
        String prefix = switch (tool) {
            case ORDER -> "order.";
            case PAYMENT -> "payment.";
            default -> tool.name().toLowerCase() + ".";
        };
        List<Fact> facts = scene.facts().entrySet().stream().filter(e -> e.getKey().startsWith(prefix))
                .map(e -> new Fact(e.getKey(), e.getValue(), "See rule policy", tool.name().toLowerCase() + "-service", scene.timestamp())).toList();
        return new Snapshot("SIMULATED", scene.traceId(), facts, Map.of("simulation", true));
    }

    private Snapshot products(Map<String, String> p) {
        double max;
        try {
            max = Double.parseDouble(p.getOrDefault("maxPrice", "1000000"));
            if (!Double.isFinite(max) || max < 0) throw new IllegalArgumentException();
        } catch (Exception e) {
            throw new ToolFailure("BAD_ARGUMENTS", false);
        }
        String category = p.getOrDefault("category", "");
        var products = PRODUCTS.stream().filter(x -> x.price() <= max).filter(x -> category.isBlank() || category.equals(x.category())).limit(6).toList();
        return new Snapshot("SIMULATED", null, List.of(), Map.of("products", products));
    }

    private Snapshot customer(ToolName tool, CallContext c, Map<String, String> p) {
        String id = p.getOrDefault("orderId", "");
        if (tool == ToolName.ORDER || tool == ToolName.PAYMENT) {
            if (!id.equals("10001") || !c.actor().equals("customer")) throw new ToolFailure("NOT_FOUND", false);
            return new Snapshot("SIMULATED", null, List.of(), Map.of("orderId", id, "status", tool == ToolName.PAYMENT ? "PAID" : "WAIT_SHIP", "message", tool == ToolName.PAYMENT ? "支付已完成" : "订单已付款，等待发货"));
        }
        if (tool == ToolName.COUPON)
            return new Snapshot("SIMULATED", null, List.of(), Map.of("message", "示例满减券需满 200 元、在有效期内且商品适用；请提供券号核对。"));
        if (tool == ToolName.AFTER_SALES)
            return new Snapshot("SIMULATED", null, List.of(), Map.of("message", "售后咨询已受理，请通过订单页申请售后。当前工具仅查询规则，不执行退款。"));
        throw new ToolFailure("BAD_ARGUMENTS", false);
    }

    @Override
    @Transactional("auditTransactions")
    public RecoveryReceipt recover(RecoveryCommand command) {
        var old = store.get("sandbox", command.traceId(), Scenario.class).orElseThrow(() -> new ToolFailure("NOT_FOUND", false));
        var f = new LinkedHashMap<>(old.value().facts());
        if ("CANCELLED".equals(f.get("redis.reservation")))
            return new RecoveryReceipt(command.planId(), "ALREADY_APPLIED", "预留已取消，不重复回补");
        if (!"ROLLBACK_SECKILL_STOCK".equals(command.action()) || !"RESERVED".equals(f.get("redis.reservation")) || !"CONFIRMED_NOT_SENT".equals(f.get("mq.delivery")) || !"NOT_FOUND".equals(f.get("order.status")))
            throw new ToolFailure("PRECONDITION_CHANGED", false);
        f.put("redis.reservation", "CANCELLED");
        f.put("redis.stock", Integer.toString(Integer.parseInt(f.get("redis.stock")) + 1));
        f.put("redis.compensation", command.planId());
        if (!store.compareAndSet("sandbox", command.traceId(), old.revision(), new Scenario(command.traceId(), f, Instant.now())))
            throw new ToolFailure("CONCURRENT_CHANGE", false);
        return new RecoveryReceipt(command.planId(), "APPLIED", "模拟库存回补已执行");
    }
}

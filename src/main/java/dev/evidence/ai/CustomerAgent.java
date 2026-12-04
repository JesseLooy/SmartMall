package dev.evidence.ai;

import org.smartmall.common.Json;

import java.util.*;
import java.util.regex.*;

import org.springframework.stereotype.Service;
import io.micrometer.core.instrument.MeterRegistry;

import static dev.evidence.ai.Domain.*;

@Service
public class CustomerAgent {
    private final ConversationManager sessions;
    private final IntentClassifier classifier;
    private final ToolExecutor tools;
    private final TraceRecorder trace;
    private final ModelGateway model;
    private final Json json;
    private final AppProperties cfg;
    private final MeterRegistry metrics;

    public CustomerAgent(ConversationManager s, IntentClassifier i, ToolExecutor t, TraceRecorder tr, ModelGateway m, Json j, AppProperties cfg, MeterRegistry metrics) {
        sessions = s;
        classifier = i;
        tools = t;
        trace = tr;
        model = m;
        json = j;
        this.cfg = cfg;
        this.metrics = metrics;
    }

    public record Selection(List<Integer> productIds) {
    }

    public ChatResult chat(String sessionId, String message, String actor) {
        synchronized (sessions.lock(actor, sessionId)) {
            var version = sessions.load(sessionId, actor);
            var session = version.value();
            var c = trace.begin(null, actor, "CHAT");
            var decision = classifier.classify(message, session, c);
            var intent = decision.intent();
            trace.event(c.aiTraceId(), "INTENT", "classify", decision);
            List<ToolResult> calls = new ArrayList<>();
            List<RecommendProduct> recommendations = new ArrayList<>();
            String answer;
            boolean fallback = decision.engine().equals("RULE_FALLBACK");
            String orderId = extractOrder(message, session.lastOrderId());
            if (intent == Intent.PRODUCT_RECOMMEND) {
                String constraints = message;
                // Reuse user constraints only, never previous assistant text as a source of product facts.
                if (session.lastIntent() == Intent.PRODUCT_RECOMMEND)
                    constraints = session.messages().stream().filter(m -> m.role().equals("user")).map(Message::content).reduce("", (a, b) -> a + " " + b) + " " + message;
                Map<String, String> parameters = productParameters(constraints);
                var result = tools.execute(ToolName.PRODUCT, c, parameters);
                calls.add(result);
                if (!result.success()) answer = "商品查询暂时失败（" + result.errorType() + "），请稍后重试。";
                else {
                    List<Product> products = Arrays.asList(json.convert(result.data().getOrDefault("products", List.of()), Product[].class));
                    var ids = products.stream().map(Product::productId).toList();
                    var selected = model.structured(c, "recommend", "{\"productIds\":[整数商品ID]}", Map.of("message", message, "candidates", products, "summary", session.summary()), Selection.class,
                            s -> s != null && s.productIds() != null && s.productIds().size() <= 3 && new HashSet<>(s.productIds()).size() == s.productIds().size() && ids.containsAll(s.productIds()) && (products.isEmpty() || !s.productIds().isEmpty()));
                    fallback |= selected.isEmpty();
                    var chosen = selected.map(Selection::productIds).orElseGet(() -> ids.stream().limit(3).toList());
                    for (int id : chosen)
                        products.stream().filter(p -> p.productId() == id).findFirst().ifPresent(p -> recommendations.add(new RecommendProduct(id, "价格 ¥" + p.price() + "；" + p.description(), p)));
                    answer = recommendations.isEmpty() ? "当前检索结果没有符合条件的商品，可以调整预算或类别。" : "找到以下候选商品，价格与属性来自商品工具。";
                }
            } else if (Set.of(Intent.ORDER_QUERY, Intent.PAYMENT_QUERY).contains(intent) && orderId.isBlank())
                answer = "请提供订单号，我会按当前登录用户查询。";
            else if (Set.of(Intent.ORDER_QUERY, Intent.PAYMENT_QUERY, Intent.COUPON_QUERY, Intent.AFTER_SALES).contains(intent)) {
                ToolName name = switch (intent) {
                    case ORDER_QUERY -> ToolName.ORDER;
                    case PAYMENT_QUERY -> ToolName.PAYMENT;
                    case COUPON_QUERY -> ToolName.COUPON;
                    default -> ToolName.AFTER_SALES;
                };
                var result = tools.execute(name, c, Map.of("orderId", orderId));
                calls.add(result);
                answer = result.success() ? Objects.toString(result.data().get("message"), "已完成查询，请查看工具返回的状态。") : ("NOT_FOUND".equals(result.errorType()) ? "未找到属于当前账号的订单，请核对订单号。" : "查询失败（" + result.errorType() + "），请稍后重试。");
            } else if (intent == Intent.SYSTEM_DIAGNOSIS)
                answer = "请在故障诊断页面提供业务 TraceId。诊断功能需要运维权限。";
            else answer = "我可以帮助你筛选商品、查询订单和支付状态、解释优惠券及售后规则。请描述具体问题。";
            sessions.append(version, message, answer, intent, orderId);
            var response = new ChatResult(c.aiTraceId(), session.sessionId(), intent, answer, List.copyOf(recommendations), calls, fallback, model.available() ? cfg.model() : "DISABLED");
            trace.event(c.aiTraceId(), "CHAT", "final", response);
            metrics.counter("ai_request", "kind", "chat", "status", "SUCCESS").increment();
            return response;
        }
    }

    static String extractOrder(String text, String previous) {
        var m = Pattern.compile("(?:订单(?:号)?[:： ]*)(\\d{4,20})|^(\\d{5,20})$").matcher(text);
        return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : Objects.toString(previous, "");
    }

    static Map<String, String> productParameters(String message) {
        String category = "";
        int last = -1;
        for (String k : List.of("手机", "电脑", "显示器", "鼠标", "键盘", "耳机")) {
            int i = message.lastIndexOf(k);
            if (i > last) {
                last = i;
                category = k;
            }
        }
        String max = "1000000";
        int pricePosition = -1;
        var matcher = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:元)?\\s*(?:以内|以下|左右|预算)").matcher(message);
        while (matcher.find()) {
            max = matcher.group(1);
            pricePosition = matcher.start();
        }
        var before = Pattern.compile("(?:预算|不超过|最多)\\s*(\\d+(?:\\.\\d+)?)").matcher(message);
        while (before.find()) if (before.start() > pricePosition) {
            max = before.group(1);
            pricePosition = before.start();
        }
        return Map.of("category", category, "maxPrice", max, "query", message.substring(Math.max(0, message.length() - 500)));
    }
}

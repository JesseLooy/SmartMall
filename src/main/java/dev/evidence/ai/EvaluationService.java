package dev.evidence.ai;

import org.smartmall.common.Json;

import java.util.*;
import java.time.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import static dev.evidence.ai.Domain.*;

@Service
public class EvaluationService {
    private final DiagnosisAgent agent;
    private final ObjectProvider<DemoToolBackend> demo;
    private final IntentClassifier classifier;
    private final TraceRecorder trace;
    private final DocumentStore store;
    private final Json json;
    private final ToolExecutor tools;
    private final AppProperties cfg;
    private final AtomicBoolean running = new AtomicBoolean();
    private final CustomerAgent customer;

    public record IntentCase(String text, Intent expected) {
    }

    public EvaluationService(DiagnosisAgent a, ObjectProvider<DemoToolBackend> d, IntentClassifier i, TraceRecorder t, DocumentStore s, Json j, ToolExecutor tools, AppProperties cfg, CustomerAgent customer) {
        agent = a;
        demo = d;
        classifier = i;
        trace = t;
        store = s;
        json = j;
        this.tools = tools;
        this.cfg = cfg;
        this.customer = customer;
    }

    public List<FaultCase> cases() {
        return Arrays.asList(json.read(resource("evaluation/faults.json"), FaultCase[].class));
    }

    public Map<String, Object> run(String kind, String actor) {
        if (!cfg.demo())
            throw new ApiException(409, "DEMO_EVAL_DISABLED", "内置数据集只允许在 demo 模式评测；live 请使用独立带标签数据集脚本");
        if (!running.compareAndSet(false, true)) throw new ApiException(409, "EVALUATION_RUNNING", "已有评测正在执行");
        try {
            String id = "EVAL-" + UUID.randomUUID();
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("id", id);
            report.put("kind", kind);
            report.put("environment", "SIMULATED");
            report.put("createdAt", Instant.now());
            report.put("llmEnabled", cfg.llmEnabled());
            report.put("model", cfg.llmEnabled() ? cfg.model() : "DISABLED");
            report.put("warning", "内置开发回归集，非独立测试集；不能作为生产诊断准确率或模型泛化能力。");
            if (kind.equals("intent")) evalIntent(actor, rows, report);
            else if (kind.equals("diagnosis")) evalDiagnosis(actor, rows, report);
            else if (kind.equals("tool")) evalTools(actor, rows, report);
            else throw new ApiException(400, "INVALID_EVALUATION", "评测类型不支持");
            report.put("cases", rows);
            store.create("evaluation", id, actor, report);
            return report;
        } finally {
            running.set(false);
        }
    }

    private void evalIntent(String actor, List<Map<String, Object>> rows, Map<String, Object> report) {
        var data = resource("evaluation/intents.json");
        var cases = json.read(data, IntentCase[].class);
        int correct = 0;
        Map<String, Integer> confusion = new TreeMap<>();
        var session = new Session("eval", actor, "", List.of(), Intent.FAQ, "", Instant.now());
        for (var sample : cases) {
            var c = trace.begin(null, actor, "EVALUATION_INTENT");
            var answer = classifier.classify(sample.text(), session, c);
            boolean ok = answer.intent() == sample.expected();
            if (ok) correct++;
            confusion.merge(sample.expected() + " -> " + answer.intent(), 1, Integer::sum);
            rows.add(Map.of("text", sample.text(), "expected", sample.expected(), "actual", answer.intent(), "engine", answer.engine(), "correct", ok, "aiTraceId", c.aiTraceId()));
        }
        report.put("accuracy", ratio(correct, cases.length));
        report.put("correct", correct);
        report.put("total", cases.length);
        report.put("confusionMatrix", confusion);
        report.put("datasetSha256", sha(data));
    }

    private void evalDiagnosis(String actor, List<Map<String, Object>> rows, Map<String, Object> report) {
        int correct = 0;
        double coverage = 0;
        int calls = 0;
        long latency = 0;
        int selectionCorrect = 0;
        for (var sample : cases()) {
            String tid = demo.getObject().inject(sample.caseId());
            try {
                // Expected fault labels and expected tool lists are never sent to the agent.
                var result = agent.diagnose(tid, "请根据观测诊断此次业务请求", actor);
                boolean ok = result.status() == Status.SUCCESS && result.faultType() == sample.faultType();
                if (ok) correct++;
                Set<String> obtained = new HashSet<>();
                result.evidences().forEach(e -> obtained.add(e.metric()));
                double cov = (double) sample.expectedMetrics().stream().filter(obtained::contains).count() / sample.expectedMetrics().size();
                coverage += cov;
                calls += result.toolCalls();
                latency += result.latencyMs();
                Set<ToolName> actualTools = new HashSet<>();
                result.evidences().forEach(e -> actualTools.add(e.toolName()));
                boolean selection = actualTools.equals(sample.expectedTools());
                if (selection) selectionCorrect++;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("caseId", sample.caseId());
                row.put("expected", sample.faultType());
                row.put("actual", result.faultType());
                row.put("correct", ok);
                row.put("evidenceCoverage", cov);
                row.put("toolSetExactMatch", selection);
                row.put("toolCalls", result.toolCalls());
                row.put("latencyMs", result.latencyMs());
                row.put("aiTraceId", result.aiTraceId());
                rows.add(row);
            } finally {
                demo.getObject().reset(tid);
            }
        }
        int total = rows.size();
        report.put("total", total);
        report.put("correct", correct);
        report.put("rootCauseAccuracy", ratio(correct, total));
        report.put("evidenceCoverage", coverage / total);
        report.put("toolSetExactMatch", ratio(selectionCorrect, total));
        report.put("averageToolCalls", (double) calls / total);
        report.put("averageLatencyMs", (double) latency / total);
        report.put("datasetSha256", sha(resource("evaluation/faults.json")));
    }

    private void evalTools(String actor, List<Map<String, Object>> rows, Map<String, Object> report) {
        int success = 0, expectedOutcomes = 0;
        var c = trace.begin(null, "customer", "EVALUATION_TOOL");
        record Case(ToolName name, Map<String, String> args, boolean expectedSuccess) {
        }
        var cases = List.of(new Case(ToolName.PRODUCT, Map.of("category", "手机", "maxPrice", "5000"), true), new Case(ToolName.ORDER, Map.of("orderId", "10001"), true), new Case(ToolName.PAYMENT, Map.of("orderId", "10001"), true), new Case(ToolName.ORDER, Map.of("orderId", "99999"), false), new Case(ToolName.PRODUCT, Map.of("maxPrice", "oops"), false));
        for (var sample : cases) {
            var r = tools.execute(sample.name(), c, sample.args());
            if (r.success()) success++;
            boolean ok = r.success() == sample.expectedSuccess();
            if (ok) expectedOutcomes++;
            rows.add(Map.of("tool", sample.name(), "success", r.success(), "expectedSuccess", sample.expectedSuccess(), "outcomeCorrect", ok, "error", Objects.toString(r.errorType(), ""), "attempts", r.attempts()));
        }
        report.put("totalLogicalCalls", cases.size());
        report.put("successfulLogicalCalls", success);
        report.put("toolCallSuccessRate", ratio(success, cases.size()));
        report.put("expectedOutcomeAccuracy", ratio(expectedOutcomes, cases.size()));
        report.put("metricDefinition", "逻辑调用成功率分母包括预期的错误输入与不存在订单。路由准确率单独在带标签的客服输入集上计算；规则兜底与模型模式均按实际配置运行。");
        record RoutingCase(String message, ToolName tool, Map<String, String> expectedArguments) {
        }
        var routing = List.of(new RoutingCase("推荐5000元以内的手机", ToolName.PRODUCT, Map.of("category", "手机", "maxPrice", "5000")),
                new RoutingCase("预算300，推荐鼠标", ToolName.PRODUCT, Map.of("category", "鼠标", "maxPrice", "300")),
                new RoutingCase("查询订单10001", ToolName.ORDER, Map.of("orderId", "10001")),
                new RoutingCase("订单10001支付了吗", ToolName.PAYMENT, Map.of("orderId", "10001")),
                new RoutingCase("优惠券为什么不能使用", ToolName.COUPON, Map.of("orderId", "")));
        int selected = 0, parameters = 0, parsed = 0;
        List<Map<String, Object>> routingRows = new ArrayList<>();
        for (var sample : routing) {
            var answer = customer.chat(null, sample.message(), "customer");
            boolean chosen = answer.tools().size() == 1 && answer.tools().get(0).tool() == sample.tool();
            if (chosen) selected++;
            var input = trace.replay(answer.aiTraceId()).stream().filter(e -> e.get("type").equals("TOOL_INPUT")).findFirst();
            Map<?, ?> args = input.map(e -> (Map<?, ?>) ((Map<?, ?>) e.get("data")).get("parameters")).orElse(Map.of());
            boolean correctArgs = chosen && sample.expectedArguments().entrySet().stream().allMatch(e -> e.getValue().equals(args.get(e.getKey())));
            if (correctArgs) parameters++;
            if (answer.tools().size() == 1 && answer.tools().get(0).success()) parsed++;
            routingRows.add(Map.of("message", sample.message(), "expectedTool", sample.tool(), "expectedParameters", sample.expectedArguments(), "actualParameters", args, "correctSelection", chosen, "correctParameters", correctArgs, "aiTraceId", answer.aiTraceId()));
        }
        report.put("routingCases", routingRows);
        report.put("routingTotal", routing.size());
        report.put("toolSelectionAccuracy", ratio(selected, routing.size()));
        report.put("toolParameterAccuracy", ratio(parameters, routing.size()));
        report.put("toolResultParseSuccessRate", ratio(parsed, routing.size()));
        report.put("parseMetricDefinition", "路由集所有案例预期工具成功；分子为成功解析且通过结构检查的逻辑工具结果，传输/解析/缺失工具均算失败。");
    }

    private double ratio(int a, int b) {
        return b == 0 ? 0 : (double) a / b;
    }

    private String resource(String path) {
        try (var in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String sha(String data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

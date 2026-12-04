package dev.evidence.ai;

import org.smartmall.common.Json;

import java.util.*;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Service;
import org.springframework.ai.support.ToolCallbacks;
import io.micrometer.core.instrument.MeterRegistry;

import static dev.evidence.ai.Domain.*;

@Service
public class DiagnosisAgent {
    private final TraceRecorder trace;
    private final ToolExecutor tools;
    private final RuleBook rules;
    private final EvidenceValidator validator;
    private final ModelGateway model;
    private final AppProperties cfg;
    private final DocumentStore store;
    private final RecoveryService recovery;
    private final Json json;
    private final MeterRegistry metrics;

    public DiagnosisAgent(TraceRecorder tr, ToolExecutor t, RuleBook r, EvidenceValidator v, ModelGateway m, AppProperties c, DocumentStore s, RecoveryService rec, Json j, MeterRegistry metrics) {
        trace = tr;
        tools = t;
        rules = r;
        validator = v;
        model = m;
        cfg = c;
        store = s;
        recovery = rec;
        json = j;
        this.metrics = metrics;
    }

    public DiagnosisResult diagnose(String businessTrace, String question, String actor) {
        if (businessTrace == null || !businessTrace.matches("[A-Za-z0-9_-]{3,128}"))
            throw new ApiException(400, "INVALID_TRACE", "TraceId 格式不正确");
        long start = System.nanoTime();
        CallContext c = trace.begin(businessTrace, actor, "SYSTEM_DIAGNOSIS");
        Set<ToolName> used = new LinkedHashSet<>();
        List<ToolResult> calls = new ArrayList<>();
        List<Evidence> trusted = List.of();
        Optional<RuleBook.Rule> match = Optional.empty();
        boolean modelUsed = false;
        while (used.size() < cfg.maxToolCalls() && TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 90) {
            List<ToolName> candidates = rules.candidates(trusted, used);
            if (candidates.isEmpty()) break;
            ToolName selected = candidates.get(0);
            String decision = "POLICY";
            if (candidates.size() > 1 && model.available()) {
                var callbacks = Arrays.stream(ToolCallbacks.from(new ScopedTools(tools, c))).filter(t -> candidates.stream().anyMatch(n -> t.getToolDefinition().name().equals("query_" + n.name().toLowerCase()))).toList();
                var choice = model.select(c, callbacks, json.write(Map.of("question", question, "observations", trusted.stream().map(e -> Map.of("metric", e.metric(), "actual", e.actualValue())).toList())));
                if (choice.isPresent() && candidates.contains(choice.get())) {
                    selected = choice.get();
                    decision = "LLM";
                    modelUsed = true;
                }
            }
            trace.event(c.aiTraceId(), "PLANNER", "next_tool", Map.of("candidates", candidates, "selected", selected, "decision", decision, "remainingCalls", cfg.maxToolCalls() - used.size()));
            used.add(selected);
            calls.add(tools.execute(selected, c, Map.of()));
            trusted = validator.trusted(businessTrace, calls);
            match = rules.match(trusted);
            if (match.isPresent()) break;
        }
        Status status = Status.INSUFFICIENT_EVIDENCE;
        Fault fault = null;
        String title = "证据不足或存在歧义，无法确定故障类型";
        Double confidence = null;
        List<String> references = List.of();
        List<String> advice = List.of("核查 TraceId、观测时效、工具错误与采集完整性。诊断不会把缺失数据推断为系统正常。");
        String planId = null;
        if (match.isPresent()) {
            var rule = match.get();
            var map = rules.index(trusted);
            references = rule.required().keySet().stream().map(k -> map.get(k).evidenceId()).toList();
            if (validator.supports(rule, trusted, references)) {
                status = Status.SUCCESS;
                fault = rule.fault();
                title = rule.title();
                confidence = 1.0;
                advice = rule.suggestions();
                if (fault == Fault.LUA_SUCCESS_MQ_FAILURE) {
                    boolean hasStock = trusted.stream().anyMatch(e -> e.metric().equals("redis.stock") && e.actualValue().matches("[0-9]{1,9}"));
                    if (hasStock) planId = recovery.propose(c, trusted).planId();
                    else advice = List.of("故障证据满足规则，但缺少有效库存快照，不能生成恢复计划。请补充采集。");
                }
            }
        }
        if (calls.stream().noneMatch(ToolResult::success)) status = Status.FAILED;
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        var result = new DiagnosisResult(c.aiTraceId(), businessTrace, status, fault, title, confidence, "规则必需证据覆盖率；不是根因概率或模型置信度", references, trusted,
                trusted.stream().map(Evidence::serviceName).filter(Objects::nonNull).distinct().toList(), advice, used.size(), elapsed, modelUsed ? "LLM_PLANNER+EVIDENCE_POLICY" : "EVIDENCE_POLICY", cfg.demo() ? "SIMULATED" : "LIVE", planId);
        store.create("diagnosis", c.aiTraceId(), actor, result);
        trace.event(c.aiTraceId(), "DIAGNOSIS", "final", result);
        metrics.counter("ai_request", "kind", "diagnosis", "status", status.name()).increment();
        metrics.timer("diagnosis_latency").record(elapsed, TimeUnit.MILLISECONDS);
        metrics.summary("diagnosis_tool_count").record(used.size());
        return result;
    }
}

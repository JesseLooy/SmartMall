package dev.evidence.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.security.Principal;
import java.util.*;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import static dev.evidence.ai.Domain.*;

@RestController
@RequestMapping("/evidence")
public class ApiController {
    private final CustomerAgent chat;
    private final DiagnosisAgent diagnosis;
    private final TraceRecorder trace;
    private final RecoveryService recovery;
    private final ConversationManager sessions;
    private final EvaluationService evaluation;
    private final ObjectProvider<DemoToolBackend> demo;
    private final AppProperties cfg;
    private final DocumentStore store;

    public ApiController(CustomerAgent c, DiagnosisAgent d, TraceRecorder t, RecoveryService r, ConversationManager s, EvaluationService e, ObjectProvider<DemoToolBackend> demo, AppProperties cfg, DocumentStore store) {
        chat = c;
        diagnosis = d;
        trace = t;
        recovery = r;
        sessions = s;
        evaluation = e;
        this.demo = demo;
        this.cfg = cfg;
        this.store = store;
    }

    public record ChatRequest(@Size(max = 160) String sessionId, @NotBlank @Size(max = 2000) String message) {
    }

    public record DiagnosisRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{3,128}") String traceId,
                                   @NotBlank @Size(max = 2000) String message) {
    }

    public record ApprovalRequest(@NotBlank String digest, @NotBlank @Size(max = 500) String reason) {
    }

    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/ai/config")
    public Map<String, Object> config(Authentication auth) {
        return Map.of("mode", cfg.mode(), "llmEnabled", cfg.llmEnabled(), "model", cfg.model(), "user", auth.getName(), "roles", auth.getAuthorities().stream().map(Object::toString).toList());
    }

    @PostMapping("/ai/chat")
    public ChatResult chat(@Valid @RequestBody ChatRequest r, Principal p) {
        return chat.chat(r.sessionId(), r.message(), p.getName());
    }

    @GetMapping("/ai/sessions")
    public List<Session> sessions(Principal p) {
        return sessions.list(p.getName());
    }

    @GetMapping("/ai/sessions/{id}")
    public Session session(@PathVariable String id, Principal p) {
        return sessions.load(id, p.getName()).value();
    }

    @PostMapping("/ai/diagnosis")
    public DiagnosisResult diagnose(@Valid @RequestBody DiagnosisRequest r, Principal p) {
        return diagnosis.diagnose(r.traceId(), r.message(), p.getName());
    }

    @GetMapping("/ai/trace/{id}")
    public Object replay(@PathVariable String id) {
        return trace.replay(id);
    }

    @GetMapping("/ai/diagnosis")
    public Object diagnoses() {
        return store.list("diagnosis", null, DiagnosisResult.class, 30);
    }

    @GetMapping("/ai/fault/cases")
    public Object cases() {
        return evaluation.cases();
    }

    @PostMapping("/ai/fault/inject/{caseId}")
    public Map<String, String> inject(@PathVariable String caseId) {
        checkDemo();
        return Map.of("traceId", demo.getObject().inject(caseId), "environment", "SIMULATED");
    }

    @PostMapping("/ai/fault/reset/{traceId}")
    public Map<String, String> reset(@PathVariable String traceId) {
        checkDemo();
        demo.getObject().reset(traceId);
        return Map.of("status", "RESET");
    }

    @PostMapping("/ai/evaluation/{kind}")
    public Object evaluate(@PathVariable String kind, Principal p) {
        return evaluation.run(kind, p.getName());
    }

    @GetMapping("/ai/evaluation")
    public Object evaluations() {
        return store.list("evaluation", null, Map.class, 20);
    }

    @GetMapping("/ai/recovery/{id}")
    public RecoveryPlan recovery(@PathVariable String id) {
        return recovery.get(id);
    }

    @PostMapping("/ai/recovery/{id}/approve")
    public RecoveryPlan approve(@PathVariable String id, @Valid @RequestBody ApprovalRequest r, Principal p) {
        return recovery.decide(id, r.digest(), p.getName(), true, r.reason());
    }

    @PostMapping("/ai/recovery/{id}/reject")
    public RecoveryPlan reject(@PathVariable String id, @Valid @RequestBody ApprovalRequest r, Principal p) {
        return recovery.decide(id, r.digest(), p.getName(), false, r.reason());
    }

    @PostMapping("/ai/recovery/{id}/execute")
    public RecoveryPlan execute(@PathVariable String id, Principal p) {
        return recovery.execute(id, p.getName());
    }

    @PostMapping("/ai/recovery/{id}/verify")
    public RecoveryPlan verify(@PathVariable String id, Principal p) {
        return recovery.verify(id, p.getName());
    }

    private void checkDemo() {
        if (!cfg.demo()) throw new ApiException(403, "FAULT_DISABLED", "live 模式禁用模拟故障注入");
    }
}

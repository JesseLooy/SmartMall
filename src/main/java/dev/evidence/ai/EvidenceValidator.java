package dev.evidence.ai;

import java.time.*;
import java.util.*;

import org.springframework.stereotype.Component;

import static dev.evidence.ai.Domain.*;

@Component
public class EvidenceValidator {
    private final AppProperties cfg;

    public EvidenceValidator(AppProperties cfg) {
        this.cfg = cfg;
    }

    public List<Evidence> trusted(String trace, List<ToolResult> calls) {
        Instant now = Instant.now();
        List<Evidence> valid = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (ToolResult call : calls)
            if (call.success()) for (Evidence e : call.evidences()) {
                if (e.evidenceId() != null && ids.add(e.evidenceId()) && Objects.equals(trace, e.traceId()) && Objects.equals(call.callId(), e.callId())
                        && call.tool() == e.toolName() && e.timestamp() != null && e.timestamp().isAfter(now.minusSeconds(cfg.evidenceMaxAgeSeconds()))
                        && !e.timestamp().isAfter(now.plusSeconds(5)) && e.source() != null && !e.source().isBlank())
                    valid.add(e);
            }
        // Contradictory facts in the same observation window cannot support a conclusive answer.
        Set<String> conflicts = new HashSet<>();
        Map<String, String> values = new HashMap<>();
        for (Evidence e : valid) {
            String previous = values.putIfAbsent(e.metric(), e.actualValue());
            if (previous != null && !previous.equals(e.actualValue())) conflicts.add(e.metric());
        }
        return valid.stream().filter(e -> !conflicts.contains(e.metric())).toList();
    }

    public boolean supports(RuleBook.Rule rule, List<Evidence> trusted, List<String> references) {
        if (references == null || new HashSet<>(references).size() < 2) return false;
        Map<String, Evidence> cited = new HashMap<>();
        for (Evidence e : trusted) if (references.contains(e.evidenceId())) cited.put(e.metric(), e);
        return cited.size() == references.size() && rule.required().entrySet().stream().allMatch(e -> cited.containsKey(e.getKey()) && e.getValue().equals(cited.get(e.getKey()).actualValue()));
    }
}

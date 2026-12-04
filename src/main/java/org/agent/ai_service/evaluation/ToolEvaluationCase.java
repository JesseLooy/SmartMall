package org.agent.ai_service.evaluation;

import java.util.List;

public record ToolEvaluationCase(String caseId, List<ExpectedToolCall> expected,
                                 List<ObservedToolCall> observed) {
    public ToolEvaluationCase {
        if (caseId == null || caseId.isBlank()) throw new IllegalArgumentException("caseId required");
        expected = List.copyOf(expected);
        observed = List.copyOf(observed);
    }
}

package org.agent.ai_service.evaluation;

import java.util.Map;

/** Only use allowlisted, non-sensitive parameter names and values in an evaluation set. */
public record ExpectedToolCall(String toolName, Map<String, String> parameters) {
    public ExpectedToolCall {
        if (toolName == null || toolName.isBlank()) throw new IllegalArgumentException("toolName required");
        parameters = Map.copyOf(parameters);
    }
}

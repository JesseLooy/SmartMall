package org.agent.ai_service.evaluation;

import java.util.Map;

public record ObservedToolCall(String toolName, Map<String, String> parameters,
                               boolean executed, boolean succeeded, boolean parsed,
                               long latencyMs, String errorType) {
    public ObservedToolCall {
        if (toolName == null || toolName.isBlank()) throw new IllegalArgumentException("toolName required");
        if (latencyMs < 0 || (succeeded && !executed) || (parsed && !succeeded)) {
            throw new IllegalArgumentException("Invalid tool call state");
        }
        parameters = Map.copyOf(parameters);
    }
}

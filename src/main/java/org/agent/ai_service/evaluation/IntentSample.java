package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;

public record IntentSample(String id, String input, IntentType expected) {
    public IntentSample {
        if (id == null || id.isBlank() || input == null || input.isBlank() || expected == null) {
            throw new IllegalArgumentException("Every sample needs an id, input and label");
        }
    }
}

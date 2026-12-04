package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;

public record IntentFailure(String id, String input, IntentType expected,
                            String predicted, String errorType) {
}

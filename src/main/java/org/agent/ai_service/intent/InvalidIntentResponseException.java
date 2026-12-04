package org.agent.ai_service.intent;

public class InvalidIntentResponseException extends RuntimeException {
    public InvalidIntentResponseException(String reason) {
        super(reason);
    }
}

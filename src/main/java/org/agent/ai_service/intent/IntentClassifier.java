package org.agent.ai_service.intent;

import org.agent.ai_service.entity.IntentType;

@FunctionalInterface
public interface IntentClassifier {
    IntentType classify(String userInput);
}

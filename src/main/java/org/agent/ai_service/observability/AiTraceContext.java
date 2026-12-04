package org.agent.ai_service.observability;

import org.slf4j.MDC;

public final class AiTraceContext {
    public static final String MDC_KEY = "aiTraceId";

    private AiTraceContext() {
    }

    public static String currentId() {
        return MDC.get(MDC_KEY);
    }
}

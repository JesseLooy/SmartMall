package org.agent.ai_service.diagnosis;

import java.time.Instant;

public record Evidence(String observationId, String source, String toolName,
                       String traceId, String correlationId, Instant timestamp,
                       ObservationKind kind, String value) {
    public Evidence {
        if (observationId == null || observationId.isBlank()
                || source == null || source.isBlank()
                || toolName == null || toolName.isBlank()
                || traceId == null || traceId.isBlank()
                || timestamp == null || kind == null || value == null || value.isBlank()) {
            throw new IllegalArgumentException("Evidence must reference a real, typed tool observation");
        }
        if (value.length() > 2048) {
            throw new IllegalArgumentException("Evidence values must be redacted and bounded");
        }
    }
}

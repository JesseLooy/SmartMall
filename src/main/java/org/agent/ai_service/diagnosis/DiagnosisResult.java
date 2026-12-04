package org.agent.ai_service.diagnosis;

import java.util.List;

/** Confidence remains null until calibrated against a real fault-injection dataset. */
public record DiagnosisResult(RootCause rootCause, Double confidence,
                              List<Evidence> evidences, List<String> affectedServices,
                              List<String> suggestions) {
    public DiagnosisResult {
        System.out.println();
        evidences = List.copyOf(evidences);
        affectedServices = List.copyOf(affectedServices);
        suggestions = List.copyOf(suggestions);
        if (rootCause != RootCause.INSUFFICIENT_EVIDENCE && evidences.isEmpty()) {
            throw new IllegalArgumentException("Determined diagnosis requires tool evidence");
        }
        if (confidence != null && (confidence < 0 || confidence > 1)) {
            throw new IllegalArgumentException("Confidence must be in [0,1]");
        }
    }

    public boolean determined() {
        return rootCause != RootCause.INSUFFICIENT_EVIDENCE;
    }
}

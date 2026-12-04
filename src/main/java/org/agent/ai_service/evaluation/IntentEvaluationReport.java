package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Rows are expected labels; columns are predicted labels, including PREDICTION_ERROR. */
public record IntentEvaluationReport(
        String datasetSha256, String model, String status,
        Instant startedAt, Instant finishedAt,
        int total, int correct, int predictionErrors,
        double accuracy, double macroF1, double averageLatencyMs,
        Map<IntentType, ClassMetrics> byClass,
        Map<IntentType, Map<String, Integer>> confusionMatrix,
        List<IntentFailure> failures) {
}

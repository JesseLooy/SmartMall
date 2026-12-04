package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;
import org.agent.ai_service.intent.IntentClassifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class IntentEvaluator {
    public static final String PREDICTION_ERROR = "PREDICTION_ERROR";

    private final IntentClassifier classifier;

    public IntentEvaluator(IntentClassifier classifier) {
        this.classifier = classifier;
    }

    public IntentEvaluationReport evaluate(List<IntentSample> samples, String datasetSha256, String model) {
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("Evaluation dataset must not be empty");
        }
        Instant startedAt = Instant.now();
        Map<IntentType, Map<String, Integer>> matrix = new EnumMap<>(IntentType.class);
        for (IntentType actual : IntentType.values()) {
            Map<String, Integer> row = new LinkedHashMap<>();
            for (IntentType predicted : IntentType.values()) {
                row.put(predicted.name(), 0);
            }
            row.put(PREDICTION_ERROR, 0);
            matrix.put(actual, row);
        }

        List<IntentFailure> failures = new ArrayList<>();
        int correct = 0;
        int errors = 0;
        long totalLatencyNs = 0;
        for (IntentSample sample : samples) {
            String prediction = PREDICTION_ERROR;
            String errorType = null;
            long startNs = System.nanoTime();
            try {
                IntentType output = classifier.classify(sample.input());
                if (output == null) {
                    errorType = "NULL_PREDICTION";
                } else {
                    prediction = output.name();
                }
            } catch (RuntimeException ex) {
                // Never put a remote exception message (possibly containing PII) in the report.
                errorType = ex.getClass().getSimpleName();
            } finally {
                totalLatencyNs += System.nanoTime() - startNs;
            }
            matrix.get(sample.expected()).merge(prediction, 1, Integer::sum);
            if (errorType != null) {
                errors++;
            }
            if (sample.expected().name().equals(prediction)) {
                correct++;
            } else {
                failures.add(new IntentFailure(sample.id(), sample.input(),
                        sample.expected(), prediction, errorType));
            }
        }

        Map<IntentType, ClassMetrics> byClass = new EnumMap<>(IntentType.class);
        double macroF1Sum = 0;
        int observedClasses = 0;
        for (IntentType label : IntentType.values()) {
            int support = matrix.get(label).values().stream().mapToInt(Integer::intValue).sum();
            int predictedCount = matrix.values().stream()
                    .mapToInt(row -> row.get(label.name())).sum();
            int truePositive = matrix.get(label).get(label.name());
            double precision = predictedCount == 0 ? 0 : (double) truePositive / predictedCount;
            double recall = support == 0 ? 0 : (double) truePositive / support;
            double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
            byClass.put(label, new ClassMetrics(support, predictedCount, precision, recall, f1));
            if (support > 0) {
                observedClasses++;
                macroF1Sum += f1;
            }
        }
        String status = errors == samples.size() ? "INVALID" : errors == 0 ? "COMPLETE" : "PARTIAL_FAILURE";
        return new IntentEvaluationReport(datasetSha256, model, status, startedAt, Instant.now(),
                samples.size(), correct, errors, (double) correct / samples.size(),
                macroF1Sum / observedClasses, totalLatencyNs / 1_000_000.0 / samples.size(),
                byClass, matrix, failures);
    }
}

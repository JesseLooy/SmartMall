package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;
import org.agent.ai_service.intent.InvalidIntentResponseException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class IntentEvaluatorTest {
    @Test
    void errorsAndWrongPredictionsAreCountedSeparately() {
        var samples = List.of(
                new IntentSample("P01", "product", IntentType.PRODUCT_RECOMMEND),
                new IntentSample("O01", "order", IntentType.ORDER_QUERY),
                new IntentSample("C01", "coupon", IntentType.COUPON_QUERY),
                new IntentSample("D01", "diagnosis", IntentType.SYSTEM_DIAGNOSIS));
        var evaluator = new IntentEvaluator(input -> switch (input) {
            case "product" -> IntentType.PRODUCT_RECOMMEND;
            case "order" -> IntentType.PAYMENT_QUERY;
            case "coupon" -> throw new InvalidIntentResponseException("MODEL_INVALID_LABEL");
            default -> IntentType.SYSTEM_DIAGNOSIS;
        });

        var report = evaluator.evaluate(samples, "fixture-hash", "fake-classifier");

        assertEquals(4, report.total());
        assertEquals(2, report.correct());
        assertEquals(1, report.predictionErrors());
        assertEquals(0.5, report.accuracy());
        assertEquals("PARTIAL_FAILURE", report.status());
        assertEquals(1, report.confusionMatrix().get(IntentType.ORDER_QUERY).get("PAYMENT_QUERY"));
        assertEquals(1, report.confusionMatrix().get(IntentType.COUPON_QUERY).get(IntentEvaluator.PREDICTION_ERROR));
        assertEquals(2, report.failures().size());
        assertEquals("O01", report.failures().get(0).id());
        assertEquals("InvalidIntentResponseException", report.failures().get(1).errorType());
        assertEquals(1, report.byClass().get(IntentType.PRODUCT_RECOMMEND).support());
    }

    @Test
    void allModelFailuresInvalidateRun() {
        var samples = List.of(new IntentSample("X", "input", IntentType.CHAT));
        var report = new IntentEvaluator(input -> {
            throw new IllegalStateException("model unavailable");
        }).evaluate(samples, "fixture", "fake-classifier");
        assertEquals("INVALID", report.status());
        assertEquals(1, report.predictionErrors());
    }

    @Test
    void datasetRejectsDuplicateIds() {
        var bytes = "id\tinput\texpected\nX\ta\tCHAT\nX\tb\tOTHER\n"
                .getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> IntentDatasetReader.read(bytes));
    }
}

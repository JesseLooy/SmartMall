package org.agent.ai_service.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ToolEvaluatorTest {
    @Test
    void reportsEachDenominatorSeparately() {
        var cases = List.of(
                new ToolEvaluationCase("A", List.of(new ExpectedToolCall("orderTool", Map.of("orderId", "1"))),
                        List.of(new ObservedToolCall("orderTool", Map.of("orderId", "1"),
                                true, true, false, 10, null))),
                new ToolEvaluationCase("B", List.of(new ExpectedToolCall("redisTool", Map.of("traceId", "T"))),
                        List.of(new ObservedToolCall("mqTool", Map.of(), true, false, false, 50, "TIMEOUT"))));
        var report = new ToolEvaluator().evaluate(cases);
        assertEquals(0.5, report.selectionAccuracy());
        assertEquals(1.0, report.parameterAccuracy());
        assertEquals(0.5, report.callSuccessRate());
        assertEquals(0.0, report.resultParseSuccessRate());
        assertEquals(List.of("B"), report.mismatchedCaseIds());
    }

    @Test
    void zeroDenominatorIsMissingDataNotSuccess() {
        var report = new ToolEvaluator().evaluate(List.of(new ToolEvaluationCase("A", List.of(), List.of())));
        assertNull(report.parameterAccuracy());
        assertNull(report.callSuccessRate());
        assertNull(report.resultParseSuccessRate());
    }
}

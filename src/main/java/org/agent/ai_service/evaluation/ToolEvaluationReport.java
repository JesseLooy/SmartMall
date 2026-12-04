package org.agent.ai_service.evaluation;

import java.util.List;

/** A null rate means that its denominator is zero; it must not be reported as 0% or 100%. */
public record ToolEvaluationReport(int cases, int correctSelections, double selectionAccuracy,
                                   int comparedParameters, int correctParameters, Double parameterAccuracy,
                                   int executedCalls, int successfulCalls, Double callSuccessRate,
                                   int parsableResults, int parsedResults, Double resultParseSuccessRate,
                                   List<String> mismatchedCaseIds) {
    public ToolEvaluationReport {
        mismatchedCaseIds = List.copyOf(mismatchedCaseIds);
    }
}

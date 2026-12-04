package org.agent.ai_service.evaluation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Evaluates actual invocation records; this class does not itself invoke or simulate a model. */
public final class ToolEvaluator {
    public ToolEvaluationReport evaluate(List<ToolEvaluationCase> cases) {
        if (cases == null || cases.isEmpty()) throw new IllegalArgumentException("No Tool cases");
        int selections = 0, comparedParams = 0, correctParams = 0;
        int executed = 0, succeeded = 0, parsed = 0;
        List<String> mismatches = new ArrayList<>();
        for (ToolEvaluationCase test : cases) {
            Map<String, Integer> expectedNames = counts(test.expected().stream().map(ExpectedToolCall::toolName).toList());
            Map<String, Integer> actualNames = counts(test.observed().stream().map(ObservedToolCall::toolName).toList());
            if (expectedNames.equals(actualNames)) selections++;
            else mismatches.add(test.caseId());

            // Compare the kth call of each tool to the kth expectation of the same tool.
            Map<String, List<ExpectedToolCall>> grouped = new HashMap<>();
            test.expected().forEach(call -> grouped.computeIfAbsent(call.toolName(), ignored -> new ArrayList<>()).add(call));
            Map<String, Integer> offsets = new HashMap<>();
            for (ObservedToolCall call : test.observed()) {
                var matches = grouped.getOrDefault(call.toolName(), List.of());
                int index = offsets.merge(call.toolName(), 1, Integer::sum) - 1;
                if (index < matches.size()) {
                    comparedParams++;
                    if (matches.get(index).parameters().equals(call.parameters())) correctParams++;
                }
                if (call.executed()) {
                    executed++;
                    if (call.succeeded()) {
                        succeeded++;
                        if (call.parsed()) parsed++;
                    }
                }
            }
        }
        return new ToolEvaluationReport(cases.size(), selections, (double) selections / cases.size(),
                comparedParams, correctParams, rate(correctParams, comparedParams),
                executed, succeeded, rate(succeeded, executed),
                succeeded, parsed, rate(parsed, succeeded), mismatches);
    }

    private static Map<String, Integer> counts(List<String> names) {
        Map<String, Integer> count = new HashMap<>();
        names.forEach(name -> count.merge(name, 1, Integer::sum));
        return count;
    }

    private static Double rate(int numerator, int denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }
}

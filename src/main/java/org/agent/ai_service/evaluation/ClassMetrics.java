package org.agent.ai_service.evaluation;

public record ClassMetrics(int support, int predictedCount, double precision,
                           double recall, double f1) {
}

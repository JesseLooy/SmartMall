package dev.evidence.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(String mode, boolean llmEnabled, String model,
                            String probeToken, String adminPassword, String userPassword,
                            String operatorPassword, long toolTimeoutMs, long llmTimeoutMs,
                            int maxToolCalls, int maxContextTokens, int maxOutputTokens,
                            int evidenceMaxAgeSeconds, int approvalTtlSeconds) {
    public boolean demo() {
        return "demo".equals(mode);
    }

    public long timeoutFor(Domain.ToolName tool) {
        return tool == Domain.ToolName.PRODUCT ? Math.max(12000, toolTimeoutMs) : toolTimeoutMs;
    }
}

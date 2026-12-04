package dev.evidence.contract;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Only facts cross the probe boundary; expected fault labels never do. */
public final class ProbeContract {
    private ProbeContract() {}
    public record Query(String traceId, String actor, Map<String, String> parameters) {}
    public record Fact(String metric, String actual, String expected, String service, Instant observedAt) {}
    public record Snapshot(String source, String traceId, List<Fact> facts, Map<String, Object> data) {}
    public record RecoveryCommand(String planId, String traceId, String action, String actor, String digest) {}
    public record RecoveryReceipt(String operationId, String status, String message) {}
}

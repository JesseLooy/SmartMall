package dev.evidence.ai;

/**
 * Per-tool circuit with one half-open probe. Failed logical requests, not retry attempts, count.
 */
public final class CircuitGate {
    private int failures;
    private long openUntil;
    private boolean probing;
    private final int threshold;
    private final long cooldownMs;

    public CircuitGate(int threshold, long cooldownMs) {
        this.threshold = threshold;
        this.cooldownMs = cooldownMs;
    }

    public synchronized boolean acquire(long now) {
        if (openUntil == 0) return true;
        if (now < openUntil || probing) return false;
        probing = true;
        return true;
    }

    public synchronized void complete(boolean success, long now) {
        if (success) {
            failures = 0;
            openUntil = 0;
            probing = false;
        } else if (++failures >= threshold || probing) {
            openUntil = now + cooldownMs;
            probing = false;
        }
    }
}

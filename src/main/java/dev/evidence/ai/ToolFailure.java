package dev.evidence.ai;
public class ToolFailure extends RuntimeException {
    public final String code; public final boolean retryable;
    public ToolFailure(String code,boolean retryable) { super(code);this.code=code;this.retryable=retryable; }
}

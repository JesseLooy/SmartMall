package org.agent.ai_service.diagnosis;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosisEngineTest {
    private static final Instant START = Instant.parse("2026-09-23T10:00:00Z");

    @Test
    void luaThenMqFailureNeedsOrderEvidenceForSpecificConclusion() {
        Evidence lua = evidence("1", "seckill-service", ObservationKind.REDIS_LUA_STOCK_DECREMENTED, 0);
        Evidence mq = evidence("2", "seckill-service", ObservationKind.MQ_SEND_FAILED, 1);
        Evidence order = evidence("3", "order-service", ObservationKind.ORDER_NOT_FOUND, 2);
        var engine = new DiagnosisEngine();

        var broad = engine.diagnose("trace-1", List.of(lua, mq));
        assertEquals(RootCause.MQ_SEND_FAILED, broad.rootCause());
        assertEquals(List.of(mq), broad.evidences());

        var specific = engine.diagnose("trace-1", List.of(lua, mq, order));
        assertEquals(RootCause.MQ_SEND_FAILED_AFTER_LUA, specific.rootCause());
        assertEquals(List.of(lua, mq, order), specific.evidences());
        assertNull(specific.confidence()); // No calibrated confidence from synthetic fixtures.
    }

    @Test
    void foreignTraceAndUncorroboratedPaymentCannotSupportConclusion() {
        var engine = new DiagnosisEngine();
        var result = engine.diagnose("trace-1", List.of(
                evidence("1", "payment-service", ObservationKind.PAYMENT_CONFIRMED, 0),
                new Evidence("2", "order-service", "orderStatusTool", "another-trace", "order-1",
                        START.plusSeconds(1), ObservationKind.ORDER_STATUS_UNPAID_AFTER_SLA, "PENDING")));
        assertEquals(RootCause.INSUFFICIENT_EVIDENCE, result.rootCause());
        assertTrue(result.evidences().isEmpty());
    }

    @Test
    void paymentNeedsConfirmedSuccessAndOrderStillUnpaidAfterDeadline() {
        var confirmed = evidence("1", "payment-service", ObservationKind.PAYMENT_CONFIRMED, 0);
        var unpaid = evidence("2", "order-service", ObservationKind.ORDER_STATUS_UNPAID_AFTER_SLA, 10);
        var result = new DiagnosisEngine().diagnose("trace-1", List.of(confirmed, unpaid));
        assertEquals(RootCause.PAYMENT_STATE_NOT_UPDATED, result.rootCause());
        assertEquals(List.of(confirmed, unpaid), result.evidences());
    }

    @Test
    void twoIndependentFaultSignalsMustNotBecomeOneCertainRootCause() {
        var result = new DiagnosisEngine().diagnose("trace-1", List.of(
                evidence("1", "gateway", ObservationKind.GATEWAY_TIMEOUT, 0),
                evidence("2", "redis", ObservationKind.REDIS_CONNECTION_FAILED, 1)));
        assertEquals(RootCause.INSUFFICIENT_EVIDENCE, result.rootCause());
    }

    @Test
    void sameTraceButDifferentBusinessOperationDoesNotJoinEvidence() {
        var lua = evidence("1", "seckill", ObservationKind.REDIS_LUA_STOCK_DECREMENTED, 0);
        var mq = new Evidence("2", "seckill", "mqTool", "trace-1", "order-2",
                START.plusSeconds(1), ObservationKind.MQ_SEND_FAILED, "SEND_FAILED");
        var missing = evidence("3", "order", ObservationKind.ORDER_NOT_FOUND, 2);
        var result = new DiagnosisEngine().diagnose("trace-1", List.of(lua, mq, missing));
        assertEquals(RootCause.MQ_SEND_FAILED, result.rootCause());
        assertEquals(List.of(mq), result.evidences());
    }

    private Evidence evidence(String id, String source, ObservationKind kind, int offset) {
        return new Evidence(id, source, "diagnosticTool", "trace-1", "order-1",
                START.plusSeconds(offset), kind, kind.name());
    }
}

package dev.evidence.ai;

import dev.evidence.contract.ProbeContract.Query;
import dev.evidence.contract.ProbeContract.RecoveryCommand;
import dev.evidence.contract.ProbeContract.RecoveryReceipt;
import dev.evidence.contract.ProbeContract.Snapshot;
import dev.evidence.probe.ProbeService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.function.Supplier;

import static dev.evidence.ai.Domain.*;

@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "live")
public class LiveToolBackend implements ToolBackend {
    private final ProbeService probe;

    public LiveToolBackend(ProbeService probe) {
        this.probe = probe;
    }

    @Override
    public Snapshot query(ToolName tool, CallContext context, Map<String, String> parameters) {
        Query query = new Query(context.businessTraceId(), context.actor(), parameters);
        return call(() -> probe.query(tool.name(), query));
    }

    @Override
    public RecoveryReceipt recover(RecoveryCommand command) {
        return call(() -> probe.recover(command));
    }

    private static <T> T call(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ResponseStatusException ex) {
            int status = ex.getStatusCode().value();
            throw new ToolFailure("HTTP_" + status, status == 429 || status == 502 || status == 503 || status == 504);
        } catch (org.springframework.dao.TransientDataAccessException ex) {
            throw new ToolFailure("STORAGE_UNAVAILABLE", true);
        }
    }
}

package dev.evidence.ai;
import java.util.Map;
import dev.evidence.contract.ProbeContract.*;
import static dev.evidence.ai.Domain.*;
public interface ToolBackend {
    Snapshot query(ToolName tool, CallContext context, Map<String,String> parameters);
    RecoveryReceipt recover(RecoveryCommand command);
}

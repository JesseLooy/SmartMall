package dev.evidence.ai;
import java.util.List;
import org.springframework.ai.tool.ToolCallback;
public interface ModelProvider {
    record ModelReply(String text,List<String> toolNames,List<String> toolArguments,Integer promptTokens,Integer outputTokens) {}
    boolean available();
    ModelReply call(String system,String user,List<ToolCallback> tools);
}

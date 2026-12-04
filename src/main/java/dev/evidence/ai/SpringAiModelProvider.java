package dev.evidence.ai;

import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.tool.ToolCallback;

@Component
public class SpringAiModelProvider implements ModelProvider {
    private final ChatModel model;private final AppProperties cfg;
    public SpringAiModelProvider(ObjectProvider<ChatModel> model,AppProperties cfg){this.model=model.getIfAvailable();this.cfg=cfg;}
    public boolean available(){return cfg.llmEnabled()&&model!=null;}
    public ModelReply call(String system,String user,List<ToolCallback> tools) {
        if(!available())throw new IllegalStateException("MODEL_DISABLED");
        var options=OllamaChatOptions.builder().model(cfg.model()).temperature(0.1)
            .numCtx(cfg.maxContextTokens()).numPredict(cfg.maxOutputTokens())
            .internalToolExecutionEnabled(false).toolCallbacks(tools).build();
        var response=ChatClient.create(model).prompt().system(system).user(user).options(options).call().chatResponse();
        if(response==null||response.getResult()==null)throw new IllegalStateException("EMPTY_MODEL_RESPONSE");
        var output=response.getResult().getOutput();var usage=response.getMetadata().getUsage();
        return new ModelReply(output.getText(),output.getToolCalls().stream().map(x->x.name()).toList(),
            output.getToolCalls().stream().map(x->x.arguments()).toList(),usage==null?null:usage.getPromptTokens(),usage==null?null:usage.getCompletionTokens());
    }
}

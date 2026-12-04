package org.agent.ai_service.service;

import lombok.RequiredArgsConstructor;
import org.smartmall.common.ResponseResult;
import org.agent.ai_service.entity.AiChatResponse;
import org.agent.ai_service.entity.IntentType;
import org.agent.ai_service.intent.IntentClassifier;
import org.agent.ai_service.observability.AiTraceContext;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AiChatService {
    private static final Logger LOG = LoggerFactory.getLogger(AiChatService.class);
    private final ChatClient chatClient;
    private final UserInputService userInputService;
    private final IntentClassifier intentClassifier;

    public ResponseResult<AiChatResponse> distributeWork(String msg) {
        if (msg == null || msg.isBlank()) {
            return ResponseResult.fail("消息不能为空");
        }

        IntentType intent = intentClassifier.classify(msg);
        LOG.info("aiTraceId={} intent={}", AiTraceContext.currentId(), intent);
        return switch (intent) {
            case CHAT -> ResponseResult.success(new AiChatResponse(
                    chatClient.prompt().user(msg).call().content(), List.of()));
            case PRODUCT_RECOMMEND -> ResponseResult.success(new AiChatResponse(
                    "", userInputService.selectProductByUserId(msg)));
            // Do not invent order, payment, after-sales or diagnosis data before their tools exist.
            default -> ResponseResult.fail("当前意图尚未接入真实业务查询，请稍后再试");
        };
    }
}

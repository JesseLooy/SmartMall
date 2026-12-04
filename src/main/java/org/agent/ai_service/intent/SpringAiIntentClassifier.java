package org.agent.ai_service.intent;

import org.agent.ai_service.entity.IntentType;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class SpringAiIntentClassifier implements IntentClassifier {
    private static final String PROMPT = """
            你是电商平台的意图分类器。只输出下面的一个枚举值，不输出 JSON、标点或解释：
            PRODUCT_RECOMMEND：用户想找、比较、购买或推荐商品。
            ORDER_QUERY：用户询问订单、发货、物流，但不以支付状态为主。
            COUPON_QUERY：用户询问优惠券领取、使用条件、失效等。
            PAYMENT_QUERY：用户询问支付结果、支付失败、扣款和订单支付状态。
            SYSTEM_DIAGNOSIS：用户要求根据 TraceId、服务日志或系统状态定位技术故障。
            CHAT：问候、闲聊、一般知识对话。
            OTHER：不能判定意图，或要求办理与本商城无关的外部服务事项。
            规则：提到订单但主要问支付状态时选 PAYMENT_QUERY；退款处理选 AFTER_SALES；
            用户讲述下单失败不等于要求技术故障诊断，只有明确询问链路、TraceId 或服务状态才选 SYSTEM_DIAGNOSIS。
            """;

    private final ChatClient chatClient;

    public SpringAiIntentClassifier(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Override
    public IntentType classify(String userInput) {
        if (userInput == null || userInput.isBlank()) {
            throw new IllegalArgumentException("userInput must not be blank");
        }
        String output = chatClient.prompt().system(PROMPT).user(userInput).call().content();
        if (output == null || output.isBlank()) {
            throw new InvalidIntentResponseException("MODEL_EMPTY_RESPONSE");
        }
        try {
            return IntentType.valueOf(output.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidIntentResponseException("MODEL_INVALID_LABEL");
        }
    }
}

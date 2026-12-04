package org.agent.ai_service.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class AiChatResponse {
    String content;
    List<RecommendProductVO> products;

}

package org.agent.ai_service.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class RecommendProductVO {

    private Product product;

    private String reason;
}
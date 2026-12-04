package org.agent.ai_service.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class RecommendProduct {

    private Long productId;

    private String reason;
}
package org.agent.ai_service.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class VectorSearchResult {

    private Long productId;

    private Double distance;
}
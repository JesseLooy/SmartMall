package org.agent.ai_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class SearchIntent {

    private String semanticQuery;

    private String category;

    private BigDecimal minPrice;

    private BigDecimal maxPrice;

    private String brand;

    private List<String> requiredFeatures;

    private List<String> preferredFeatures;

    private List<String> excludedFeatures;
}
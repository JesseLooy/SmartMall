package org.agent.ai_service.service;

import org.agent.ai_service.entity.Product;
import org.agent.ai_service.entity.SearchIntent;

public final class ProductCandidatePolicy {
    private ProductCandidatePolicy() {
    }

    public static boolean accept(Product product, SearchIntent intent) {
        if (product.getProductId() == null || product.getPrice() == null) return false;
        if (intent.getMinPrice() != null && product.getPrice().compareTo(intent.getMinPrice()) < 0) return false;
        if (intent.getMaxPrice() != null && product.getPrice().compareTo(intent.getMaxPrice()) > 0) return false;
        return intent.getBrand() == null || intent.getBrand().isBlank()
                || (product.getBrand() != null && product.getBrand().equalsIgnoreCase(intent.getBrand().trim()));
    }
}

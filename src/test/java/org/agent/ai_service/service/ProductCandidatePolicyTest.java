package org.agent.ai_service.service;

import org.agent.ai_service.entity.Product;
import org.agent.ai_service.entity.SearchIntent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ProductCandidatePolicyTest {
    @Test
    void priceAndBrandConstraintsAreCheckedAfterVectorRetrieval() {
        var intent = new SearchIntent();
        intent.setMaxPrice(new BigDecimal("5000"));
        intent.setBrand("Apple");
        var product = new Product();
        product.setProductId(100L);
        product.setBrand("APPLE");
        product.setPrice(new BigDecimal("5000.00"));
        assertTrue(ProductCandidatePolicy.accept(product, intent));
        product.setPrice(new BigDecimal("5000.01"));
        assertFalse(ProductCandidatePolicy.accept(product, intent));
        product.setPrice(new BigDecimal("4999"));
        product.setBrand("Other");
        assertFalse(ProductCandidatePolicy.accept(product, intent));
    }
}

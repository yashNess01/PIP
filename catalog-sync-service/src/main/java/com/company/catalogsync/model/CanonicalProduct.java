package com.company.catalogsync.model;

import com.company.catalogsync.enums.ProductStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A validated, normalised product. GTIN is always 14 digits; prices have scale 2.
 */
public record CanonicalProduct(
        String gtin,
        String partnerSku,
        String name,
        String brand,
        String category,
        String description,
        BigDecimal mrp,
        BigDecimal price,
        String currency,
        BigDecimal gstRate,
        String hsnCode,
        String unitOfMeasure,
        BigDecimal netQuantity,
        String imageUrl,
        ProductStatus status,
        LocalDate launchDate,
        LocalDate discontinueDate,
        String rejectRef) {
}

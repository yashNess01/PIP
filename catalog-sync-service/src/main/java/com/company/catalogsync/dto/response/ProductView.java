package com.company.catalogsync.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ProductView(String id, String partnerCode, String gtin, String partnerSku, String name, String brand,
                          String category, String description, BigDecimal mrp, BigDecimal price, String currency,
                          BigDecimal gstRate, String hsnCode, String unitOfMeasure, BigDecimal netQuantity, String imageUrl,
                          LocalDate launchDate, LocalDate discontinueDate,
                          String status, String inactiveReason, Instant deactivatedAt, Instant createdAt,
                          Instant updatedAt) {
}

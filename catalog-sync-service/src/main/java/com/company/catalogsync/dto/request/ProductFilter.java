package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.ProductStatus;

public record ProductFilter(String gtin, String sku, String partnerCode, String brand, String category,
                            ProductStatus status, String q) {
}

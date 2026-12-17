package com.company.catalogsync.enums;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Columns of the canonical catalog file, in header order.
 * {@link #header()} is the name partners use; rename it here to change the published template.
 */
public enum CanonicalField {
    GTIN("gtin", true, "Exactly 12 digits (0-9) with a valid GS1 check digit; unique per partner", "901234567898"),
    PARTNER_SKU("partner_sku", true, "Up to 64 characters: letters, digits, - _ .", "AMB-TV-55-X1"),
    PRODUCT_NAME("product_name", true, "3 to 255 characters", "Ambient 55\" 4K Smart TV"),
    BRAND("brand", true, "Up to 100 characters", "Ambient"),
    CATEGORY("category", true, "Category code from the configured list", "ELEC-TV"),
    DESCRIPTION("description", false, "Up to 4,000 characters", "55 inch 4K UHD smart TV"),
    MRP("mrp", true, "Decimal, at most 2 places, > 0, <= the price ceiling", "54999.00"),
    PRICE("price", true, "Decimal, at most 2 places, > 0 and <= mrp", "48999.00"),
    CURRENCY("currency", false, "INR only (default INR)", "INR"),
    GST_RATE("gst_rate", false, "Percentage from the configured list of GST rates", "18"),
    HSN_CODE("hsn_code", false, "4, 6 or 8 digits", "852872"),
    UNIT_OF_MEASURE("unit_of_measure", false, "EA, KG, G, L, ML or PACK", "EA"),
    NET_QUANTITY("net_quantity", false, "Positive number", "1"),
    IMAGE_URL("image_url", false, "Absolute https URL, up to 1,000 characters", "https://cdn.ambient.example/tv55.jpg"),
    STATUS("status", false, "ACTIVE or DISCONTINUED (default ACTIVE)", "ACTIVE"),
    LAUNCH_DATE("launch_date", false, "Date yyyy-MM-dd, from 2000-01-01 up to one year ahead", "2026-04-01"),
    DISCONTINUE_DATE("discontinue_date", false, "Date yyyy-MM-dd, on or after launch_date", ""),
    /** Only in resubmitted files: the reference from the rejects export. */
    REJECT_REF("reject_ref", false, "Copied from the rejects export when resubmitting fixed rows", "");

    private final String header;
    private final boolean required;
    private final String format;
    private final String example;

    CanonicalField(String header, boolean required, String format, String example) {
        this.header = header;
        this.required = required;
        this.format = format;
        this.example = example;
    }

    public String header() {
        return header;
    }

    public boolean required() {
        return required;
    }

    public String format() {
        return format;
    }

    public String example() {
        return example;
    }

    public static List<CanonicalField> templateColumns() {
        return Arrays.stream(values()).filter(f -> f != REJECT_REF).toList();
    }

    public static List<CanonicalField> requiredFields() {
        return Arrays.stream(values()).filter(CanonicalField::required).toList();
    }

    /** Field for a column name spelled exactly as in the template (surrounding spaces ignored). */
    public static Optional<CanonicalField> byHeader(String header) {
        if (header == null) {
            return Optional.empty();
        }
        String h = header.trim();
        return Arrays.stream(values()).filter(f -> f.header.equals(h)).findFirst();
    }
}

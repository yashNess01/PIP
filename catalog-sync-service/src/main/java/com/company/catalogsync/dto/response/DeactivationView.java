package com.company.catalogsync.dto.response;

/** One live product that a FULL file would switch off. reason: NOT_IN_FILE, or ROW_REJECTED (it is in the file, but its row has an error). */
public record DeactivationView(String gtin, String partnerSku, String name, String reason) {

    public static final String NOT_IN_FILE = "NOT_IN_FILE";
    public static final String ROW_REJECTED = "ROW_REJECTED";
}

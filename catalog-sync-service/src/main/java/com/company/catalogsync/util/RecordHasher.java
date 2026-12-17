package com.company.catalogsync.util;

import com.company.catalogsync.model.CanonicalProduct;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 over the canonical fields in a fixed order, after normalisation, so "48999" and
 * "48999.00" or trailing spaces never count as a change.
 */
public final class RecordHasher {

    private static final char SEP = '\u001F';

    private RecordHasher() {
    }

    public static String hash(CanonicalProduct p) {
        StringBuilder sb = new StringBuilder(256);
        append(sb, p.gtin());
        append(sb, p.partnerSku());
        append(sb, p.name());
        append(sb, p.brand());
        append(sb, p.category());
        append(sb, p.description());
        append(sb, scale(p.mrp(), 2));
        append(sb, scale(p.price(), 2));
        append(sb, p.currency());
        append(sb, scale(p.gstRate(), 2));
        append(sb, p.hsnCode());
        append(sb, p.unitOfMeasure());
        append(sb, scale(p.netQuantity(), 3));
        append(sb, p.imageUrl());
        append(sb, p.status() == null ? null : p.status().name());
        append(sb, p.launchDate() == null ? null : p.launchDate().toString());
        append(sb, p.discontinueDate() == null ? null : p.discontinueDate().toString());
        return sha256Hex(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        return HexFormat.of().formatHex(digest().digest(bytes));
    }

    public static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void append(StringBuilder sb, String v) {
        sb.append(v == null ? "" : v.trim()).append(SEP);
    }

    private static String scale(BigDecimal v, int scale) {
        return v == null ? null : v.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }
}

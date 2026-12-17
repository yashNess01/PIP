package com.company.catalogsync.validation;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.model.CanonicalProduct;
import com.company.catalogsync.model.CanonicalRecord;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Locale;

/** Builds a {@link CanonicalProduct} from a record that passed every rule. */
public final class ProductNormalizer {

    private ProductNormalizer() {
    }

    public static CanonicalProduct toProduct(CanonicalRecord r, String defaultCurrency) {
        String status = r.get(CanonicalField.STATUS);
        return new CanonicalProduct(
                r.get(CanonicalField.GTIN),
                r.get(CanonicalField.PARTNER_SKU),
                r.get(CanonicalField.PRODUCT_NAME),
                r.get(CanonicalField.BRAND),
                r.get(CanonicalField.CATEGORY).toUpperCase(Locale.ROOT),
                r.get(CanonicalField.DESCRIPTION),
                money(r.get(CanonicalField.MRP)),
                money(r.get(CanonicalField.PRICE)),
                r.has(CanonicalField.CURRENCY) ? r.get(CanonicalField.CURRENCY).toUpperCase(Locale.ROOT) : defaultCurrency,
                r.has(CanonicalField.GST_RATE) ? money(r.get(CanonicalField.GST_RATE)) : null,
                r.get(CanonicalField.HSN_CODE),
                r.has(CanonicalField.UNIT_OF_MEASURE) ? r.get(CanonicalField.UNIT_OF_MEASURE).toUpperCase(Locale.ROOT) : null,
                r.has(CanonicalField.NET_QUANTITY)
                        ? new BigDecimal(r.get(CanonicalField.NET_QUANTITY)).setScale(3, RoundingMode.HALF_UP) : null,
                r.get(CanonicalField.IMAGE_URL),
                status == null ? ProductStatus.ACTIVE : ProductStatus.valueOf(status.toUpperCase(Locale.ROOT)),
                date(r.get(CanonicalField.LAUNCH_DATE)),
                date(r.get(CanonicalField.DISCONTINUE_DATE)),
                r.get(CanonicalField.REJECT_REF));
    }

    private static LocalDate date(String v) {
        return v == null ? null : LocalDate.parse(v);
    }

    private static BigDecimal money(String v) {
        return new BigDecimal(v).setScale(2, RoundingMode.HALF_UP);
    }
}

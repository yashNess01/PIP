package com.company.catalogsync.config;

import com.company.catalogsync.validation.RuleEngine;
import com.company.catalogsync.validation.ValidationRule;
import com.company.catalogsync.validation.ValidationSettings;
import com.company.catalogsync.validation.rules.CurrencyRule;
import com.company.catalogsync.validation.rules.DateRules;
import com.company.catalogsync.validation.rules.GtinRule;
import com.company.catalogsync.validation.rules.ImageUrlRule;
import com.company.catalogsync.validation.rules.PriceRule;
import com.company.catalogsync.validation.rules.ReferenceDataRules;
import com.company.catalogsync.validation.rules.RequiredFieldsRule;
import com.company.catalogsync.validation.rules.TextRules;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Registers the record rules as beans. A new rule = one class + one bean here + one reason_code row. */
@Configuration
public class ValidationConfig {

    @Bean
    public ValidationSettings validationSettings(CatalogSyncProperties props) {
        var v = props.validation();
        return new ValidationSettings(
                v.categories().stream().map(c -> c.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet()),
                new HashSet<>(v.gstRates()), v.maxPrice(),
                v.units().stream().map(u -> u.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet()),
                props.market().currency(), v.earliestDate(), v.maxDaysAhead(), ZoneId.of(props.market().timezone()));
    }

    /** System clock; tests pass a fixed clock to the rules instead. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean RequiredFieldsRule requiredFieldsRule() { return new RequiredFieldsRule(); }
    @Bean GtinRule gtinRule() { return new GtinRule(); }
    @Bean TextRules textRules() { return new TextRules(); }
    @Bean ImageUrlRule imageUrlRule() { return new ImageUrlRule(); }
    @Bean PriceRule priceRule(ValidationSettings s) { return new PriceRule(s); }
    @Bean ReferenceDataRules referenceDataRules(ValidationSettings s) { return new ReferenceDataRules(s); }
    @Bean CurrencyRule currencyRule(ValidationSettings s) { return new CurrencyRule(s); }
    @Bean DateRules dateRules(ValidationSettings s, Clock clock) { return new DateRules(s, clock); }

    @Bean
    public RuleEngine ruleEngine(List<ValidationRule> rules, ValidationSettings settings) {
        return new RuleEngine(rules, settings);
    }
}

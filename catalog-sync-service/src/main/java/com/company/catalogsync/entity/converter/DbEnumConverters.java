package com.company.catalogsync.entity.converter;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.DbEnum;
import com.company.catalogsync.enums.EventType;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.OutboxStatus;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.enums.RuleLevel;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.StagingState;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;
import com.company.catalogsync.enums.TriggerType;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA converters that store {@link DbEnum#dbValue()} instead of the Java constant name.
 * They are applied automatically to every entity attribute of these types.
 */
public final class DbEnumConverters {

    private DbEnumConverters() {
    }

    abstract static class Base<E extends Enum<E> & DbEnum> implements AttributeConverter<E, String> {
        private final Class<E> type;

        Base(Class<E> type) {
            this.type = type;
        }

        @Override
        public String convertToDatabaseColumn(E attribute) {
            return attribute == null ? null : attribute.dbValue();
        }

        @Override
        public E convertToEntityAttribute(String dbData) {
            return DbEnum.fromDb(type, dbData);
        }
    }

    @Converter(autoApply = true) public static class FeedTypeConverter extends Base<FeedType> { public FeedTypeConverter() { super(FeedType.class); } }
    @Converter(autoApply = true) public static class SourceTypeConverter extends Base<SourceType> { public SourceTypeConverter() { super(SourceType.class); } }
    @Converter(autoApply = true) public static class RunModeConverter extends Base<RunMode> { public RunModeConverter() { super(RunMode.class); } }
    @Converter(autoApply = true) public static class TriggerTypeConverter extends Base<TriggerType> { public TriggerTypeConverter() { super(TriggerType.class); } }
    @Converter(autoApply = true) public static class RunStatusConverter extends Base<RunStatus> { public RunStatusConverter() { super(RunStatus.class); } }
    @Converter(autoApply = true) public static class ProductStatusConverter extends Base<ProductStatus> { public ProductStatusConverter() { super(ProductStatus.class); } }
    @Converter(autoApply = true) public static class ResolutionConverter extends Base<Resolution> { public ResolutionConverter() { super(Resolution.class); } }
    @Converter(autoApply = true) public static class OutboxStatusConverter extends Base<OutboxStatus> { public OutboxStatusConverter() { super(OutboxStatus.class); } }
    @Converter(autoApply = true) public static class EventTypeConverter extends Base<EventType> { public EventTypeConverter() { super(EventType.class); } }
    @Converter(autoApply = true) public static class SummaryModeConverter extends Base<SummaryMode> { public SummaryModeConverter() { super(SummaryMode.class); } }
    @Converter(autoApply = true) public static class RoleConverter extends Base<Role> { public RoleConverter() { super(Role.class); } }
    @Converter(autoApply = true) public static class ApiPaginationConverter extends Base<ApiPagination> { public ApiPaginationConverter() { super(ApiPagination.class); } }
    @Converter(autoApply = true) public static class ApiAuthTypeConverter extends Base<ApiAuthType> { public ApiAuthTypeConverter() { super(ApiAuthType.class); } }
    @Converter(autoApply = true) public static class RuleLevelConverter extends Base<RuleLevel> { public RuleLevelConverter() { super(RuleLevel.class); } }
    @Converter(autoApply = true) public static class StagingStateConverter extends Base<StagingState> { public StagingStateConverter() { super(StagingState.class); } }
}

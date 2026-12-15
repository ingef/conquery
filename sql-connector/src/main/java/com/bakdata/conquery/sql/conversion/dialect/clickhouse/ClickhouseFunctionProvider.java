package com.bakdata.conquery.sql.conversion.dialect.clickhouse;

import static org.jooq.impl.DSL.*;

import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingTable;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.schema.ResolvedValidityDate;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.RowN;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

public class ClickhouseFunctionProvider implements SqlFunctionProvider {

    public static final Integer MIN_DATE_VALUE = -25567;
    public static final Integer MAX_DATE_VALUE = 24855;
    private static final String ANY_CHAR_REGEX = ".*";

    private static final int MAPPING_ROWS_PER_INSERT = 1_000;

    @Override
    public void insertMappings(DSLContext dslContext, Table<Record> table, List<Field<?>> fields, List<RowN> rows) {
        for (int start = 0; start < rows.size(); start += MAPPING_ROWS_PER_INSERT) {
            final int end = Math.min(start + MAPPING_ROWS_PER_INSERT, rows.size());
            dslContext.insertInto(table, fields).valuesOfRows(rows.subList(start, end)).execute();
        }
    }

    @Override
    public void createIndexes(DSLContext dslContext, ConceptIdMappingTable mapping) {
        // ClickHouse mapping tables do not use secondary indexes.
    }

    @Override
    public String getAnyCharRegex() {
        return ANY_CHAR_REGEX;
    }

    @Override
    public Field<?> asArrayRepr(List<String> value) {
        return array(value.toArray());
    }


    @Override
    public Field<String> externalId(String id) {
        // This is only used in CQExternal to define external Ids.
        // Without explicitly tagging this value as Nullable, the Clickhouse QueryPlanner assumes that this it can never be null.
        // But in the case of an anti-join (our Negation), this field will be sometimes null, while not testing as `is null` = true
        return field("{0}::Nullable(String)", String.class, inline(id, String.class));
    }

    @Override
    public ColumnDateRange forCDateRange(DateRange daterange) {

        final Field<Date> start = daterange.minimum()
                .<Field<Date>>map(date -> inline(Date.valueOf(date))).orElseGet(this::getMinDateExpression);
        final Field<Date> end = daterange.maximum()
                .<Field<Date>>map(date -> inline(Date.valueOf(date.plusDays(1)))).orElseGet(this::getMaxDateExpression);
        return ColumnDateRange.of(start, end);
    }

    @Override
    public Field<Date> toDateField(String dateExpression) {
        return function(
                "toDate",
                Date.class,
                inline(dateExpression),
                inline(DEFAULT_DATE_FORMAT)
        );
    }

    @Override
    public Condition isNotEmptyDateRange(ColumnDateRange columnDateRange) {
        Condition startNotMin = columnDateRange.getStart().notEqual(getMinDateExpression());
        Condition endNotMax = columnDateRange.getEnd().notEqual(getMaxDateExpression());
        return condition(startNotMin.and(endNotMax).neg());
    }

    @Override
    public <T> Field<T> anyValue(Field<T> field) {
        return DSL.anyValue(field);
    }

    @Override
    public Field<?> arrayOut(List<Field<String>> fields) {
        return field("arrayFilter(x -> x <> '', {0})", Object.class, array(fields));
    }

    @Override
    public ColumnDateRange dateRange(Field<Date> start, Field<Date> inclusiveEnd) {

        // Since coalesce makes Clickhouse certain, that the field is not nullable, it will do silly stuff with it down the line:
        // missing values (for example in outer-joins) will be coerced to 0 = 01-01-1970, which is clearly not correct
        // Therefore we tag the values as Nullable again to make Clickhouse show some respect

        Field<Date> rangeStart = field("{0}::Nullable(Date32)", Date.class, coalesce(
                        start,
                        getMinDateExpression()
                )
        );
        // when aggregating date ranges, we want to treat the last day of the range as excluded,
        // so when using the date value of the end column, we add +1 day as end of the date range
        Field<Date> rangeEnd = field("{0}::Nullable(Date32)", Date.class, coalesce(
                        addDays(inclusiveEnd, inline(1)),
                        getMaxDateExpression()
                )
        );

        return ColumnDateRange.of(rangeStart, rangeEnd);
    }

    @Override
    public Field<Date> addDays(Field<Date> dateColumn, Field<Integer> amountOfDays) {
        return function(
                "addDays",
                Date.class,
                dateColumn,
                amountOfDays
        );
    }

    @Override
    public ColumnDateRange forValidityDate(ResolvedValidityDate validityDate, DateRange dateRestriction) {

        final ColumnDateRange validityDateRange = forValidityDate(validityDate);
        final ColumnDateRange restriction = toColumnDateRange(dateRestriction);

        Field<Date> lowerBound = when(validityDateRange.getStart().lessThan(restriction.getStart()), restriction.getStart())
                .otherwise(validityDateRange.getStart());

        Field<Date> maxDate = getMinDateExpression();
        // we want to add +1 day to the end date - except when it's the max date already
        Field<Date> restrictionUpperBound = when(restriction.getEnd().eq(maxDate), maxDate).otherwise(addDays(restriction.getEnd(), inline(1)));
        Field<Date> upperBound = when(validityDateRange.getEnd().greaterThan(restriction.getEnd()), restrictionUpperBound)
                .otherwise(validityDateRange.getEnd());

        return ColumnDateRange.of(lowerBound, upperBound);
    }

    private ColumnDateRange toColumnDateRange(DateRange dateRestriction) {

        final Field<Date> start = dateRestriction.minimum()
                .<Field<Date>>map(date -> inline(Date.valueOf(date))).orElseGet(this::getMinDateExpression);
        final Field<Date> end = dateRestriction.maximum()
                .<Field<Date>>map(date -> inline(Date.valueOf(date))).orElseGet(this::getMaxDateExpression);
        return ColumnDateRange.of(start, end);
    }

    @Override
    public Collection<? extends OrderField<?>> orderByValidityDates(
            Function<Field<?>, ? extends SortField<?>> ordering,
            List<Field<?>> validityDateFields) {

        return List.of(
                ordering.apply(nullif(validityDateFields.getFirst(), getMinDateExpression())).nullsLast(),
                ordering.apply(nullif(validityDateFields.getLast(), getMaxDateExpression())).nullsLast()
        );
    }

    @Override
    public Field<Date> getMinDateExpression() {
        return field("toDate32({0})", Date.class, MIN_DATE_VALUE);
    }

    @Override
    public Field<Date> getMaxDateExpression() {
        return field("toDate32({0})", Date.class, MAX_DATE_VALUE);
    }

    @Override
    public ColumnDateRange aggregated(ColumnDateRange columnDateRange) {
        return ColumnDateRange.of(
                        min(columnDateRange.getStart()),
                        max(columnDateRange.getEnd())
                )
                .as(columnDateRange.getAlias());
    }

    @Override
    public ColumnDateRange toDualColumn(ColumnDateRange columnDateRange) {
        return ColumnDateRange.of(columnDateRange.getStart(), columnDateRange.getEnd());
    }

    @Override
    public ColumnDateRange intersection(ColumnDateRange left, ColumnDateRange right) {
        Field<Date> greatest = DSL.greatest(left.getStart(), right.getStart());
        Field<Date> least = DSL.least(left.getEnd(), right.getEnd());
        return ColumnDateRange.of(greatest, least);
    }

    @Override
    public QueryStep unnestDaterange(ColumnDateRange nested, QueryStep predecessor, String cteName) {
        return predecessor;
    }

    @Override
    public Field<Object[]> dateRangeAggregation(ColumnDateRange columnDateRange) {
        return field("groupArray({0})", Object[].class, dateRangeToField(columnDateRange));
    }

    @Override
    public Field<Object> dateRangeToField(ColumnDateRange columnDateRange) {
        Field<?> startDateExpression = field("{0}::Nullable(Integer)", Object.class, columnDateRange.getStart());
        Field<?> endDateExpression = field("{0}::Nullable(Integer)", Object.class, columnDateRange.getEnd());

        return function("tuple", Object.class, startDateExpression, endDateExpression);
    }

    @Override
    public Field<String> castToString(Field<?> field) {
        return function("toString", String.class, field);
    }

    @Override
    public Field<Integer> castToInteger(Field<?> field) {
        return function(
                name("CAST"),
                Integer.class,
                field("{0} AS Nullable({1})", field, keyword(SQLDataType.INTEGER.getName()))
        );
    }

    @Override
    public Field<Integer> dateDistance(ChronoUnit datePart, Field<Date> startDate, Field<Date> endDate) {

        String unit = switch (datePart) {
            case DAYS -> "days";
            case MONTHS -> "months";
            case YEARS, DECADES, CENTURIES -> "years";
            default -> throw new UnsupportedOperationException("Given ChronoUnit %s is not supported.");
        };

        Field<Integer> dateDistance = function("age", Integer.class, inline(unit), startDate, endDate);

        // HANA does not support decades or centuries directly
        dateDistance = switch (datePart) {
            case DECADES -> dateDistance.divide(10);
            case CENTURIES -> dateDistance.divide(100);
            default -> dateDistance;
        };

        // otherwise HANA would return floating point numbers for date distances
        return dateDistance.cast(Integer.class);
    }


    @Override
    public <T> Field<T> random(Field<T> column) {
        return field(
                "groupArraySample(1)({0})[1]",
                column.getType(),
                column
        );
    }

    @Override
    public Condition likeRegex(Field<String> field, String pattern) {
        return condition(function("match", Boolean.class, field, inline(pattern)));
    }


    @Override
    public Field<String> yearQuarter(Field<Date> dateField) {
        return field("formatDateTime({0}, '%Y-Q%Q')", String.class, dateField);
    }

}

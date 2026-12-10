package com.bakdata.conquery.sql.conversion.dialect.hana;

import static com.bakdata.conquery.sql.execution.ResultSetProcessor.UNIT_SEPARATOR;
import static org.jooq.impl.DSL.*;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.concepts.ValidityDate;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.conversion.forms.StratificationFunctions;
import com.bakdata.conquery.sql.conversion.model.ColumnDateRange;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.impl.DSL;

public class HanaSqlFunctionProvider implements SqlFunctionProvider, StratificationFunctions {

	public static final String MAX_DATE_VALUE = "9999-12-31";
	public static final String MIN_DATE_VALUE = "0001-01-01";
	public static final String DATERANGE_SEPARATOR = "/";

	public static final char DATE_SET_SEPARATOR = UNIT_SEPARATOR;
	private static final String ANY_CHAR_REGEX = ".*";
	private static final String GENERATED_PERIOD_END = "GENERATED_PERIOD_END";
	private static final int SERIES_INCREMENT = 1;
	private static final String NOP_TABLE = "DUMMY";
	private final Field<Date> UNIX_0_DATE = toDateField("1970-01-01");

	@Override
	public String getAnyCharRegex() {
		return ANY_CHAR_REGEX;
	}


	@Override
	public Table<? extends Record> getNoOpTable() {
		// see https://help.sap.com/docs/SAP_DATA_HUB/e8d3e271a4554a35a5a6136d3d6af3f8/4d4b939b37b84bea8b2aa2ada640c392.html
		return table(name(NOP_TABLE));
	}

	@Override
	public Condition unconditionalJoinCondition() {
		// Hana requires a specific syntax structure, this is the minimal solution.
		return inline(true).eq(inline(true));
	}

	@Override
	public ColumnDateRange forCDateRange(CDateRange daterange) {

		String startDateExpression = MIN_DATE_VALUE;
		String endDateExpression = MAX_DATE_VALUE;

		if (daterange.hasLowerBound()) {
			startDateExpression = daterange.getMin().toString();
		}
		if (daterange.hasUpperBound()) {
			// end date is expected to be handled as exclusive, but if it's already the maximum date, we can't add +1 day
			if (Objects.equals(daterange.getMax(), LocalDate.ofEpochDay(CDateRange.POSITIVE_INFINITY))) {
				throw new UnsupportedOperationException("Given daterange has an upper bound of CDateRange.POSITIVE_INFINITY, which is not supported by ConQuery's HANA dialect.");
			}
			LocalDate exclusiveMaxDate = daterange.getMax().plusDays(1);
			endDateExpression = exclusiveMaxDate.toString();
		}

		return ColumnDateRange.of(toDateField(startDateExpression), toDateField(endDateExpression));
	}

	@Override
	public Field<Date> toDateField(String dateExpression) {
		return function("TO_DATE", Date.class, inline(dateExpression), inline(DEFAULT_DATE_FORMAT));
	}

	@Override
	public Condition isNotEmptyDateRange(ColumnDateRange columnDateRange) {
		return columnDateRange.getStart().notEqual(getMinDateExpression()).or(columnDateRange.getEnd().notEqual(getMaxDateExpression()));

	}


	@Override
	public <T> Field<T> anyValue(Field<T> field) {
		// Hana does not have any_value
		return DSL.min(field);
	}

	@Override
	public ColumnDateRange forDateColumns(String tableName, Column startColumn, Column endColumn) {

		final Field<Date> rangeStart = coalesce(field(name(tableName, startColumn.getName()), Date.class), getMinDateExpression());
		// when aggregating date ranges, we want to treat the last day of the range as excluded,
		// so when using the date value of the end column, we add +1 day as end of the date range
		final Field<Date> rangeEnd = coalesce(addDays(field(name(tableName, endColumn.getName()), Date.class), inline(1)), getMaxDateExpression());

		return ColumnDateRange.of(rangeStart, rangeEnd);
	}

	@Override
	public Field<Date> addDays(Field<Date> dateColumn, Field<Integer> amountOfDays) {
		return function("ADD_DAYS", Date.class, dateColumn, amountOfDays);
	}

	@Override
	public Field<Date> addYears(Field<Date> date, Field<Integer> amount) {
		return function("ADD_YEARS", Date.class, date, amount);
	}

	@Override
	public Field<Date> addMonths(Field<Date> date, Field<Integer> amount) {
		return function("ADD_MONTHS", Date.class, date, amount);
	}

	@Override
	public Field<Date> jumpToYearStart(Field<Date> date) {
		return field(
				"SERIES_ROUND({0}, {1}, {2})",
				Date.class,
				date,
				inline("INTERVAL 1 YEAR"),
				keyword("ROUND_DOWN")
		);
	}

	@Override
	public Field<Date> upperBoundYearEnd(ColumnDateRange dateRange) {
		return field(
				"SERIES_ROUND({0}, {1}, {2})",
				Date.class,
				dateRange.getEnd(),
				inline("INTERVAL 1 YEAR"),
				keyword("ROUND_UP")
		);
	}

	@Override
	public Field<Integer> intSeriesField() {
		return field(name(GENERATED_PERIOD_END), Integer.class);
	}

	@Override
	public Table<Record> generateIntSeries(int start, int end) {
		// HANA returns an empty set for equal bounds. Shifting the start and selecting GENERATED_PERIOD_END preserves the expected single value.
		final int adjustedStart = start - 1;
		return table("SERIES_GENERATE_INTEGER({0}, {1}, {2})", SERIES_INCREMENT, adjustedStart, end);
	}

	@Override
	public ColumnDateRange forValidityDate(ValidityDate validityDate, CDateRange dateRestriction) {

		final ColumnDateRange validityDateRange = forValidityDate(validityDate);
		final ColumnDateRange restriction = toColumnDateRange(dateRestriction);

		final Field<Date> lowerBound = when(validityDateRange.getStart().lessThan(restriction.getStart()), restriction.getStart()).otherwise(validityDateRange.getStart());

		final Field<Date> maxDate = toDateField(MAX_DATE_VALUE); // we want to add +1 day to the end date - except when it's the max date already
		final Field<Date> restrictionUpperBound = when(restriction.getEnd().eq(maxDate), maxDate).otherwise(addDays(restriction.getEnd(), inline(1)));
		final Field<Date> upperBound = when(validityDateRange.getEnd().greaterThan(restriction.getEnd()), restrictionUpperBound).otherwise(validityDateRange.getEnd());

		return ColumnDateRange.of(lowerBound, upperBound);
	}

	private ColumnDateRange toColumnDateRange(CDateRange dateRestriction) {

		String startDateExpression = MIN_DATE_VALUE;
		String endDateExpression = MAX_DATE_VALUE;

		if (dateRestriction.hasLowerBound()) {
			startDateExpression = dateRestriction.getMin().toString();
		}
		if (dateRestriction.hasUpperBound()) {
			endDateExpression = dateRestriction.getMax().toString();
		}

		return ColumnDateRange.of(toDateField(startDateExpression), toDateField(endDateExpression));
	}


	@Override
	public Field<Date> getMinDateExpression() {
		return toDateField(MIN_DATE_VALUE);
	}

	@Override
	public Field<Date> getMaxDateExpression() {
		return toDateField(MAX_DATE_VALUE);
	}

	@Override
	public Field<String> dateRangeAggregation(ColumnDateRange columnDateRange) {

		Field<String> stringAggregation = stringAggregation(dateRangeToField(columnDateRange), toChar(DATE_SET_SEPARATOR),
				// The coalesce is necessary so that hana isn't upset about a potential `order by null` which happens for empty date-ranges
				List.of(coalesce(columnDateRange.getStart(), getMinDateExpression())));

		// encapsulate all ranges (including empty ranges) within curly braces
		return stringAggregation;
	}

	@Override
	public Field<String> dateRangeToField(ColumnDateRange columnDateRange) {
		// translation is handled in printer
		return field("'[' || {0} || {2} || {1} || ')'", String.class, castToString(columnDateRange.getStart()), castToString(columnDateRange.getEnd()), DATERANGE_SEPARATOR);
	}

	@Override
	public Field<String> castToString(Field<?> field) {
		return function(unquotedName("TO_VARCHAR"), String.class, field);
	}

	@Override
	public Field<Integer> dateToInteger(Field<Date> field) {
		return function("DAYS_BETWEEN", Integer.class, UNIX_0_DATE, field);
	}

	@Override
	public Field<String> substring(Field<String> string, int start, int end) {
		return DSL.substring(string, start, end);
	}

	@Override
	public Field<Integer> castToInteger(Field<?> field) {
		return function(unquotedName("TO_INTEGER"), Integer.class, field);
	}

	@Override
	public Field<Integer> dateDistance(ChronoUnit datePart, Field<Date> startDate, Field<Date> endDate) {

		String betweenFunction = switch (datePart) {
			case DAYS -> "DAYS_BETWEEN";
			case MONTHS -> "MONTHS_BETWEEN";
			case YEARS, DECADES, CENTURIES -> "YEARS_BETWEEN";
			default -> throw new UnsupportedOperationException("Given ChronoUnit %s is not supported.");
		};

		Field<Integer> dateDistance = function(betweenFunction, Integer.class, startDate, endDate);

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
		return field("{0}({1} {2})", column.getType(), keyword("FIRST_VALUE"), column, orderBy(function("RAND", Object.class)));
	}

	@Override
	public Condition likeRegex(Field<String> field, String pattern) {
		return condition("{0} {1} {2}", field, keyword("LIKE_REGEXPR"), pattern);
	}


	@Override
	public Field<String> yearQuarter(Field<Date> dateField) {
		return function("QUARTER", String.class, dateField);
	}

	@Override
	public Field<Integer> year(Field<Date> dateField) {
		return function("YEAR", Integer.class, dateField);
	}

	@Override
	public Field<Boolean> isNull(Field<?> field) {
		// DSl.isNull does not work in some cases for Hana. This accomplishes the same thing with extra steps (:
		return DSL.function("IFNULL", Boolean.class, field, inline(true));
	}
}

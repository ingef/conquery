package com.bakdata.conquery.sql.translate.dialect;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.result.SqlResultEncoding;
import com.bakdata.conquery.sql.translate.conversion.select.DistinctSelectConverter;
import com.bakdata.conquery.sql.translate.conversion.select.SelectConversionContext;
import com.bakdata.conquery.sql.translate.form.StratificationFunctions;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * Database-specific capabilities exposed to the framework-neutral SQL translate.
 *
 * <p>This contract belongs to the SQL connector and must only use types owned by the connector or its public model
 * dependencies. Backend query DTOs, converter registries, runtime connections, and result processing are deliberately
 * excluded.</p>
 *
 * <p>Concrete backend integrations may extend this contract with temporary adapter interfaces while the legacy translate
 * is migrated. Those adapters must not become dependencies of the framework-neutral translate.</p>
 */
public interface TranslatorDialect {

	/** Any condition accepted by this database when a join has no mapping-key comparison. */
	default Condition unconditionalJoinCondition() {
		return DSL.noCondition();
	}

	default ColumnDateRange toDualColumn(ColumnDateRange range) {
		return ColumnDateRange.of(range.getStart(), range.getEnd());
	}

	default Condition orAgg(Field<Boolean> field) {
		throw new UnsupportedOperationException("Boolean aggregation is not implemented by this dialect");
	}

	/** Counts the exact number of distinct non-null values in one field. */
	default Field<Integer> countDistinct(Field<?> field) {
		return DSL.countDistinct(field);
	}

	default Field<?> arrayOut(List<Field<String>> fields) {
		throw new UnsupportedOperationException("Array output is not implemented by this dialect");
	}

	default ConnectorSqlSelects distinctSelect(
			BuiltInSelects.Values select,
			SelectConversionContext context) {
		return DistinctSelectConverter.connectorSelect(select, context);
	}

	default Field<String> castToString(Field<?> field) {
		return field.cast(String.class);
	}

	default Field<Integer> castToInteger(Field<?> field) {
		return field.cast(Integer.class);
	}

	default Field<Integer> dateToInteger(Field<Date> field) {
		return castToInteger(field);
	}

	default Field<String> stringAggregation(Field<String> field, Field<String> delimiter, List<Field<?>> orderByFields) {
		throw new UnsupportedOperationException("String aggregation is not implemented by this dialect");
	}

	/** Encodes the distinct concept values for this dialect's result reader. */
	default Field<?> aggregateConceptValues(Field<String> value, boolean asIds) {
		return stringAggregation(value, DSL.toChar(SqlResultEncoding.UNIT_SEPARATOR), List.of(value));
	}

	default Collection<? extends OrderField<?>> orderByValidityDates(Function<Field<?>, ? extends SortField<?>> ordering, List<Field<?>> validityDateFields) {
		throw new UnsupportedOperationException("Validity-date ordering is not implemented by this dialect");
	}

	default <T> Field<T> random(Field<T> field) {
		throw new UnsupportedOperationException("Random aggregation is not implemented by this dialect");
	}

	/** Expression used as the database-specific lower infinity sentinel for dates. */
	Field<Date> minimumDate();

	/** Expression used as the database-specific upper infinity sentinel for dates. */
	Field<Date> maximumDate();

	/** Date range representing no date value. */
	default ColumnDateRange emptyDateRange() {
		return ColumnDateRange.of(DSL.inline(null, Date.class), DSL.inline(null, Date.class));
	}

	/** Logically unbounded date range using the database-specific date sentinels. */
	default ColumnDateRange unboundedDateRange() {
		return ColumnDateRange.of(minimumDate(), maximumDate());
	}

	/**
	 * Logically unbounded date range when the supplied condition holds, and an empty range otherwise.
	 */
	default ColumnDateRange conditionalUnboundedDateRange(Condition condition) {
		return ColumnDateRange.of(
				DSL.when(condition.isTrue(), minimumDate()),
				DSL.when(condition.isTrue(), maximumDate())
		);
	}

	/** Form stratification expressions for this database. */
	default StratificationFunctions stratificationFunctions() {
		throw new UnsupportedOperationException("Form stratification is not implemented by this dialect");
	}

	/** Intersect two half-open date ranges. */
	default ColumnDateRange intersection(ColumnDateRange left, ColumnDateRange right) {
		return ColumnDateRange.of(
				DSL.greatest(left.getStart(), right.getStart()),
				DSL.least(left.getEnd(), right.getEnd())
		);
	}

	/** Test whether a date range contains a concrete bound. */
	default Condition isNotEmptyDateRange(ColumnDateRange range) {
		return range.getStart().notEqual(minimumDate()).or(range.getEnd().notEqual(maximumDate()));
	}

	/** Regex fragment matching any number of characters in this dialect. */
	default String regexAnyCharacters() {
		return ".*";
	}

	/** Test whether a string field matches the supplied regular expression. */
	default Condition regexMatches(Field<String> field, String pattern) {
		return field.likeRegex(pattern);
	}

	/**
	 * Calculate the distance between an inclusive start date and an inclusive end date in the requested unit.
	 *
	 * @throws UnsupportedOperationException when the dialect does not support date-distance operations
	 */
	default Field<Integer> dateDistance(ChronoUnit unit, Field<Date> startDate, LocalDate endDate) {
		throw new UnsupportedOperationException("Date-distance calculation is not implemented by this dialect");
	}

	/** Distance between two date expressions; used with half-open bounds for duration sums. */
	default Field<Integer> dateDistance(ChronoUnit unit, Field<Date> startDate, Field<Date> endDate) {
		throw new UnsupportedOperationException("Date-distance calculation is not implemented by this dialect");
	}

	/** Shift a date by a number of days. */
	default Field<Date> addDays(Field<Date> date, Field<Integer> days) {
		return date.add(days);
	}

	/** Convert nullable, inclusive physical date bounds to the translate's half-open range representation. */
	default ColumnDateRange dateRange(Field<Date> start, Field<Date> inclusiveEnd) {
		return ColumnDateRange.of(
				DSL.coalesce(start, minimumDate()),
				DSL.coalesce(addDays(inclusiveEnd, DSL.inline(1)), maximumDate())
		);
	}

	/** Expand a physical range column into half-open date bounds. */
	default ColumnDateRange dateRangeColumn(Field<?> range) {
		throw new UnsupportedOperationException("Physical date-range columns are not implemented by this dialect");
	}

	/** A key identifying both the year and quarter of a date. */
	default Field<String> yearQuarter(Field<Date> date) {
		throw new UnsupportedOperationException("Year-quarter expressions are not implemented by this dialect");
	}

	/** Calendar year of a date. */
	default Field<Integer> year(Field<Date> date) {
		return DSL.year(date);
	}

	/** First day of the quarter containing a date. */
	default Field<Date> quarterStart(Field<Date> date) {
		throw new UnsupportedOperationException("Quarter boundaries are not implemented by this dialect");
	}

	/** First day of the quarter following a date. */
	default Field<Date> nextQuarterStart(Field<Date> date) {
		throw new UnsupportedOperationException("Quarter boundaries are not implemented by this dialect");
	}

	/** SQL expression for an already-resolved external entity ID. */
	default Field<String> externalId(String id) {
		return DSL.inline(id, SQLDataType.VARCHAR);
	}

	/**
	 * Render ordered external string values in the physical representation expected by this dialect's result reader.
	 */
	default Field<?> externalStringValues(List<String> values) {
		if (values.isEmpty()) {
			return DSL.inline(null, String.class);
		}
		Field<String> concatenated = DSL.inline(values.getFirst());
		for (String value : values.subList(1, values.size())) {
			concatenated = DSL.concat(concatenated, DSL.inline(String.valueOf(SqlResultEncoding.UNIT_SEPARATOR)), DSL.inline(value));
		}
		return concatenated;
	}

	/** Dummy table used by dialects that cannot select literal values without a FROM clause. */
	default Table<? extends Record> literalSelectTable() {
		return DSL.noTable();
	}

	/** Convert an inclusive resolved date range to the translate's half-open date-range representation. */
	default ColumnDateRange dateRangeLiteral(DateRange dateRange) {
		final Field<Date> start = dateRange.minimum()
				.<Field<Date>>map(value -> DSL.inline(Date.valueOf(value)))
				.orElseGet(this::minimumDate);
		final Field<Date> end = dateRange.maximum()
				.<Field<Date>>map(value -> DSL.inline(Date.valueOf(value.plusDays(1))))
				.orElseGet(this::maximumDate);
		return ColumnDateRange.of(start, end);
	}

	/**
	 * Aggregate a field to an arbitrary value from its group.
	 *
	 * <p>The exact expression is dialect-specific. For example, a database without an {@code ANY_VALUE} aggregate may
	 * use {@code MIN} as an equivalent deterministic representative where the translate only requires one value.</p>
	 */
	<T> Field<T> anyValue(Field<T> field);

	/**
	 * Render the bounds of one date range into the database-specific physical result representation.
	 */
	Field<?> renderDateRange(Field<Date> start, Field<Date> end);

	/**
	 * Aggregate multiple date ranges into the database-specific physical result representation.
	 */
	Field<?> aggregateDateRanges(Field<Date> start, Field<Date> end);

	/** Maximum identifier length supported by the target database. */
	int getNameMaxLength();

	/** Whether the dialect represents date ranges in one database column instead of separate start and end columns. */
	default boolean supportsSingleColumnRanges() {
		return false;
	}

	/**
	 * Expand a physical single-column date range into a query step exposing its logical start and end fields.
	 *
	 * @throws UnsupportedOperationException when a dialect advertises single-column ranges without implementing the
	 * expansion
	 */
	default QueryStep unnestDateRange(ColumnDateRange dateRange, QueryStep predecessor, String cteName) {
		throw new UnsupportedOperationException("Single-column date-range expansion is not implemented by this dialect");
	}
}

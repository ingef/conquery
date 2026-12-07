package com.bakdata.conquery.sql.conversion.dialect;

import static org.jooq.impl.DSL.*;

import java.sql.Date;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import com.bakdata.conquery.apiv1.query.concept.filter.CQTable;
import com.bakdata.conquery.models.common.CDateSet;
import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.concepts.DaterangeSelectOrFilter;
import com.bakdata.conquery.models.datasets.concepts.ValidityDate;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.sql.conversion.SharedAliases;
import com.bakdata.conquery.sql.conversion.model.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.SortField;
import org.jooq.impl.DSL;

/**
 * Dialect operations for representing, comparing, and rendering date ranges.
 */
public interface DateRangeFunctions {

	String DEFAULT_DATE_FORMAT = "yyyy-mm-dd";

	default Collection<? extends OrderField<?>> orderByValidityDates(
			Function<Field<?>, ? extends SortField<?>> ordering,
			List<Field<?>> validityDateFields
	) {
		return List.of(
				ordering.apply(nullif(validityDateFields.getFirst(), getMinDateExpression())).nullsLast(),
				ordering.apply(nullif(validityDateFields.getLast(), getMaxDateExpression())).nullsLast()
		);
	}

	/**
	 * Return date-Field for the lowest representable date. This is specific per Database engine.
	 *
	 * @implSpec We assume, that this value is unreachable and therefore treat it as infinity.
	 */
	Field<Date> getMinDateExpression();

	/**
	 * Return date-Field for the highest representable date. This is specific per Database engine.
	 *
	 * @implSpec We assume, that this value is unreachable and therefore treat it as infinity.
	 */
	Field<Date> getMaxDateExpression();

	/**
	 * A date restriction condition is true if holds: dateRestrictionStart < daterangeEnd and dateRestrictionEnd > daterangeStart. The ends of both ranges are
	 * exclusive.
	 */
	default Condition dateRestriction(ColumnDateRange dateRestriction, ColumnDateRange daterange) {
		final Condition startsBeforeEnd = dateRestriction.getStart().lessThan(daterange.getEnd());
		final Condition endsAfterStart = dateRestriction.getEnd().greaterThan(daterange.getStart());
		return condition(startsBeforeEnd.and(endsAfterStart));
	}

	/**
	 * Creates a {@link ColumnDateRange} as a SQL representation of the {@link CDateRange}.
	 */
	ColumnDateRange forCDateRange(CDateRange daterange);

	/**
	 * Creates a list of {@link ColumnDateRange}s for each {@link CDateRange} of the given {@link CDateSet}. Each {@link ColumnDateRange} will be aliased with
	 * the same given {@link SharedAliases}.
	 */
	default List<ColumnDateRange> forCDateSet(CDateSet dateset, SharedAliases alias){
		if (dateset.isEmpty()) {
			// Need to explicitly provide an empty result
			return List.of(emptyColumnDateRange().as(alias.getAlias()));
		}

		return dateset.asRanges().stream()
				.map(this::forCDateRange)
				.map(dateRange -> dateRange.as(alias.getAlias()))
				.toList();
	}

	/**
	 * Creates a {@link ColumnDateRange} for a tables {@link ValidityDate}.
	 */
	default ColumnDateRange forValidityDate(ValidityDate validityDate) {
		final String tableName = validityDate.getConnector().resolveTableId().getTable();
		if (validityDate.isSingleColumnDaterange()) {
			final Column column = validityDate.getColumn().resolve();
			return forDateColumns(tableName, column, column);
		}

		return forDateColumns(
				tableName,
				validityDate.getStartColumn().resolve(),
				validityDate.getEndColumn().resolve()
		);
	}

	/**
	 * Creates a date range from the given inclusive start and end columns.
	 */
	ColumnDateRange forDateColumns(String tableName, Column startColumn, Column endColumn);

	/**
	 * Create condition for if the validityDate is empty.
	 * Empty means not having both start and end, having just one is acceptable.
	 */
	default Condition isNotEmptyValidityDate(ValidityDate validityDate) {
		if (validityDate.isSingleColumnDaterange()) {
			ColumnId singleColumn = validityDate.getColumn();
			return field(name(singleColumn.getTable().getTable(), singleColumn.getColumn())).isNotNull();
		}

		ColumnId startColumn = validityDate.getStartColumn();
		ColumnId endColumn = validityDate.getEndColumn();

		Condition isNotEmptyStart = field(name(startColumn.getTable().getTable(), startColumn.getColumn())).isNotNull();
		Condition isNotEmptyEnd = field(name(endColumn.getTable().getTable(), endColumn.getColumn())).isNotNull();

		return isNotEmptyStart.or(isNotEmptyEnd);
	}

	/**
	 * Creates a {@link ColumnDateRange} of maximum range.
	 */
	default ColumnDateRange allRange() {
		return ColumnDateRange.of(getMinDateExpression(), getMaxDateExpression());
	}

	/**
	 * Creates a {@link ColumnDateRange} for a tables {@link CQTable}s validity date. The validity dates bounds will be restricted by the given date
	 * restriction.
	 */
	ColumnDateRange forValidityDate(ValidityDate validityDate, CDateRange dateRestriction);

	default ColumnDateRange forArbitraryDateRange(DaterangeSelectOrFilter daterangeSelectOrFilter) {
		final String tableName = daterangeSelectOrFilter.getTable().getName();
		if (daterangeSelectOrFilter.isSingleColumnDaterange()) {
			final Column column = daterangeSelectOrFilter.getColumn().resolve();
			return forDateColumns(tableName, column, column);
		}

		return forDateColumns(
				tableName,
				daterangeSelectOrFilter.getStartColumn().resolve(),
				daterangeSelectOrFilter.getEndColumn().resolve()
		);
	}

	/**
	 * Given a single-column {@link ColumnDateRange}, it will create a new {@link ColumnDateRange} with a start and end field.
	 * For dialects that don't support single-column ranges, it will create a copy of the given {@link ColumnDateRange}.
	 *
	 * @return A {@link ColumnDateRange} which has a start and end field.
	 */
	default ColumnDateRange toDualColumn(ColumnDateRange columnDateRange) {
		return ColumnDateRange.of(columnDateRange.getStart(), columnDateRange.getEnd());
	}

	/**
	 * Return {@link ColumnDateRange} containing intersection / shared time of input columns.
	 */
	default ColumnDateRange intersection(ColumnDateRange left, ColumnDateRange right) {
		return ColumnDateRange.of(
				DSL.greatest(left.getStart(), right.getStart()),
				DSL.least(left.getEnd(), right.getEnd())
		);
	}

	/**
	 * Aggregates date ranges into the dialect's result representation.
	 */
	Field<?> dateRangeAggregation(ColumnDateRange columnDateRange);

	/**
	 * Converts a single date range into the dialect's result representation.
	 */
	Field<?> dateRangeToField(ColumnDateRange columnDateRange);

	default ColumnDateRange allRangeIf(Condition condition) {
		return ColumnDateRange.of(
				when(condition.isTrue(), getMinDateExpression()),
				when(condition.isTrue(), getMaxDateExpression())
		);
	}

	default Field<Date> toDateField(String dateExpression) {
		return toDate(dateExpression, DEFAULT_DATE_FORMAT);
	}

	/**
	 * Empty if start is equal to getMinDateExpression and end is equal to getMaxDateExpression.
	 */
	Condition isNotEmptyDateRange(ColumnDateRange columnDateRange);

	default ColumnDateRange emptyColumnDateRange() {
		return ColumnDateRange.of(inline(null, Date.class), inline(null, Date.class));
	}
}

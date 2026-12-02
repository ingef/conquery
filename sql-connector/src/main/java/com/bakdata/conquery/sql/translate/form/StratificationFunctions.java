package com.bakdata.conquery.sql.translate.form;

import static com.bakdata.conquery.sql.translate.form.FormConstants.DAY_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.translate.form.FormConstants.INDEX_SELECTOR;
import static com.bakdata.conquery.sql.translate.form.FormConstants.INDEX_START;
import static com.bakdata.conquery.sql.translate.form.FormConstants.QUARTER_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.translate.form.FormConstants.QUARTER_END;
import static com.bakdata.conquery.sql.translate.form.FormConstants.QUARTER_START;
import static com.bakdata.conquery.sql.translate.form.FormConstants.YEAR_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.translate.form.FormConstants.YEAR_END;
import static com.bakdata.conquery.sql.translate.form.FormConstants.YEAR_END_QUARTER_ALIGNED;
import static com.bakdata.conquery.sql.translate.form.FormConstants.YEAR_START;
import static com.bakdata.conquery.sql.translate.form.Interval.DAYS_PER_QUARTER;
import static com.bakdata.conquery.sql.translate.form.Interval.DAYS_PER_YEAR;
import static com.bakdata.conquery.sql.translate.form.Interval.MONTHS_PER_QUARTER;

import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.forms.util.CalendarUnit;
import com.bakdata.conquery.models.forms.util.IndexPlacement;
import com.bakdata.conquery.models.forms.util.IndexSelector;
import com.bakdata.conquery.models.forms.util.ResolutionAndAlignment;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.SharedAliases;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

public abstract class StratificationFunctions {

	public ColumnDateRange ofStartAndEnd(Field<Date> start, Field<Date> end) {
		return ColumnDateRange.of(start, end); // needs to be overwritten for dialects that support single-column ranges
	}

	protected abstract TranslatorDialect getDialect();

	protected abstract Field<Date> addMonths(Field<Date> date, Field<Integer> amount);

	protected abstract Field<Date> addYears(Field<Date> date, Field<Integer> amount);

	protected abstract Field<Date> jumpToYearStart(Field<Date> date);

	/**
	 * Extract the lower bounds from a given daterange.
	 */
	public Field<Date> lower(ColumnDateRange dateRange) {
		return dateRange.getStart();
	}

	/**
	 * Extract the inclusive upper bound from a given daterange.
	 */
	protected Field<Date> inclusiveUpper(ColumnDateRange dateRange) {
		return getDialect().addDays(exclusiveUpper(dateRange), DSL.inline(-1));
	}

	/**
	 * Extract the exclusive upper bound from a given daterange.
	 */
	protected Field<Date> exclusiveUpper(ColumnDateRange dateRange) {
		return dateRange.getEnd();
	}

	/**
	 * Calculates the start and end date based on the given start date and an interval expression.
	 */
	protected ColumnDateRange calcRange(Field<Date> start, Interval interval) {
		final Field<Integer> index = intSeriesField();
		return ofStartAndEnd(
				shiftByInterval(start, interval, index, Offset.MINUS_ONE),
				shiftByInterval(start, interval, index, Offset.NONE)
		);
	}

	/**
	 * Extracts the absolute index start date by using the lower bound of the provided date range.
	 */
	public Field<Date> absoluteIndexStartDate(ColumnDateRange dateRange) {
		return lower(dateRange);
	}

	/**
	 * Determines the start of the year based on the lower bound of the provided date range.
	 */
	public Field<Date> lowerBoundYearStart(ColumnDateRange dateRange) {
		return jumpToYearStart(lower(dateRange));
	}

	/**
	 * Determines the exclusive end (first day of the next year) of the upper bound of the provided date range.
	 */
	public abstract Field<Date> upperBoundYearEnd(ColumnDateRange dateRange);

	/**
	 * Determines the end of the upper bound of the provided date range, but aligned on the quarter of the lower bound of the
	 * provided daterange.
	 */
	public Field<Date> upperBoundYearEndQuarterAligned(ColumnDateRange dateRange) {
		final Field<Date> upper = exclusiveUpper(dateRange);
		final Field<Date> aligned = addMonths(jumpToYearStart(upper), quartersInMonths(lower(dateRange), Offset.MINUS_ONE));
		return DSL.when(aligned.lessThan(upper), shiftByInterval(aligned, Interval.ONE_YEAR_INTERVAL, DSL.inline(1), Offset.NONE))
				.otherwise(aligned);
	}

	/**
	 * Calculates the start of the quarter using the lower bound of the provided date range.
	 */
	public Field<Date> lowerBoundQuarterStart(ColumnDateRange dateRange) {
		return jumpToQuarterStart(lower(dateRange));
	}

	/**
	 * Calculates the start of the quarter of the given date.
	 */
	public Field<Date> jumpToQuarterStart(Field<Date> date) {
		return addMonths(jumpToYearStart(date), quartersInMonths(date, Offset.MINUS_ONE));
	}

	/**
	 * Calculates the exclusive end (first day of the next quarter) of the upper bound of the provided date range.
	 */
	public Field<Date> upperBoundQuarterEnd(ColumnDateRange dateRange) {
		return jumpToNextQuarterStart(inclusiveUpper(dateRange));
	}

	/**
	 * Calculates the start of the next quarter of the given date.
	 */
	public Field<Date> jumpToNextQuarterStart(Field<Date> date) {
		return addMonths(jumpToYearStart(date), quartersInMonths(date, Offset.NONE));
	}

	/**
	 * The int field generated by the {@link #generateIntSeries(int, int)}
	 */
	public abstract Field<Integer> intSeriesField();

	/**
	 * Generates a series of integers from the start value to the exclusive end value.
	 */
	public abstract Table<Record> generateIntSeries(int start, int end);

	/**
	 * Generates a date field representing the selected index strategy using the given validity date range.
	 */
	public Field<Date> indexSelectorField(IndexSelector indexSelector, ColumnDateRange validityDate) {
		return switch (indexSelector) {
			case EARLIEST -> DSL.min(lower(validityDate));
			case LATEST -> DSL.max(inclusiveUpper(validityDate));
			case RANDOM -> {
				final TranslatorDialect dialect = getDialect();
				final Field<Date> start = lower(validityDate);
				final Field<Integer> days = dialect.dateDistance(ChronoUnit.DAYS, start, exclusiveUpper(validityDate));
				final Field<Double> randomDays = DSL.function("RAND", Double.class).times(days);
				final Field<Date> randomDateInRange = dialect.addDays(start, dialect.castToInteger(DSL.floor(randomDays)));
				yield dialect.random(randomDateInRange);
			}
		};
	}

	/**
	 * Shifts a start date by the given number of intervals after applying the offset.
	 */
	public Field<Date> shiftByInterval(Field<Date> startDate, Interval interval, Field<Integer> amount, Offset offset) {
		final Field<Integer> distance = amount.plus(offset.getOffset()).times(interval.getAmount());
		return switch (interval) {
			case ONE_YEAR_INTERVAL -> addYears(startDate, distance);
			case QUARTER_INTERVAL -> addMonths(startDate, distance);
			case YEAR_AS_DAYS_INTERVAL, NINETY_DAYS_INTERVAL, ONE_DAY_INTERVAL -> getDialect().addDays(startDate, distance);
		};
	}

	private Field<Integer> quartersInMonths(Field<Date> date, Offset offset) {
		final TranslatorDialect dialect = getDialect();
		final Field<String> quarter = DSL.function("RIGHT", String.class, dialect.yearQuarter(date), DSL.inline(1));
		return dialect.castToInteger(quarter).plus(offset.getOffset()).times(MONTHS_PER_QUARTER);
	}

	/**
	 * Generates the start and end field for the respective index placement and time unit.
	 */
	public List<Field<Date>> indexStartFields(IndexPlacement indexPlacement, CalendarUnit timeUnit) {

		Field<Date> positiveStart;
		Field<Date> negativeStart;

		switch (timeUnit) {
			case QUARTERS -> {
				switch (indexPlacement) {
					case BEFORE -> {
						Field<Date> nextQuarterStart = jumpToNextQuarterStart(INDEX_SELECTOR);
						positiveStart = nextQuarterStart;
						negativeStart = nextQuarterStart;
					}
					case AFTER -> {
						Field<Date> quarterStart = jumpToQuarterStart(INDEX_SELECTOR);
						positiveStart = quarterStart;
						negativeStart = quarterStart;
					}
					case NEUTRAL -> {
						positiveStart = jumpToNextQuarterStart(INDEX_SELECTOR);
						negativeStart = jumpToQuarterStart(INDEX_SELECTOR);
					}
					default -> throw new CombinationNotSupportedException(indexPlacement, timeUnit);
				}
			}
			case DAYS -> {
				switch (indexPlacement) {
					case BEFORE, AFTER -> {
						positiveStart = INDEX_SELECTOR;
						negativeStart = INDEX_SELECTOR;
					}
					case NEUTRAL -> {
						positiveStart = getDialect().addDays(INDEX_SELECTOR, DSL.inline(1));
						negativeStart = INDEX_SELECTOR;
					}
					default -> throw new CombinationNotSupportedException(indexPlacement, timeUnit);
				}
			}
			default -> throw new CombinationNotSupportedException(indexPlacement, timeUnit);
		}

		return List.of(
				positiveStart.as(SharedAliases.INDEX_START_POSITIVE.getAlias()),
				negativeStart.as(SharedAliases.INDEX_START_NEGATIVE.getAlias())
		);
	}

	/**
	 * Calculates the count of the required resolution windows based on the provided resolution, alignment, and date range.
	 *
	 * @return A {@link Field<Integer>} representing the count of resolution windows.
	 * @throws CombinationNotSupportedException if the combination of resolution and alignment is not supported.
	 */
	public Field<Integer> calculateResolutionWindowCount(ResolutionAndAlignment resolutionAndAlignment, ColumnDateRange bounds) {
		TranslatorDialect functionProvider = getDialect();
		return switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> DSL.inline(1);
			case YEARS -> calculateResolutionWindowForYearResolution(resolutionAndAlignment, bounds, functionProvider);
			case QUARTERS -> calculateResolutionWindowForQuarterResolution(resolutionAndAlignment, bounds, functionProvider);
			case DAYS -> functionProvider.dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
										 .as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
		};
	}

	/**
	 * Determines the stratification range based on resolution and alignment parameters. The created stratification range is bound by the given range.
	 */
	public ColumnDateRange createStratificationRange(ResolutionAndAlignment resolutionAndAlignment, ColumnDateRange bounds) {

		TranslatorDialect functionProvider = getDialect();

		final ColumnDateRange stratificationRange = switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> bounds;
			case YEARS -> createStratificationRangeForYearResolution(resolutionAndAlignment);
			case QUARTERS -> createStratificationRangeForQuarterResolution(resolutionAndAlignment);
			case DAYS -> calcRange(INDEX_START, Interval.ONE_DAY_INTERVAL);
		};

		return functionProvider.intersection(stratificationRange, bounds).as(bounds.getAlias());
	}

	/**
	 * The index field for the corresponding resolution index.
	 */
	public Field<Integer> index(SqlIdColumns ids, Optional<ColumnDateRange> stratificationBounds) {

		final List<Field<?>> additionalPartitioningFields = stratificationBounds.stream()
				.flatMap(columnDateRange -> columnDateRange.toFields().stream())
				.toList();

		return DSL.rowNumber()
				  .over(PartitioningUtil.partitionBy(ids, additionalPartitioningFields))
				  .as(SharedAliases.INDEX.getAlias());
	}

	/**
	 * Generates a condition to limit the resolution window count in a query.
	 * This method applies a check to ensure the series index does not exceed the maximum window count based on the given resolution and alignment.
	 */
	public Condition stopOnMaxResolutionWindowCount(ResolutionAndAlignment resolutionAndAlignment) {
		Field<Integer> seriesIndex = intSeriesField();
		return switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> DSL.noCondition();
			case YEARS -> windowCountForYearResolution(resolutionAndAlignment, seriesIndex);
			case QUARTERS -> windowCountForQuarterResolution(resolutionAndAlignment, seriesIndex);
			case DAYS -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
		};
	}

	private Field<Integer> calculateResolutionWindowForQuarterResolution(
			ResolutionAndAlignment resolutionAndAlignment,
			ColumnDateRange bounds,
			TranslatorDialect functionProvider
	) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> functionProvider.dateDistance(ChronoUnit.MONTHS, QUARTER_START, QUARTER_END)
											.divide(MONTHS_PER_QUARTER)
											.as(SharedAliases.QUARTER_ALIGNED_COUNT.getAlias());
			case DAY -> functionProvider.dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
										.plus(89)
										.divide(DAYS_PER_QUARTER)
										.as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private Field<Integer> calculateResolutionWindowForYearResolution(
			ResolutionAndAlignment resolutionAndAlignment,
			ColumnDateRange bounds,
			TranslatorDialect functionProvider
	) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> functionProvider.dateDistance(ChronoUnit.YEARS, YEAR_START, YEAR_END)
										 .as(SharedAliases.YEAR_ALIGNED_COUNT.getAlias());
			case QUARTER -> functionProvider.dateDistance(ChronoUnit.YEARS, QUARTER_START, YEAR_END_QUARTER_ALIGNED)
											.as(SharedAliases.QUARTER_ALIGNED_COUNT.getAlias());
			case DAY -> functionProvider.dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
										.plus(364)
										.divide(DAYS_PER_YEAR)
										.as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private ColumnDateRange createStratificationRangeForQuarterResolution(ResolutionAndAlignment resolutionAndAlignment) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> calcRange(QUARTER_START, Interval.QUARTER_INTERVAL);
			case DAY -> calcRange(INDEX_START, Interval.NINETY_DAYS_INTERVAL);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private ColumnDateRange createStratificationRangeForYearResolution(ResolutionAndAlignment resolutionAndAlignment) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> calcRange(YEAR_START, Interval.ONE_YEAR_INTERVAL);
			case QUARTER -> calcRange(QUARTER_START, Interval.ONE_YEAR_INTERVAL);
			case DAY -> calcRange(INDEX_START, Interval.YEAR_AS_DAYS_INTERVAL);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private static Condition windowCountForQuarterResolution(ResolutionAndAlignment resolutionAndAlignment, Field<Integer> seriesIndex) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> seriesIndex.lessOrEqual(QUARTER_ALIGNED_COUNT);
			case DAY -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private static Condition windowCountForYearResolution(ResolutionAndAlignment resolutionAndAlignment, Field<Integer> seriesIndex) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> seriesIndex.lessOrEqual(YEAR_ALIGNED_COUNT);
			case QUARTER -> seriesIndex.lessOrEqual(QUARTER_ALIGNED_COUNT);
			case DAY -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

}

package com.bakdata.conquery.sql.conversion.forms;

import static com.bakdata.conquery.sql.conversion.dialect.Interval.DAYS_PER_QUARTER;
import static com.bakdata.conquery.sql.conversion.dialect.Interval.DAYS_PER_YEAR;
import static com.bakdata.conquery.sql.conversion.dialect.Interval.MONTHS_PER_QUARTER;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.DAY_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.INDEX_SELECTOR;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.INDEX_START;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.QUARTER_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.QUARTER_END;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.QUARTER_START;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.YEAR_ALIGNED_COUNT;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.YEAR_END;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.YEAR_END_QUARTER_ALIGNED;
import static com.bakdata.conquery.sql.conversion.forms.FormConstants.YEAR_START;

import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.ConqueryConstants;
import com.bakdata.conquery.apiv1.forms.IndexPlacement;
import com.bakdata.conquery.apiv1.forms.export_form.ExportForm;
import com.bakdata.conquery.apiv1.query.TemporalSamplerFactory;
import com.bakdata.conquery.models.forms.util.CalendarUnit;
import com.bakdata.conquery.sql.conversion.SharedAliases;
import com.bakdata.conquery.sql.conversion.dialect.Interval;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.conversion.model.ColumnDateRange;
import com.bakdata.conquery.sql.conversion.model.PartitioningUtil;
import com.bakdata.conquery.sql.conversion.model.SqlIdColumns;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

public interface StratificationFunctions {

	/**
	 * The SQL functions used by the shared stratification logic.
	 */
	SqlFunctionProvider getFunctionProvider();

	default ColumnDateRange ofStartAndEnd(Field<Date> start, Field<Date> end) {
		return ColumnDateRange.of(start, end);
	}

	/**
	 * Extracts the lower bound from a date range.
	 */
	default Field<Date> lower(ColumnDateRange dateRange) {
		return dateRange.getStart();
	}

	/**
	 * Extracts the inclusive upper bound from a date range.
	 */
	default Field<Date> inclusiveUpper(ColumnDateRange dateRange) {
		return getFunctionProvider().addDays(exclusiveUpper(dateRange), DSL.inline(-1));
	}

	/**
	 * Extracts the exclusive upper bound from a date range.
	 */
	default Field<Date> exclusiveUpper(ColumnDateRange dateRange) {
		return dateRange.getEnd();
	}

	/**
	 * Calculates the start and end date based on a start date and interval.
	 */
	default ColumnDateRange calcRange(Field<Date> start, Interval interval) {
		return ofStartAndEnd(
				calcDate(start, interval, Offset.MINUS_ONE),
				calcDate(start, interval, Offset.NONE)
		);
	}

	/**
	 * Extracts the absolute index start date from the lower bound.
	 */
	default Field<Date> absoluteIndexStartDate(ColumnDateRange dateRange) {
		return lower(dateRange);
	}

	/**
	 * Determines the start of the year containing the lower bound.
	 */
	default Field<Date> lowerBoundYearStart(ColumnDateRange dateRange) {
		return jumpToYearStart(lower(dateRange));
	}

	/**
	 * Determines the exclusive end of the year containing the upper bound.
	 */
	Field<Date> upperBoundYearEnd(ColumnDateRange dateRange);

	/**
	 * Determines the upper year boundary aligned to the quarter of the lower bound.
	 */
	default Field<Date> upperBoundYearEndQuarterAligned(ColumnDateRange dateRange) {
		final Field<Date> yearStartOfUpperBound = jumpToYearStart(exclusiveUpper(dateRange));
		final Field<Integer> quartersInMonths = getQuartersInMonths(lower(dateRange), Offset.MINUS_ONE);
		final Field<Date> yearEndQuarterAligned = addMonths(yearStartOfUpperBound, quartersInMonths);

		return DSL.when(
					yearEndQuarterAligned.lessThan(exclusiveUpper(dateRange)),
					shiftByInterval(yearEndQuarterAligned, Interval.ONE_YEAR_INTERVAL, DSL.inline(1), Offset.NONE)
			)
			.otherwise(yearEndQuarterAligned);
	}

	/**
	 * Determines the start of the quarter containing the lower bound.
	 */
	default Field<Date> lowerBoundQuarterStart(ColumnDateRange dateRange) {
		return jumpToQuarterStart(lower(dateRange));
	}

	/**
	 * Calculates the start of the quarter containing the given date.
	 */
	default Field<Date> jumpToQuarterStart(Field<Date> date) {
		final Field<Date> yearStart = jumpToYearStart(date);
		final Field<Integer> quartersInMonths = getQuartersInMonths(date, Offset.MINUS_ONE);
		return addMonths(yearStart, quartersInMonths);
	}

	/**
	 * Determines the exclusive end of the quarter containing the upper bound.
	 */
	default Field<Date> upperBoundQuarterEnd(ColumnDateRange dateRange) {
		return jumpToNextQuarterStart(inclusiveUpper(dateRange));
	}

	/**
	 * Calculates the start of the quarter following the given date.
	 */
	default Field<Date> jumpToNextQuarterStart(Field<Date> date) {
		final Field<Date> yearStart = jumpToYearStart(date);
		final Field<Integer> quartersInMonths = getQuartersInMonths(date, Offset.NONE);
		return addMonths(yearStart, quartersInMonths);
	}

	Field<Date> jumpToYearStart(Field<Date> date);

	Field<Date> addYears(Field<Date> date, Field<Integer> amount);

	Field<Date> addMonths(Field<Date> date, Field<Integer> amount);

	/**
	 * The integer field generated by {@link #generateIntSeries(int, int)}.
	 */
	Field<Integer> intSeriesField();

	/**
	 * Generates a series of integers from the start value to the exclusive end value.
	 */
	Table<Record> generateIntSeries(int start, int end);

	/**
	 * Generates the date selected by the given temporal sampler.
	 */
	default Field<Date> indexSelectorField(TemporalSamplerFactory indexSelector, ColumnDateRange validityDate) {
		return switch (indexSelector) {
			case EARLIEST -> DSL.min(lower(validityDate));
			case LATEST -> DSL.max(inclusiveUpper(validityDate));
			case RANDOM -> {
				final Field<Integer> dateDistanceInDays = getFunctionProvider().dateDistance(ChronoUnit.DAYS, lower(validityDate), exclusiveUpper(validityDate));
				final Field<Double> randomAmountOfDays = DSL.function("RAND", Double.class).times(dateDistanceInDays);
				final Field<Integer> flooredAsInt = getFunctionProvider().castToInteger(DSL.floor(randomAmountOfDays));
				final Field<Date> randomDateInRange = getFunctionProvider().addDays(lower(validityDate), flooredAsInt);
				yield getFunctionProvider().random(randomDateInRange);
			}
		};
	}

	/**
	 * Shifts a start date by an interval multiplied by the offset-adjusted amount.
	 */
	default Field<Date> shiftByInterval(Field<Date> startDate, Interval interval, Field<Integer> amount, Offset offset) {
		final Field<Integer> multiplier = amount.plus(offset.getOffset());
		return switch (interval) {
			case ONE_YEAR_INTERVAL -> addYears(startDate, multiplier.times(Interval.ONE_YEAR_INTERVAL.getAmount()));
			case YEAR_AS_DAYS_INTERVAL -> getFunctionProvider().addDays(startDate, multiplier.times(Interval.YEAR_AS_DAYS_INTERVAL.getAmount()));
			case QUARTER_INTERVAL -> addMonths(startDate, multiplier.times(Interval.QUARTER_INTERVAL.getAmount()));
			case NINETY_DAYS_INTERVAL -> getFunctionProvider().addDays(startDate, multiplier.times(Interval.NINETY_DAYS_INTERVAL.getAmount()));
			case ONE_DAY_INTERVAL -> getFunctionProvider().addDays(startDate, multiplier.times(Interval.ONE_DAY_INTERVAL.getAmount()));
		};
	}

	/**
	 * Generates the positive and negative index start fields for the requested placement and time unit.
	 */
	default List<Field<Date>> indexStartFields(IndexPlacement indexPlacement, CalendarUnit timeUnit) {

		Field<Date> positiveStart;
		Field<Date> negativeStart;

		switch (timeUnit) {
			case QUARTERS -> {
				switch (indexPlacement) {
					case BEFORE -> {
						final Field<Date> nextQuarterStart = jumpToNextQuarterStart(INDEX_SELECTOR);
						positiveStart = nextQuarterStart;
						negativeStart = nextQuarterStart;
					}
					case AFTER -> {
						final Field<Date> quarterStart = jumpToQuarterStart(INDEX_SELECTOR);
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
						positiveStart = getFunctionProvider().addDays(INDEX_SELECTOR, DSL.inline(1));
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
	 * Calculates the number of required resolution windows.
	 */
	default Field<Integer> calculateResolutionWindowCount(ExportForm.ResolutionAndAlignment resolutionAndAlignment, ColumnDateRange bounds) {
		return switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> DSL.inline(1);
			case YEARS -> calculateResolutionWindowForYearResolution(resolutionAndAlignment, bounds);
			case QUARTERS -> calculateResolutionWindowForQuarterResolution(resolutionAndAlignment, bounds);
			case DAYS -> getFunctionProvider().dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
					.as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
		};
	}

	/**
	 * Creates the stratification range and restricts it to the given bounds.
	 */
	default ColumnDateRange createStratificationRange(ExportForm.ResolutionAndAlignment resolutionAndAlignment, ColumnDateRange bounds) {

		final ColumnDateRange stratificationRange = switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> bounds;
			case YEARS -> createStratificationRangeForYearResolution(resolutionAndAlignment);
			case QUARTERS -> createStratificationRangeForQuarterResolution(resolutionAndAlignment);
			case DAYS -> calcRange(INDEX_START, Interval.ONE_DAY_INTERVAL);
		};

		return getFunctionProvider().intersection(stratificationRange, bounds).as(bounds.getAlias());
	}

	/**
	 * Creates the resolution index field for {@link ConqueryConstants#CONTEXT_INDEX_INFO}.
	 */
	default Field<Integer> index(SqlIdColumns ids, Optional<ColumnDateRange> stratificationBounds) {

		final List<Field<?>> additionalPartitioningFields = stratificationBounds.stream()
				.flatMap(columnDateRange -> columnDateRange.toFields().stream())
				.toList();

		return DSL.rowNumber()
				  .over(PartitioningUtil.partitionBy(ids, additionalPartitioningFields))
				  .as(SharedAliases.INDEX.getAlias());
	}

	/**
	 * Limits the generated series to the maximum resolution window count.
	 */
	default Condition stopOnMaxResolutionWindowCount(ExportForm.ResolutionAndAlignment resolutionAndAlignment) {
		final Field<Integer> seriesIndex = intSeriesField();
		return switch (resolutionAndAlignment.getResolution()) {
			case COMPLETE -> DSL.noCondition();
			case YEARS -> windowCountForYearResolution(resolutionAndAlignment, seriesIndex);
			case QUARTERS -> windowCountForQuarterResolution(resolutionAndAlignment, seriesIndex);
			case DAYS -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
		};
	}

	private Field<Integer> calculateResolutionWindowForQuarterResolution(
			ExportForm.ResolutionAndAlignment resolutionAndAlignment,
			ColumnDateRange bounds
	) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> getFunctionProvider().dateDistance(ChronoUnit.MONTHS, QUARTER_START, QUARTER_END)
					.divide(MONTHS_PER_QUARTER)
					.as(SharedAliases.QUARTER_ALIGNED_COUNT.getAlias());
			case DAY -> getFunctionProvider().dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
					.plus(89)
					.divide(DAYS_PER_QUARTER)
					.as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private Field<Integer> calculateResolutionWindowForYearResolution(
			ExportForm.ResolutionAndAlignment resolutionAndAlignment,
			ColumnDateRange bounds
	) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> getFunctionProvider().dateDistance(ChronoUnit.YEARS, YEAR_START, YEAR_END)
					.as(SharedAliases.YEAR_ALIGNED_COUNT.getAlias());
			case QUARTER -> getFunctionProvider().dateDistance(ChronoUnit.YEARS, QUARTER_START, YEAR_END_QUARTER_ALIGNED)
					.as(SharedAliases.QUARTER_ALIGNED_COUNT.getAlias());
			case DAY -> getFunctionProvider().dateDistance(ChronoUnit.DAYS, lower(bounds), exclusiveUpper(bounds))
					.plus(364)
					.divide(DAYS_PER_YEAR)
					.as(SharedAliases.DAY_ALIGNED_COUNT.getAlias());
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private ColumnDateRange createStratificationRangeForQuarterResolution(ExportForm.ResolutionAndAlignment resolutionAndAlignment) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> calcRange(QUARTER_START, Interval.QUARTER_INTERVAL);
			case DAY -> calcRange(INDEX_START, Interval.NINETY_DAYS_INTERVAL);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private ColumnDateRange createStratificationRangeForYearResolution(ExportForm.ResolutionAndAlignment resolutionAndAlignment) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> calcRange(YEAR_START, Interval.ONE_YEAR_INTERVAL);
			case QUARTER -> calcRange(QUARTER_START, Interval.ONE_YEAR_INTERVAL);
			case DAY -> calcRange(INDEX_START, Interval.YEAR_AS_DAYS_INTERVAL);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private Field<Date> calcDate(Field<Date> start, Interval interval, Offset offset) {
		return shiftByInterval(start, interval, intSeriesField(), offset);
	}

	private Field<Integer> getQuartersInMonths(Field<Date> date, Offset offset) {
		final Field<String> quarterExpression = getFunctionProvider().yearQuarter(date);
		final Field<String> rightMostCharacter = DSL.function("RIGHT", String.class, quarterExpression, DSL.inline(1));
		final Field<Integer> amountOfQuarters = getFunctionProvider().castToInteger(rightMostCharacter).plus(offset.getOffset());
		return amountOfQuarters.times(MONTHS_PER_QUARTER);
	}

	private static Condition windowCountForQuarterResolution(ExportForm.ResolutionAndAlignment resolutionAndAlignment, Field<Integer> seriesIndex) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case QUARTER -> seriesIndex.lessOrEqual(QUARTER_ALIGNED_COUNT);
			case DAY -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}

	private static Condition windowCountForYearResolution(ExportForm.ResolutionAndAlignment resolutionAndAlignment, Field<Integer> seriesIndex) {
		return switch (resolutionAndAlignment.getAlignment()) {
			case YEAR -> seriesIndex.lessOrEqual(YEAR_ALIGNED_COUNT);
			case QUARTER -> seriesIndex.lessOrEqual(QUARTER_ALIGNED_COUNT);
			case DAY -> seriesIndex.lessOrEqual(DAY_ALIGNED_COUNT);
			default -> throw new CombinationNotSupportedException(resolutionAndAlignment);
		};
	}
}

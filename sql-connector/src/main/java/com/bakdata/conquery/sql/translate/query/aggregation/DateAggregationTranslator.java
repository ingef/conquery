package com.bakdata.conquery.sql.translate.query.aggregation;

import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.when;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.FieldExpressions;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.ir.select.SqlSelect;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.interval.AnsiSqlIntervalPacker;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingContext;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingCteStep;
import lombok.experimental.UtilityClass;
import org.jooq.Condition;
import org.jooq.Field;

/** Builds date aggregation and inversion query-step graphs from connector IR. */
@UtilityClass
public class DateAggregationTranslator {

	public static QueryStep aggregate(
			QueryStep joinedStep,
			List<SqlSelect> carryThroughSelects,
			DateAggregationDates dateAggregationDates,
			DateAggregationAction dateAggregationAction,
			TranslatorDialect translatorDialect,
			SqlNameGenerator nameGenerator
	) {
		return switch (dateAggregationAction) {
			case MERGE -> merge(joinedStep, carryThroughSelects, dateAggregationDates, translatorDialect, nameGenerator);
			case INTERSECT -> intersect(joinedStep, carryThroughSelects, dateAggregationDates);
			default -> throw new IllegalStateException("Unexpected date aggregation action: %s".formatted(dateAggregationAction));
		};
	}

	private static QueryStep merge(
			QueryStep joinedStep,
			List<SqlSelect> carryThroughSelects,
			DateAggregationDates dateAggregationDates,
			TranslatorDialect translatorDialect,
			SqlNameGenerator nameGenerator
	) {
		DateAggregationContext context = DateAggregationContext.builder()
				.carryThroughSelects(carryThroughSelects)
				.dateAggregationDates(dateAggregationDates)
				.dateAggregationTables(DateAggregationCteStep.createMergeTables(joinedStep, nameGenerator))
				.ids(joinedStep.getQualifiedSelects().getIds())
				.translatorDialect(translatorDialect)
				.build();

		QueryStep finalDateAggregationStep = convertSteps(joinedStep, List.of(new IntermediateTableCte(), new MergeCte()), context);
		Selects predecessorSelects = finalDateAggregationStep.getSelects();
		SqlTables intervalPackingTables = IntervalPackingCteStep.createTables(
				finalDateAggregationStep,
				translatorDialect,
				nameGenerator
		);
		IntervalPackingContext intervalPackingContext = IntervalPackingContext.builder()
				.ids(predecessorSelects.getIds())
				.daterange(predecessorSelects.getValidityDate().orElseThrow())
				.predecessor(Optional.of(finalDateAggregationStep))
				.carryThroughSelects(carryThroughSelects)
				.tables(intervalPackingTables)
				.build();

		return AnsiSqlIntervalPacker.aggregateAsValidityDate(intervalPackingContext);
	}

	private static QueryStep intersect(
			QueryStep joinedStep,
			List<SqlSelect> carryThroughSelects,
			DateAggregationDates dateAggregationDates
	) {
		Condition overlap = DateAggregationConditions.overlapCondition(dateAggregationDates);
		Field<Date> rangeStart = when(overlap, FieldExpressions.greatest(dateAggregationDates.allStarts()))
				.otherwise(inline(null, Date.class))
				.as(DateAggregationCte.RANGE_START);
		Field<Date> rangeEnd = when(overlap, FieldExpressions.least(dateAggregationDates.allEnds()))
				.otherwise(inline(null, Date.class))
				.as(DateAggregationCte.RANGE_END);
		ColumnDateRange validityDate = ColumnDateRange.of(rangeStart, rangeEnd).asValidityDateRange(joinedStep.getCteName());

		Selects selects = joinedStep.getSelects().toBuilder()
				.validityDate(Optional.of(validityDate))
				.clearSqlSelects()
				.sqlSelects(carryThroughSelects)
				.build();
		List<Condition> conditions = new ArrayList<>(joinedStep.getConditions());
		// Retain the former overlap/no-overlap union's filtering when the overlap predicate is UNKNOWN.
		conditions.add(overlap.or(overlap.not()));
		return joinedStep.toBuilder().selects(selects).conditions(conditions).build();
	}

	public static ColumnDateRange getAggregatedValidityDate(DateAggregationDates dateAggregationDates) {
		Field<Date> rangeStart = FieldExpressions.least(dateAggregationDates.allStarts());
		Field<Date> rangeEnd = FieldExpressions.greatest(dateAggregationDates.allEnds());

		return ColumnDateRange.of(
				rangeStart.as(DateAggregationCte.RANGE_START),
				rangeEnd.as(DateAggregationCte.RANGE_END)
		);
	}

	public static QueryStep invert(
			QueryStep baseStep,
			TranslatorDialect translatorDialect,
			SqlNameGenerator nameGenerator
	) {
		DateAggregationDates dateAggregationDates = DateAggregationDates.forSingleStep(baseStep);
		if (dateAggregationDates.dateAggregationImpossible()) {
			return baseStep;
		}

		Selects baseStepQualifiedSelects = baseStep.getQualifiedSelects();
		SqlTables dateAggregationTables = DateAggregationCteStep.createInvertTables(baseStep, nameGenerator);
		DateAggregationContext context = DateAggregationContext.builder()
				.carryThroughSelects(baseStepQualifiedSelects.getSqlSelects())
				.dateAggregationDates(dateAggregationDates)
				.dateAggregationTables(dateAggregationTables)
				.ids(baseStepQualifiedSelects.getIds())
				.translatorDialect(translatorDialect)
				.build();

		return convertSteps(baseStep, List.of(new RowNumberCte(), new InvertCte()), context);
	}

	private static QueryStep convertSteps(
			QueryStep baseStep,
			List<DateAggregationCte> dateAggregationCtes,
			DateAggregationContext context
	) {
		QueryStep finalDateAggregationStep = baseStep;
		for (DateAggregationCte step : dateAggregationCtes) {
			finalDateAggregationStep = step.convert(context, finalDateAggregationStep);
			context = context.withStep(step.getCteStep(), finalDateAggregationStep);
		}
		return finalDateAggregationStep;
	}
}

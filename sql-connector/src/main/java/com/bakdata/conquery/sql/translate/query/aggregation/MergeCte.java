package com.bakdata.conquery.sql.translate.query.aggregation;

import java.sql.Date;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.FieldExpressions;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Field;

class MergeCte extends DateAggregationCte {

	@Override
	protected QueryStep.QueryStepBuilder convertStep(DateAggregationContext noOverlapContext, String noOverlapTable) {

		String joinedTable = noOverlapContext.getDateAggregationTables().getRootTable();
		DateAggregationContext joinedContext = noOverlapContext.qualify(joinedTable);

		QueryStep overlapStep = createOverlapStep(joinedContext, joinedTable);
		List<QueryStep> noOverlapBranches = noOverlapContext.getDateAggregationDates()
																  .getValidityDates()
																  .stream()
																  .map(validityDate -> createNoOverlapBranch(validityDate, noOverlapContext, noOverlapTable))
																  .toList();

		// Only no_overlap is a QueryStep predecessor. It emits joined transitively, while the SELECT may safely reference both CTEs.
		return overlapStep.toBuilder()
						  .union(noOverlapBranches);
	}

	private static QueryStep createOverlapStep(DateAggregationContext context, String joinedTable) {

		List<Field<Date>> allStarts = context.getDateAggregationDates().allStarts();
		List<Field<Date>> allEnds = context.getDateAggregationDates().allEnds();

		ColumnDateRange overlapValidityDate = ColumnDateRange.of(
				FieldExpressions.least(allStarts).as(DateAggregationCte.RANGE_START),
				FieldExpressions.greatest(allEnds).as(DateAggregationCte.RANGE_END)
		).asValidityDateRange(joinedTable);

		Selects overlapSelects = Selects.builder()
										.ids(context.getIds())
										.validityDate(Optional.of(overlapValidityDate))
										.sqlSelects(context.getCarryThroughSelects())
										.build();

		return QueryStep.builder()
						.selects(overlapSelects)
						.fromTable(QueryStep.toTableLike(joinedTable))
						.conditions(List.of(DateAggregationConditions.overlapCondition(context.getDateAggregationDates())))
						.build();
	}

	private static QueryStep createNoOverlapBranch(
			ColumnDateRange validityDate,
			DateAggregationContext context,
			String noOverlapTable
	) {

		Field<Date> start = validityDate.getStart();
		ColumnDateRange selectedValidityDate = ColumnDateRange.of(
				start.as(DateAggregationCte.RANGE_START),
				validityDate.getEnd().as(DateAggregationCte.RANGE_END)
		);

		Selects selects = Selects.builder()
								 .ids(context.getIds())
								 .validityDate(Optional.of(selectedValidityDate))
								 .sqlSelects(context.getCarryThroughSelects())
								 .build();

		return QueryStep.builder()
						.selects(selects)
						.fromTable(QueryStep.toTableLike(noOverlapTable))
						.conditions(List.of(start.isNotNull()))
						.build();
	}

	@Override
	public DateAggregationCteStep getCteStep() {
		return DateAggregationCteStep.MERGE;
	}

}

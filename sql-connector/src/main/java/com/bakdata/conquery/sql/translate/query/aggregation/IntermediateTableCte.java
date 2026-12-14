
package com.bakdata.conquery.sql.translate.query.aggregation;

import java.util.List;

import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import org.jooq.Condition;

/**
 * Collects joined rows whose validity-date ranges do not overlap into the shared no_overlap CTE.
 * <p>
 * This intermediate step is only necessary for MERGE: {@link MergeCte} reads it once and emits each non-null input range in a separate
 * UNION ALL branch before interval packing. Overlapping rows are handled directly by {@link MergeCte}.
 * INTERSECT calculates its result in the joined step and therefore does not use this CTE.
 */
class IntermediateTableCte extends DateAggregationCte {

	@Override
	protected QueryStep.QueryStepBuilder convertStep(DateAggregationContext context, String predecessor) {

		final DateAggregationDates dateAggregationDates = context.getDateAggregationDates();
		final Selects selects = Selects.builder()
				.ids(context.getIds())
				.fields(dateAggregationDates.allStartsAndEnds())
				.fields(context.getCarryThroughSelects())
				.build();

		Condition intermediateTableCondition = DateAggregationConditions.overlapCondition(dateAggregationDates).not();

		return QueryStep.builder()
						.selects(selects)
						.fromTable(QueryStep.toTableLike(predecessor))
						.conditions(List.of(intermediateTableCondition));
	}

	@Override
	public DateAggregationCteStep getCteStep() {
		return DateAggregationCteStep.INTERMEDIATE_TABLE;
	}

}

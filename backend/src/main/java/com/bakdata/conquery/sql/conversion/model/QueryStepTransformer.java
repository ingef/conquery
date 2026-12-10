package com.bakdata.conquery.sql.conversion.model;

import java.util.List;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.conversion.dialect.DateRangeFunctions;
import lombok.RequiredArgsConstructor;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.impl.DSL;

/**
 * Transformer for translating the intermediate representation of {@link QueryStep} into the final SQL query.
 */
@RequiredArgsConstructor
public class QueryStepTransformer {

	private final DSLContext dslContext;

	/**
	 * Converts a given {@link QueryStep} into an executable SELECT statement.
	 */
	public Select<Record> toSelectQuery(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {

		final List<Field<?>> finalRepresentation = queryStep.getSelects().toFinalRepresentation(dateRangeFunctions, queryStep.isForTableExport());

		SelectConditionStep<Record> queryBase = this.dslContext.with(constructPredecessorCteList(queryStep, dateRangeFunctions))
				.select(finalRepresentation)
				.from(queryStep.getFromTables())
				.where(queryStep.getConditions());

		// grouping
		SelectHavingStep<Record> grouped = queryBase;
		if (queryStep.isGroupBy()) {
			grouped = queryBase.groupBy(queryStep.getGroupBy());
		}

		// union
		if (queryStep.isUnion()) {
			return union(queryStep, grouped, dateRangeFunctions);
		}

		return grouped;
	}

	private List<CommonTableExpression<Record>> constructPredecessorCteList(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {
		return predecessorCtes(queryStep, dateRangeFunctions)
				.toList();
	}

	private List<CommonTableExpression<Record>> toCteList(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {
		return Stream.concat(
				this.predecessorCtes(queryStep, dateRangeFunctions),
				Stream.of(toCte(queryStep, dateRangeFunctions))
		).toList();
	}

	private Stream<CommonTableExpression<Record>> predecessorCtes(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {
		return queryStep.getPredecessors().stream()
				.flatMap(predecessor -> toCteList(predecessor, dateRangeFunctions).stream());
	}

	private CommonTableExpression<Record> toCte(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {
		final Select<Record> selectStep = toSelectStep(queryStep, dateRangeFunctions);
		return DSL.name(queryStep.getCteName()).as(selectStep);
	}

	private Select<Record> toSelectStep(QueryStep queryStep, DateRangeFunctions dateRangeFunctions) {

		SelectSelectStep<Record> selectClause;

		final List<Field<?>> allSelects = queryStep.isForTableExport()
				? queryStep.getSelects().toFinalRepresentation(dateRangeFunctions, true)
				: queryStep.getSelects().all();

		if (queryStep.isSelectDistinct()) {
			selectClause = dslContext.selectDistinct(allSelects);
		} else {
			selectClause = dslContext.select(allSelects);
		}

		Select<Record> selectStep = selectClause.from(queryStep.getFromTables()).where(queryStep.getConditions());

		if (queryStep.isGroupBy()) {
			selectStep = ((SelectConditionStep<Record>) selectStep).groupBy(queryStep.getGroupBy());
		}

		if (queryStep.isUnion()) {
			selectStep = union(queryStep, selectStep, dateRangeFunctions);
		}

		return selectStep;
	}

	private Select<Record> union(QueryStep queryStep, Select<Record> base, DateRangeFunctions dateRangeFunctions) {
		for (QueryStep unionStep : queryStep.getUnion()) {
			Select<Record> selectStep =
					queryStep.isForTableExport() ?
							// TODO this feels like a leaked abstraction, but i am not able to find the proper injection layer at the moment.
							toSelectQuery(unionStep, dateRangeFunctions) :
							toSelectStep(unionStep, dateRangeFunctions);

			if (queryStep.isUnionAll()) {
				base = base.unionAll(selectStep);
			} else {
				base = base.union(selectStep);
			}
		}
		return base;
	}

}

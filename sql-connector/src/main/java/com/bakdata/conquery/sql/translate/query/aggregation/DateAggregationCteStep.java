package com.bakdata.conquery.sql.translate.query.aggregation;

import java.util.Map;
import java.util.Set;

import com.bakdata.conquery.sql.translate.ir.CteStep;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
enum DateAggregationCteStep implements CteStep {

	// merge
	INTERMEDIATE_TABLE("no_overlap", null),
	MERGE("merge", INTERMEDIATE_TABLE),

	// invert
	ROW_NUMBER("row_numbers", null),
	INVERT("inverted_dates", ROW_NUMBER);

	private static final Set<DateAggregationCteStep> MERGE_STEPS = Set.of(INTERMEDIATE_TABLE, MERGE);
	private static final Set<DateAggregationCteStep> INVERT_STEPS = Set.of(ROW_NUMBER, INVERT);

	private final String suffix;
	private final CteStep predecessor;

	public static SqlTables createMergeTables(QueryStep joinedTable, SqlNameGenerator nameGenerator) {
		return createTables(MERGE_STEPS, joinedTable, nameGenerator);
	}

	public static SqlTables createInvertTables(QueryStep joinedTable, SqlNameGenerator nameGenerator) {
		return createTables(INVERT_STEPS, joinedTable, nameGenerator);
	}

	private static SqlTables createTables(Set<? extends CteStep> requiredSteps, QueryStep joinedTable, SqlNameGenerator nameGenerator) {
		Map<CteStep, String> cteNameMap = CteStep.createCteNameMap(requiredSteps, joinedTable.getCteName(), nameGenerator::cteStepName);
		Map<CteStep, CteStep> predecessorMap = CteStep.getDefaultPredecessorMap(requiredSteps);
		return new SqlTables(joinedTable.getCteName(), cteNameMap, predecessorMap);
	}


}

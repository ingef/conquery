package com.bakdata.conquery.sql.translate.query.concept;

import java.util.List;

import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import lombok.NonNull;
import org.jooq.Field;

/** Fully SQL-resolved input needed to compile one connector's concept CTE pipeline. */
public record ConnectorCtePipelineInput(
		@NonNull SqlTables tables,
		@NonNull PreprocessingCteInput preprocessing,
		List<Field<?>> eventDateSelects,
		List<QueryStep> additionalPredecessors,
		boolean withIntervalPacking
) {

	public ConnectorCtePipelineInput {
		eventDateSelects = List.copyOf(eventDateSelects);
		additionalPredecessors = List.copyOf(additionalPredecessors);
	}
}

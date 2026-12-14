package com.bakdata.conquery.sql.conversion;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.sql.conversion.model.ModelMapper;
import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.FlagsAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import lombok.experimental.UtilityClass;

/** Maps aggregation inputs shared by backend selects and filters. */
@UtilityClass
class ResolvedAggregationAdapter {

	static CountAggregation count(
			Column column,
			boolean distinct,
			List<ColumnId> distinctBy
	) {
		final ResolvedColumn resolved = ModelMapper.map(column);
		if (!distinct) {
			return new CountAggregation(resolved, List.of());
		}
		final List<ResolvedColumn> resolvedDistinctBy = columns(distinctBy);
		return new CountAggregation(resolved, resolvedDistinctBy.isEmpty() ? List.of(resolved) : resolvedDistinctBy);
	}

	static SumAggregation sum(
			Column column,
			ColumnId subtract,
			List<ColumnId> distinctBy
	) {
		return new SumAggregation(ModelMapper.map(column),
				Optional.ofNullable(subtract).map(id -> ModelMapper.map(id.resolve())), columns(distinctBy));
	}

	static FlagsAggregation flags(Map<String, ColumnId> flags) {
		final Map<String, ResolvedColumn> resolved = new LinkedHashMap<>();
		flags.forEach((name, column) -> resolved.put(name, ModelMapper.map(column.resolve())));
		return new FlagsAggregation(resolved);
	}

	private static List<ResolvedColumn> columns(List<ColumnId> columns) {
		return Optional.ofNullable(columns).orElseGet(List::of).stream()
				.map(id -> ModelMapper.map(id.resolve())).toList();
	}
}

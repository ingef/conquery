package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.util.List;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.select.ExtractingSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SingleColumnSqlSelect;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

final class CountAggregationConverter {

	static CommonAggregationSelect<Integer> convert(
			CountAggregation aggregation,
			AggregationConversionContext context
	) {
		ExtractingSqlSelect<Object> countSelect = rootSelect(aggregation.column(), context);
		List<ExtractingSqlSelect<Object>> distinctSelects = aggregation.distinctBy().stream()
				.map(column -> rootSelect(column, context))
				.toList();
		List<SingleColumnSqlSelect> rootSelects = Stream.concat(Stream.of(countSelect), distinctSelects.stream())
				.distinct()
				.map(SingleColumnSqlSelect.class::cast)
				.toList();

		String aggregationSource = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		String[] requiredColumns = rootSelects.stream()
				.flatMap(select -> select.requiredColumns().stream())
				.distinct()
				.toArray(String[]::new);
		if (distinctSelects.isEmpty()) {
			final FieldWrapper<Integer> groupedCount = new FieldWrapper<>(
					DSL.nullif(DSL.count(countSelect.qualify(aggregationSource).select()), 0).as(context.alias()),
					requiredColumns);
			return CommonAggregationSelect.<Integer>builder()
					.rootSelects(rootSelects)
					.groupBy(groupedCount)
					.build();
		}

		final FieldWrapper<Integer> rowNumber = PartitioningUtil.rowNumber(
				context.preprocessingIds(),
				Stream.concat(context.stratificationFields(), distinctSelects.stream().map(ExtractingSqlSelect::select)).toList(),
				context.nameGenerator().intermediateColumnName(context.alias(), "row-number")
		);
		final Condition anyKeyPresent = distinctSelects.stream()
				.map(select -> select.qualify(aggregationSource).select().isNotNull())
				.reduce(Condition::or)
				.orElseThrow();
		final Condition firstWithKey = rowNumber.qualify(aggregationSource).select().eq(DSL.inline(1)).and(anyKeyPresent);
		final Field<?> countValue = DSL.when(firstWithKey, countSelect.qualify(aggregationSource).select());
		final FieldWrapper<Integer> groupedCount = new FieldWrapper<>(
				DSL.nullif(DSL.count(countValue), 0).as(context.alias()));

		return CommonAggregationSelect.<Integer>builder()
				.rootSelects(Stream.concat(rootSelects.stream(), Stream.of(rowNumber)).toList())
				.groupBy(groupedCount)
				.build();
	}

	private static ExtractingSqlSelect<Object> rootSelect(
			ResolvedColumn column,
			AggregationConversionContext context
	) {
		return SchemaSql.select(context.tables().getRootTable(), column, Object.class);
	}
}

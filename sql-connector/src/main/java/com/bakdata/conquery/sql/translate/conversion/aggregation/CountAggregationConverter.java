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
		final ExtractingSqlSelect<Object> countSelect = rootSelect(aggregation.column(), context);
		final String aggregationSource = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		final Field<Object> countValue = countSelect.qualify(aggregationSource).select();
		final List<ResolvedColumn> distinctBy = aggregation.distinctBy();
		final boolean distinctOnCountedColumn = distinctBy.size() == 1 && distinctBy.getFirst().equals(aggregation.column());
		if (distinctBy.isEmpty() || distinctOnCountedColumn) {
			final Field<Integer> count = distinctOnCountedColumn ? context.dialect().countDistinct(countValue) : DSL.count(countValue);
			final FieldWrapper<Integer> groupedCount = new FieldWrapper<>(
					DSL.nullif(count, 0).as(context.alias()), countSelect.column());
			return CommonAggregationSelect.<Integer>builder()
					.rootSelect(countSelect)
					.groupBy(groupedCount)
					.build();
		}

		final List<ExtractingSqlSelect<Object>> distinctSelects = distinctBy.stream()
				.map(column -> rootSelect(column, context))
				.toList();
		final List<SingleColumnSqlSelect> rootSelects = Stream.concat(Stream.of(countSelect), distinctSelects.stream())
				.distinct()
				.map(SingleColumnSqlSelect.class::cast)
				.toList();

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
		final Field<?> firstValue = DSL.when(firstWithKey, countValue);
		final FieldWrapper<Integer> groupedCount = new FieldWrapper<>(
				DSL.nullif(DSL.count(firstValue), 0).as(context.alias()));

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

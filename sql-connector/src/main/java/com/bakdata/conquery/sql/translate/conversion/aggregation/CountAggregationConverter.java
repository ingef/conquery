package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.util.List;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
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
		final Field<Object> countSelect = rootSelect(aggregation.column(), context);
		final String aggregationSource = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		final Field<Object> countValue = QualifyingUtil.qualify(countSelect, aggregationSource);
		final List<ResolvedColumn> distinctBy = aggregation.distinctBy();
		final boolean distinctOnCountedColumn = distinctBy.size() == 1 && distinctBy.getFirst().equals(aggregation.column());
		if (distinctBy.isEmpty() || distinctOnCountedColumn) {
			final Field<Integer> count = distinctOnCountedColumn ? context.dialect().countDistinct(countValue) : DSL.count(countValue);
			final Field<Integer> groupedCount = DSL.nullif(count, 0).as(context.alias());
			return CommonAggregationSelect.<Integer>builder()
					.rootSelect(countSelect)
					.groupBy(groupedCount)
					.build();
		}

		final List<Field<Object>> distinctSelects = distinctBy.stream()
				.map(column -> rootSelect(column, context))
				.toList();
		final List<Field<Object>> rootSelects = Stream.concat(Stream.of(countSelect), distinctSelects.stream())
				.distinct()
				.toList();

		final Field<Integer> rowNumber = PartitioningUtil.rowNumber(
				context.preprocessingIds(),
				Stream.concat(context.stratificationFields(), distinctSelects.stream()).toList(),
				context.nameGenerator().intermediateColumnName(context.alias(), "row-number")
		);
		final Condition anyKeyPresent = distinctSelects.stream()
				.map(select -> QualifyingUtil.qualify(select, aggregationSource).isNotNull())
				.reduce(Condition::or)
				.orElseThrow();
		final Condition firstWithKey = QualifyingUtil.qualify(rowNumber, aggregationSource).eq(DSL.inline(1)).and(anyKeyPresent);
		final Field<?> firstValue = DSL.when(firstWithKey, countValue);
		final Field<Integer> groupedCount = DSL.nullif(DSL.count(firstValue), 0).as(context.alias());

		return CommonAggregationSelect.<Integer>builder()
				.rootSelects(Stream.concat(rootSelects.stream(), Stream.of(rowNumber)).toList())
				.groupBy(groupedCount)
				.build();
	}

	private static Field<Object> rootSelect(
			ResolvedColumn column,
			AggregationConversionContext context
	) {
		return SchemaSql.field(context.tables().getRootTable(), column, Object.class);
	}
}

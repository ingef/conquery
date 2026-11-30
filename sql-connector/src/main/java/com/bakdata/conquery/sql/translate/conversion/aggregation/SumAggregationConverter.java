package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.select.ExtractingSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SingleColumnSqlSelect;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import lombok.experimental.UtilityClass;
import org.jooq.Field;
import org.jooq.impl.DSL;

/** Builds sums, with a preprocessing window for distinct-by aggregation. */
@UtilityClass
final class SumAggregationConverter {

	static CommonAggregationSelect<BigDecimal> convert(SumAggregation aggregation, AggregationConversionContext context) {
		String root = context.tables().getRootTable();
		String source = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		List<SingleColumnSqlSelect> roots = new ArrayList<>();
		roots.add(new ExtractingSqlSelect<>(root, aggregation.column().physicalName(), numberClass(aggregation.column())));
		// The existing distinct-sum path ignores subtraction.
		if (aggregation.distinctBy().isEmpty()) {
			aggregation.subtractColumn().ifPresent(column -> roots.add(new ExtractingSqlSelect<>(root, column.physicalName(), numberClass(column))));
		}
		aggregation.distinctBy().forEach(column -> roots.add(new ExtractingSqlSelect<>(root, column.physicalName(), Object.class)));
		// Distinct keys may also be the sum/subtract columns; project each physical column only once.
		List<SingleColumnSqlSelect> rootSelects = new ArrayList<>();
		for (SingleColumnSqlSelect select : roots) {
			if (rootSelects.stream().noneMatch(existing -> existing.select().getName().equals(select.select().getName()))) {
				rootSelects.add(select);
			}
		}

		if (aggregation.distinctBy().isEmpty()) {
			return CommonAggregationSelect.<BigDecimal>builder()
					.rootSelects(rootSelects)
					.groupBy(new FieldWrapper<>(DSL.sum(value(aggregation, source)).as(context.alias()),
							rootSelects.stream().map(select -> select.select().getName()).toArray(String[]::new)))
					.build();
		}

		final FieldWrapper<Integer> rowNumber = PartitioningUtil.rowNumber(
				context.preprocessingIds(),
				Stream.concat(context.stratificationFields(), aggregation.distinctBy().stream()
						.map(column -> DSL.field(DSL.name(root, column.physicalName())))).toList(),
				context.nameGenerator().intermediateColumnName(context.alias(), "row-number")
		);
		rootSelects.add(rowNumber);
		final Field<? extends Number> value = DSL.coalesce(field(aggregation.column(), source), DSL.inline(0));
		final Field<? extends Number> firstValue = DSL.when(rowNumber.qualify(source).select().eq(DSL.inline(1)), value);
		return CommonAggregationSelect.<BigDecimal>builder()
				.rootSelects(rootSelects)
				.groupBy(new FieldWrapper<>(DSL.sum(firstValue).as(context.alias())))
				.build();
	}

	private static Field<? extends Number> value(SumAggregation aggregation, String source) {
		Field<? extends Number> value = field(aggregation.column(), source);
		if (aggregation.subtractColumn().isEmpty()) {
			return value;
		}
		Field<? extends Number> subtract = field(aggregation.subtractColumn().orElseThrow(), source);
		// Preserve missing values when both inputs are null, but treat a single missing operand as zero.
		Field<? extends Number> zeroIfAnyNonNull = DSL.coalesce(value.multiply(0), subtract.multiply(0));
		return DSL.coalesce(value, zeroIfAnyNonNull).minus(DSL.coalesce(subtract, zeroIfAnyNonNull));
	}

	private static Field<? extends Number> field(ResolvedColumn column, String source) {
		return DSL.field(DSL.name(source, column.physicalName()), numberClass(column));
	}

	private static Class<? extends Number> numberClass(ResolvedColumn column) {
		return switch (column.type()) {
			case INTEGER -> Integer.class;
			case REAL, DECIMAL -> Double.class;
			case MONEY -> BigDecimal.class;
			default -> throw new IllegalArgumentException("Not a numeric column: " + column.type());
		};
	}
}

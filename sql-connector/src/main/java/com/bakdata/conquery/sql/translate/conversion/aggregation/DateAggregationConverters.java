package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.model.operation.aggregation.CountQuartersAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.DurationSumAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.QuartersInYearAggregation;
import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.ir.select.ExtractingSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SingleColumnSqlSelect;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingSelectPreparation;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingSelectTranslator;
import lombok.experimental.UtilityClass;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

/** Date aggregations retain the legacy quarter-count and interval-packing semantics. */
@UtilityClass
final class DateAggregationConverters {

	static CommonAggregationSelect<?> countQuarters(CountQuartersAggregation aggregation, AggregationConversionContext context) {
		TranslatorDialect dialect = context.dialect();
		String source = context.tables().getPredecessor(ConceptCteStep.AGGREGATION_SELECT);
		if (aggregation.dates() instanceof DateColumns.Single single) {
			final ExtractingSqlSelect<Date> root = SchemaSql.select(context.tables().getRootTable(), single.column(), Date.class);
			Field<Integer> count = DSL.nullif(DSL.countDistinct(dialect.yearQuarter(root.qualify(source).select())), 0);
			return CommonAggregationSelect.<Integer>builder()
					.rootSelect(root)
					.groupBy(new FieldWrapper<>(count.as(context.alias()), single.column().physicalName()))
					.build();
		}

		ColumnDateRange inclusiveDates = inclusiveDates(aggregation.dates(), context);
		Field<Date> firstQuarter = dialect.quarterStart(inclusiveDates.getStart());
		Field<Date> afterLastQuarter = dialect.nextQuarterStart(inclusiveDates.getEnd());
		Field<Integer> quarters = dialect.dateDistance(ChronoUnit.MONTHS, firstQuarter, afterLastQuarter).divide(3);
		FieldWrapper<Integer> root = new FieldWrapper<>(quarters.as(context.alias()), requiredColumns(aggregation.dates()));
		// Deliberately preserve the legacy sum of quarters per event, including overlapping events.
		Field<BigDecimal> count = DSL.nullif(DSL.sum(root.qualify(source).select()), BigDecimal.ZERO);
		return CommonAggregationSelect.<BigDecimal>builder()
				.rootSelect(root)
				.groupBy(new FieldWrapper<>(count.as(context.alias()), context.alias()))
				.build();
	}

	static CommonAggregationSelect<BigDecimal> durationSum(DurationSumAggregation aggregation, AggregationConversionContext context) {
		final TranslatorDialect dialect = context.dialect();
		final ColumnDateRange dates = dateRange(aggregation.dates(), context).as(context.alias());
		final String source = context.tables().getPredecessor(ConceptCteStep.AGGREGATION_SELECT);
		final String[] requiredColumns = requiredColumns(aggregation.dates());
		final List<SingleColumnSqlSelect> roots = new ArrayList<>();
		dates.toFields().forEach(field -> roots.add(new FieldWrapper<>(field, requiredColumns)));
		final List<Condition> inputConditions = new ArrayList<>();

		if (!aggregation.distinctBy().isEmpty()) {
			// Deduplicate events before their intervals can be merged by the packer.
			final List<ExtractingSqlSelect<Object>> distinctKeys = aggregation.distinctBy().stream()
					.map(column -> SchemaSql.select(context.tables().getRootTable(), column, Object.class))
					.toList();
			roots.addAll(distinctKeys);
			final FieldWrapper<Integer> rowNumber = PartitioningUtil.rowNumber(
					context.preprocessingIds(),
					Stream.concat(context.stratificationFields(), distinctKeys.stream().map(ExtractingSqlSelect::select)).toList(),
					context.nameGenerator().intermediateColumnName(context.alias(), "row-number")
			);
			roots.add(rowNumber);
			final Condition anyKeyPresent = DSL.or(distinctKeys.stream()
					.map(key -> key.qualify(source).select().isNotNull())
					.toList());
			inputConditions.add(rowNumber.qualify(source).select().eq(DSL.inline(1)).and(anyKeyPresent));
		}

		final IntervalPackingSelectPreparation preparation = IntervalPackingSelectTranslator.prepareArbitrarySelect(
				context.alias(),
				source,
				context.ids(),
				dates,
				inputConditions,
				dialect,
				context.nameGenerator()
		);
		ColumnDateRange packed = preparation.dateRange();
		Field<Integer> days = dialect.dateDistance(ChronoUnit.DAYS, packed.getStart(), packed.getEnd());
		FieldWrapper<BigDecimal> sum = new FieldWrapper<>(DSL.sum(
				DSL.when(packed.getStart().eq(dialect.minimumDate()).or(packed.getEnd().eq(dialect.maximumDate())), DSL.inline(null, Integer.class))
						.otherwise(days)
		).as(context.alias()));
		QueryStep predecessor = IntervalPackingSelectTranslator.translateArbitrarySelect(
				preparation.predecessor(), packed, sum, preparation.tables(), dialect
		);
		return CommonAggregationSelect.<BigDecimal>builder()
				.rootSelects(roots)
				.groupBy(sum)
				.additionalPredecessor(predecessor)
				.build();
	}

	static CommonAggregationSelect<Integer> quartersInYear(
			QuartersInYearAggregation aggregation,
			AggregationConversionContext context
	) {
		final Field<Date> date = dateField(aggregation.column(), context);
		final List<Field<?>> partitionFields = Stream.concat(
				context.stratificationFields(),
				Stream.of(context.dialect().year(date))
		).toList();
		final Field<Integer> rank = DSL.denseRank()
				.over(PartitioningUtil.partitionBy(context.preprocessingIds(), partitionFields)
						.orderBy(context.dialect().yearQuarter(date)));
		final FieldWrapper<Integer> quarterRank = new FieldWrapper<>(
				DSL.when(date.isNotNull(), rank).as(context.nameGenerator().intermediateColumnName(context.alias(), "quarter-rank")),
				aggregation.column().physicalName()
		);
		final String source = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		final FieldWrapper<Integer> maximum = new FieldWrapper<>(
				DSL.max(quarterRank.qualify(source).select()).as(context.alias())
		);
		return CommonAggregationSelect.<Integer>builder()
				.rootSelect(quarterRank)
				.groupBy(maximum)
				.build();
	}

	static ColumnDateRange dateRange(DateColumns dates, AggregationConversionContext context) {
		if (dates instanceof DateColumns.Single single && single.column().type() == MajorTypeId.DATE_RANGE) {
			return context.dialect().dateRangeColumn(SchemaSql.field(context.tables().getRootTable(), single.column(), Object.class));
		}
		ColumnDateRange inclusive = inclusiveDates(dates, context);
		return context.dialect().dateRange(inclusive.getStart(), inclusive.getEnd());
	}

	private static ColumnDateRange inclusiveDates(DateColumns dates, AggregationConversionContext context) {
		return switch (dates) {
			case DateColumns.Pair pair -> ColumnDateRange.of(dateField(pair.start(), context), dateField(pair.end(), context));
			case DateColumns.Single single -> {
				if (single.column().type() == MajorTypeId.DATE_RANGE) {
					ColumnDateRange range = dateRange(dates, context);
					yield ColumnDateRange.of(range.getStart(), context.dialect().addDays(range.getEnd(), DSL.inline(-1)));
				}
				Field<Date> date = dateField(single.column(), context);
				yield ColumnDateRange.of(date, date);
			}
		};
	}

	private static Field<Date> dateField(ResolvedColumn column, AggregationConversionContext context) {
		return SchemaSql.field(context.tables().getRootTable(), column, Date.class);
	}

	private static String[] requiredColumns(DateColumns dates) {
		return dates.columns().stream().map(ResolvedColumn::physicalName).distinct().toArray(String[]::new);
	}
}

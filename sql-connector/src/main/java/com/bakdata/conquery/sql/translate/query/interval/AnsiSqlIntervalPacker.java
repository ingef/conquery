package com.bakdata.conquery.sql.translate.query.interval;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SqlSelect;
import lombok.experimental.UtilityClass;
import org.jooq.Field;
import org.jooq.impl.DSL;

@UtilityClass
public class AnsiSqlIntervalPacker {

	private static final String PREVIOUS_END_FIELD_NAME = "previous_end";
	private static final String RANGE_INDEX_FIELD_NAME = "range_index";

	public static QueryStep aggregateAsValidityDate(IntervalPackingContext context) {
		return aggregateDate(context, AggregationMode.VALIDITY_DATE);
	}

	public static QueryStep aggregateAsArbitrarySelect(IntervalPackingContext context) {
		return aggregateDate(context, AggregationMode.ARBITRARY_SELECT);
	}

	private static QueryStep aggregateDate(IntervalPackingContext context, AggregationMode aggregationMode) {
		QueryStep previousEndStep = createPreviousEndStep(context, aggregationMode);
		QueryStep rangeIndexStep = createRangeIndexStep(previousEndStep, context, aggregationMode);
		QueryStep intervalCompleteStep = createIntervalCompleteStep(rangeIndexStep, context, aggregationMode);
		return intervalCompleteStep;
	}

	private static QueryStep createPreviousEndStep(IntervalPackingContext context, AggregationMode aggregationMode) {

		String sourceTableName = context.getTables().getPredecessor(IntervalPackingCteStep.PREVIOUS_END);
		SqlIdColumns ids = context.getIds().qualify(sourceTableName);
		ColumnDateRange daterange = context.getDaterange().qualify(sourceTableName);

		Field<Date> previousEnd = DSL.max(daterange.getEnd())
									 .over(PartitioningUtil.partitionBy(ids)
											  .orderBy(daterange.getStart(), daterange.getEnd())
											  .rowsBetweenUnboundedPreceding()
											  .andPreceding(1))
									 .as(PREVIOUS_END_FIELD_NAME);

		List<SqlSelect> qualifiedSelects = new ArrayList<>(QualifyingUtil.qualify(context.getCarryThroughSelects(), sourceTableName));
		qualifiedSelects.add(new FieldWrapper<>(previousEnd, daterange.getStart().getName(), daterange.getEnd().getName()));

		Selects previousEndSelects = buildSelects(ids, daterange, qualifiedSelects, aggregationMode);

		return QueryStep.builder()
						.cteName(context.getTables().cteName(IntervalPackingCteStep.PREVIOUS_END))
						.selects(previousEndSelects)
						.fromTable(QueryStep.toTableLike(sourceTableName))
						.conditions(context.getInputConditions())
						.predecessors(context.getPredecessor().stream().toList())
						.build();
	}

	private static QueryStep createRangeIndexStep(QueryStep previousEndStep, IntervalPackingContext context, AggregationMode aggregationMode) {

		String previousEndCteName = previousEndStep.getCteName();
		Selects previousEndSelects = previousEndStep.getQualifiedSelects();
		SqlIdColumns ids = previousEndSelects.getIds();
		ColumnDateRange daterange = context.getDaterange().qualify(previousEndCteName);
		Field<Date> previousEnd = DSL.field(DSL.name(previousEndCteName, PREVIOUS_END_FIELD_NAME), Date.class);

		Field<BigDecimal> rangeIndex =
				DSL.sum(
						   DSL.when(daterange.getStart().greaterThan(previousEnd), DSL.inline(1))
							  .otherwise(DSL.inline(null, Integer.class)))
				   .over(PartitioningUtil.partitionBy(ids)
							.orderBy(daterange.getStart(), daterange.getEnd())
							.rowsUnboundedPreceding())
				   .as(RANGE_INDEX_FIELD_NAME);

		List<SqlSelect> qualifiedSelects = new ArrayList<>(QualifyingUtil.qualify(context.getCarryThroughSelects(), previousEndCteName));
		qualifiedSelects.add(new FieldWrapper<>(rangeIndex));

		Selects rangeIndexSelects = buildSelects(ids, daterange, qualifiedSelects, aggregationMode);

		return QueryStep.builder()
						.cteName(context.getTables().cteName(IntervalPackingCteStep.RANGE_INDEX))
						.selects(rangeIndexSelects)
						.fromTable(QueryStep.toTableLike(previousEndCteName))
						.predecessors(List.of(previousEndStep))
						.build();
	}

	private static QueryStep createIntervalCompleteStep(QueryStep rangeIndexStep, IntervalPackingContext context, AggregationMode aggregationMode) {

		String rangeIndexCteName = rangeIndexStep.getCteName();
		Selects rangeIndexSelects = rangeIndexStep.getQualifiedSelects();
		SqlIdColumns ids = rangeIndexSelects.getIds();
		ColumnDateRange daterange = context.getDaterange().qualify(rangeIndexCteName);

		Field<Date> rangeStart = DSL.min(daterange.getStart()).as(daterange.getStart().getName());
		Field<Date> rangeEnd = DSL.max(daterange.getEnd()).as(daterange.getEnd().getName());
		ColumnDateRange minMax = ColumnDateRange.of(rangeStart, rangeEnd);
		Field<BigDecimal> rangeIndex = DSL.field(DSL.name(rangeIndexCteName, RANGE_INDEX_FIELD_NAME), BigDecimal.class);

		List<SqlSelect> qualifiedSelects = QualifyingUtil.qualify(context.getCarryThroughSelects(), rangeIndexCteName);
		Selects intervalCompleteSelects = buildSelects(ids, minMax, qualifiedSelects, aggregationMode);

		// we group range start and end by range index
		List<Field<?>> groupBySelects = new ArrayList<>();
		groupBySelects.addAll(ids.toFields());
		groupBySelects.add(rangeIndex);
		qualifiedSelects.stream().flatMap(sqlSelect -> sqlSelect.toFields().stream()).forEach(groupBySelects::add);

		return QueryStep.builder()
						.cteName(context.getTables().cteName(IntervalPackingCteStep.INTERVAL_COMPLETE))
						.selects(intervalCompleteSelects)
						.fromTable(QueryStep.toTableLike(rangeIndexCteName))
						.predecessors(List.of(rangeIndexStep))
						.groupBy(groupBySelects)
						.build();
	}

	private static Selects buildSelects(
			SqlIdColumns ids,
			ColumnDateRange daterange,
			List<SqlSelect> carryThroughSelects,
			AggregationMode aggregationMode
	) {
		Selects.SelectsBuilder builder = Selects.builder()
												.ids(ids);
		switch (aggregationMode) {
			case VALIDITY_DATE -> builder.validityDate(Optional.of(daterange));
			case ARBITRARY_SELECT -> builder.sqlSelect(daterange);
		}

		return builder.sqlSelects(carryThroughSelects).build();
	}

}

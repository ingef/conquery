package com.bakdata.conquery.sql.translate.conversion.select;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.translate.conversion.ConversionDispatcher;
import com.bakdata.conquery.sql.translate.conversion.Converter;
import com.bakdata.conquery.sql.translate.conversion.aggregation.AggregationConversionContext;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ConnectorAggregationPlan;
import com.bakdata.conquery.sql.translate.conversion.aggregation.DaterangeSelectUtil;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ResolvedAggregationConverter;
import com.bakdata.conquery.sql.translate.ir.select.AliasedColumnSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.ExistsSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.ExtractingSqlSelect;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SingleColumnSqlSelect;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Field;

/** Dispatches resolved output operations to their SQL helpers. */
public final class ResolvedSelectConverter {

	private final ConversionDispatcher<ResolvedSelect, ConnectorSqlSelects, SelectConversionContext> dispatcher;

	public ResolvedSelectConverter() {
		this(List.of());
	}

	public ResolvedSelectConverter(List<? extends Converter<? extends ResolvedSelect, ConnectorSqlSelects, SelectConversionContext>> extensions) {
		List<Converter<? extends ResolvedSelect, ConnectorSqlSelects, SelectConversionContext>> converters = new ArrayList<>(List.of(
				converter(BuiltInSelects.Values.class, ResolvedSelectConverter::values),
				converter(BuiltInSelects.ConceptValues.class, new ConceptColumnSelectConverter()::connectorSelect),
				converter(BuiltInSelects.DateUnion.class, (select, context) -> DaterangeSelectUtil.createForSelect(select.dates(),
						(dates, alias, dialect) -> new FieldWrapper<>(dialect.aggregateDateRanges(dates.getStart(), dates.getEnd()).as(alias)), context)),
				converter(BuiltInSelects.DateDistance.class, DateDistanceSqlAggregator::connectorSelect),
				converter(BuiltInSelects.EventDateUnion.class, new EventDateUnionSelectConverter()::connectorSelect),
				converter(BuiltInSelects.EventDurationSum.class, new EventDurationSumSelectConverter()::connectorSelect),
				converter(BuiltInSelects.Quarter.class, QuarterSelectConverter::connectorSelect),
				converter(BuiltInSelects.Aggregation.class, ResolvedSelectConverter::aggregation),
				converter(BuiltInSelects.Exists.class, (select, context) -> ConnectorSqlSelects.builder().finalSelect(ExistsSqlSelect.withAlias(context.alias())).build())
		));
		converters.addAll(extensions);
		dispatcher = new ConversionDispatcher<>(converters);
	}

	public ConnectorSqlSelects convert(ResolvedSelect select, SelectConversionContext context) {
		return dispatcher.convert(select, context);
	}

	public ConnectorSqlSelects convert(ResolvedSelect select, SelectConversionContext context, ConnectorAggregationPlan aggregations) {
		if (select instanceof BuiltInSelects.Aggregation aggregation) {
			final ConnectorSqlSelects.ConnectorSqlSelectsBuilder result = ConnectorSqlSelects.builder();
			final CommonAggregationSelect<?> compiled = aggregations.use(aggregation.aggregation(), context.alias(), result);
			return result.finalSelect(aggregationProjection(compiled, context)).build();
		}
		return convert(select, context);
	}

	public ConceptSqlSelects conceptSelect(ResolvedSelect select, SelectConversionContext context) {
		if (select instanceof BuiltInSelects.ConceptValues values) {
			return new ConceptColumnSelectConverter().conceptSelect(values, context);
		}
		if (select instanceof BuiltInSelects.EventDateUnion union) {
			return new EventDateUnionSelectConverter().conceptSelect(union, context);
		}
		if (select instanceof BuiltInSelects.EventDurationSum duration) {
			return new EventDurationSumSelectConverter().conceptSelect(duration, context);
		}
		if (select instanceof BuiltInSelects.Quarter quarter) {
			return QuarterSelectConverter.conceptSelect(quarter, context);
		}
		if (select instanceof BuiltInSelects.Exists) {
			return ConceptSqlSelects.builder().finalSelect(ExistsSqlSelect.withAlias(context.alias())).build();
		}
		throw new IllegalStateException("No concept select converter found for " + select);
	}

	private static ConnectorSqlSelects values(BuiltInSelects.Values select, SelectConversionContext context) {
		return switch (select.operation()) {
			case FIRST -> ValueSelectUtil.createValueSelect(select.column(), context.alias(), Field::asc, select.substring(), context);
			case LAST -> ValueSelectUtil.createValueSelect(select.column(), context.alias(), Field::desc, select.substring(), context);
			case RANDOM -> RandomValueSelectConverter.connectorSelect(select, context);
			case DISTINCT -> context.dialect().distinctSelect(select, context);
		};
	}

	private static ConnectorSqlSelects aggregation(BuiltInSelects.Aggregation select, SelectConversionContext context) {
		final CommonAggregationSelect<?> aggregation = new ResolvedAggregationConverter().convert(select.aggregation(), new AggregationConversionContext(
				context.dialect(), context.nameGenerator(), context.tables(), context.ids(), context.alias(), context.stratificationDate()));
		final ConnectorSqlSelects.ConnectorSqlSelectsBuilder result = ConnectorSqlSelects.builder();
		aggregation.addInputsTo(result);
		return result.finalSelect(aggregationProjection(aggregation, context)).build();
	}

	private static SingleColumnSqlSelect aggregationProjection(CommonAggregationSelect<?> aggregation, SelectConversionContext context) {
		final String predecessor = context.tables().getPredecessor(ConceptCteStep.AGGREGATION_FILTER);
		final ExtractingSqlSelect<?> source = aggregation.getGroupBy().qualify(predecessor);
		return source.column().equals(context.alias()) ? source : new AliasedColumnSqlSelect<>(source, context.alias());
	}

	private static <I extends ResolvedSelect> Converter<I, ConnectorSqlSelects, SelectConversionContext> converter(
			Class<I> type, BiFunction<I, SelectConversionContext, ConnectorSqlSelects> conversion) {
		return new Converter<>() {
			@Override public Class<I> getConversionClass() { return type; }
			@Override public ConnectorSqlSelects convert(I input, SelectConversionContext context) { return conversion.apply(input, context); }
		};
	}
}

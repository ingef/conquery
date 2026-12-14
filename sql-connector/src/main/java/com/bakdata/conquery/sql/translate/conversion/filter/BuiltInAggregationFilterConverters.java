package com.bakdata.conquery.sql.translate.conversion.filter;

import java.math.BigDecimal;
import java.util.List;

import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.translate.conversion.Converter;
import com.bakdata.conquery.sql.translate.conversion.aggregation.AggregationConversionContext;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ConnectorAggregationPlan;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ResolvedAggregationConverter;
import com.bakdata.conquery.sql.translate.ir.Conditions;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.WhereClauses;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.SqlFilters;
import lombok.experimental.UtilityClass;

@UtilityClass
class BuiltInAggregationFilterConverters {

	static List<Converter<? extends ResolvedFilter, SqlFilters, FilterConversionContext>> create(
			ResolvedAggregationConverter aggregationConverter
	) {
		return List.of(new Converter<BuiltInFilters.AggregationRange, SqlFilters, FilterConversionContext>() {
			@Override
			public Class<BuiltInFilters.AggregationRange> getConversionClass() {
				return BuiltInFilters.AggregationRange.class;
			}

			@Override
			public SqlFilters convert(BuiltInFilters.AggregationRange filter, FilterConversionContext context) {
				return convertAggregationRange(filter, context, aggregationConverter);
			}
		});
	}

	private static SqlFilters convertAggregationRange(
			BuiltInFilters.AggregationRange filter,
			FilterConversionContext context,
			ResolvedAggregationConverter aggregationConverter
	) {
		final String alias = context.nameGenerator().filterName(filter);
		final AggregationConversionContext aggregationContext = new AggregationConversionContext(
				context.dialect(),
				context.nameGenerator(),
				context.tables(),
				context.ids(),
				alias,
				context.stratificationDate()
		);
		final CommonAggregationSelect<?> aggregation = aggregationConverter.convert(filter.aggregation(), aggregationContext);
		final ConnectorSqlSelects.ConnectorSqlSelectsBuilder selects = ConnectorSqlSelects.builder();
		aggregation.addInputsTo(selects);
		return new SqlFilters(selects.build(), rangeCondition(filter, aggregation));
	}

	static SqlFilters convertAggregationRange(
			BuiltInFilters.AggregationRange filter,
			FilterConversionContext context,
			ConnectorAggregationPlan aggregations
	) {
		final String alias = context.nameGenerator().filterName(filter);
		final ConnectorSqlSelects.ConnectorSqlSelectsBuilder selects = ConnectorSqlSelects.builder();
		final CommonAggregationSelect<?> aggregation = aggregations.use(filter.aggregation(), alias, selects);
		return new SqlFilters(selects.build(), rangeCondition(filter, aggregation));
	}

	private static WhereClauses rangeCondition(
			BuiltInFilters.AggregationRange filter,
			CommonAggregationSelect<?> aggregation
	) {
		if (!Number.class.isAssignableFrom(aggregation.getGroupBy().getType())) {
			throw new IllegalArgumentException("Aggregation range filters require a numeric aggregation result");
		}

		return WhereClauses.builder()
				.groupFilter(source -> Conditions.inclusiveRange(
						QualifyingUtil.qualify(aggregation.getGroupBy(), source).coerce(BigDecimal.class), filter.range()))
				.build();
	}
}

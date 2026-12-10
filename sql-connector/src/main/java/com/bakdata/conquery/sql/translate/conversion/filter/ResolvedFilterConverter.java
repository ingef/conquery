package com.bakdata.conquery.sql.translate.conversion.filter;

import java.util.ArrayList;
import java.util.List;

import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.translate.conversion.ConversionDispatcher;
import com.bakdata.conquery.sql.translate.conversion.Converter;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ConnectorAggregationPlan;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ResolvedAggregationConverter;
import com.bakdata.conquery.sql.translate.query.concept.SqlFilters;

/** Converts resolved filter-model values into connector filter IR. */
public final class ResolvedFilterConverter {

	private final ConversionDispatcher<ResolvedFilter, SqlFilters, FilterConversionContext> dispatcher;

	public ResolvedFilterConverter() {
		this(List.of(), new ResolvedAggregationConverter());
	}

	/**
	 * Creates a converter with the built-in column-filter implementations and additional extension converters.
	 *
	 * <p>An extension must support a distinct runtime type; ambiguous converters are rejected by the dispatcher.</p>
	 */
	public ResolvedFilterConverter(
			List<? extends Converter<? extends ResolvedFilter, SqlFilters, FilterConversionContext>> extensions
	) {
		this(extensions, new ResolvedAggregationConverter());
	}

	public ResolvedFilterConverter(
			List<? extends Converter<? extends ResolvedFilter, SqlFilters, FilterConversionContext>> extensions,
			ResolvedAggregationConverter aggregationConverter
	) {
		List<Converter<? extends ResolvedFilter, SqlFilters, FilterConversionContext>> converters = new ArrayList<>(
				BuiltInColumnFilterConverters.create()
		);
		converters.addAll(BuiltInAggregationFilterConverters.create(aggregationConverter));
		converters.addAll(extensions);
		this.dispatcher = new ConversionDispatcher<>(converters);
	}

	public SqlFilters convert(ResolvedFilter filter, FilterConversionContext context) {
		return dispatcher.convert(filter, context);
	}

	public SqlFilters convert(ResolvedFilter filter, FilterConversionContext context, ConnectorAggregationPlan aggregations) {
		if (filter instanceof BuiltInFilters.AggregationRange range) {
			return BuiltInAggregationFilterConverters.convertAggregationRange(range, context, aggregations);
		}
		return convert(filter, context);
	}
}

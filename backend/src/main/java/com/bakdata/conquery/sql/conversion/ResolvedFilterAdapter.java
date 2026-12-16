package com.bakdata.conquery.sql.conversion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.bakdata.conquery.apiv1.query.concept.filter.FilterValue;
import com.bakdata.conquery.models.common.IRange;
import com.bakdata.conquery.models.common.Range;
import com.bakdata.conquery.models.datasets.concepts.filters.Filter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.CountFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.CountQuartersFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.DateDistanceFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.DateFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.DurationSumFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.FlagFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.NumberFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.QuartersInYearFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.SelectFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.SumFilter;
import com.bakdata.conquery.sql.conversion.model.ModelMapper;
import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.ResolvedAggregation;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.model.operation.aggregation.CountQuartersAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.DurationSumAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.QuartersInYearAggregation;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.range.NumberRange;
import lombok.experimental.UtilityClass;

/** Converts backend filter values into SQL connector operations. */
@UtilityClass
class ResolvedFilterAdapter {

	static ResolvedFilter map(FilterValue<?> filterValue, LocalDate endDate) {
		final Filter<?> filter = filterValue.getFilter().resolve();
		final Object value = filterValue.readValue();
		return switch (filter) {
			case SelectFilter<?> selectFilter -> new BuiltInFilters.StringValues(
					filter.getName(), ModelMapper.map(selectFilter.getColumn().resolve()), stringValues(value),
					ModelMapper.substring(selectFilter.getSubstringRange()));
			case NumberFilter<?> numberFilter -> new BuiltInFilters.NumericColumnRange(
					filter.getName(), ModelMapper.map(numberFilter.getColumn().resolve()), numberRange((IRange<?, ?>) value));
			case DateFilter dateFilter -> {
				final Range<LocalDate> range = ((FilterValue.CQDateRangeFilter) filterValue).readValue();
				yield new BuiltInFilters.DateIntersection(filter.getName(), ModelMapper.map(dateFilter),
						new DateRange(Optional.ofNullable(range.getMin()), Optional.ofNullable(range.getMax())));
			}
			case CountFilter countFilter -> aggregationFilter(filter.getName(),
					ResolvedAggregationAdapter.count(
							countFilter.getColumn().resolve(), countFilter.isDistinct(), countFilter.getDistinctByColumn()), value);
			case CountQuartersFilter quartersFilter -> aggregationFilter(filter.getName(),
					new CountQuartersAggregation(ModelMapper.map(quartersFilter)), value);
			case DurationSumFilter durationFilter -> aggregationFilter(filter.getName(),
					new DurationSumAggregation(ModelMapper.map(durationFilter), List.of()), value);
			case SumFilter<?> sumFilter -> aggregationFilter(filter.getName(),
					ResolvedAggregationAdapter.sum(
							sumFilter.getColumn().resolve(), sumFilter.getSubtractColumn(), sumFilter.getDistinctByColumn()), value);
			case FlagFilter flagFilter -> new BuiltInFilters.Flags(
					filter.getName(), ResolvedAggregationAdapter.flags(flagFilter.getFlags()), (Set<String>) value);
			case QuartersInYearFilter quartersFilter -> aggregationFilter(filter.getName(),
					new QuartersInYearAggregation(ModelMapper.map(quartersFilter.getColumn().resolve())), value);
			case DateDistanceFilter distanceFilter -> new BuiltInFilters.DateDistanceRange(
					filter.getName(), ModelMapper.map(distanceFilter.getColumn().resolve()), distanceFilter.getTimeUnit(),
					endDate, numberRange((IRange<?, ?>) value));
			default -> throw new UnsupportedOperationException("SQL resolved filter is not implemented for " + filter.getClass());
		};
	}

	private static BuiltInFilters.AggregationRange aggregationFilter(String name, ResolvedAggregation aggregation, Object range) {
		return new BuiltInFilters.AggregationRange(name, aggregation, numberRange((IRange<?, ?>) range));
	}

	private static Set<String> stringValues(Object value) {
		return value instanceof Set<?> values
				? values.stream().map(String.class::cast).collect(Collectors.toCollection(LinkedHashSet::new))
				: Set.of((String) value);
	}

	private static NumberRange numberRange(IRange<?, ?> range) {
		return new NumberRange(
				Optional.ofNullable((Number) range.getMin()).map(ResolvedFilterAdapter::decimal),
				Optional.ofNullable((Number) range.getMax()).map(ResolvedFilterAdapter::decimal));
	}

	private static BigDecimal decimal(Number value) {
		return value instanceof BigDecimal decimal ? decimal : new BigDecimal(value.toString());
	}
}

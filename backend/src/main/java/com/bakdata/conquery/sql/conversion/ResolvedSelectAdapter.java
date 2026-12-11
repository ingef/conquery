package com.bakdata.conquery.sql.conversion;

import java.time.LocalDate;
import java.util.List;

import com.bakdata.conquery.models.datasets.concepts.select.Select;
import com.bakdata.conquery.models.datasets.concepts.select.concept.ConceptColumnSelect;
import com.bakdata.conquery.models.datasets.concepts.select.concept.specific.EventDateUnionSelect;
import com.bakdata.conquery.models.datasets.concepts.select.concept.specific.EventDurationSumSelect;
import com.bakdata.conquery.models.datasets.concepts.select.concept.specific.ExistsSelect;
import com.bakdata.conquery.models.datasets.concepts.select.concept.specific.QuarterSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.DistinctSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.FirstValueSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.LastValueSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.RandomValueSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.CountQuartersSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.CountSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.DateDistanceSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.DateUnionSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.DurationSumSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.FlagSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.MappableSingleColumnSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.QuartersInYearSelect;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.SumSelect;
import com.bakdata.conquery.sql.conversion.model.ModelMapper;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedAggregation;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.operation.aggregation.CountQuartersAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.DurationSumAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.QuartersInYearAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import lombok.experimental.UtilityClass;

/** Converts backend selects into SQL connector operations. */
@UtilityClass
class ResolvedSelectAdapter {

	static ResolvedSelect map(Select select, List<ResolvedColumn> conceptColumns, LocalDate endDate) {
		return switch (select) {
			case ConceptColumnSelect value -> new BuiltInSelects.ConceptValues(value.getName(), conceptColumns, value.isAsIds());
			case EventDateUnionSelect value -> new BuiltInSelects.EventDateUnion(value.getName());
			case EventDurationSumSelect value -> new BuiltInSelects.EventDurationSum(value.getName());
			case ExistsSelect value -> new BuiltInSelects.Exists(value.getName());
			case QuarterSelect value -> new BuiltInSelects.Quarter(value.getName(), value.getSample());
			case DistinctSelect value -> values(value, BuiltInSelects.ValueOperation.DISTINCT);
			case FirstValueSelect value -> values(value, BuiltInSelects.ValueOperation.FIRST);
			case LastValueSelect value -> values(value, BuiltInSelects.ValueOperation.LAST);
			case RandomValueSelect value -> values(value, BuiltInSelects.ValueOperation.RANDOM);
			case CountSelect value -> aggregation(value.getName(), ResolvedAggregationAdapter.count(
					value.getColumn().resolve(), value.isDistinct(), value.getDistinctByColumn()));
			case CountQuartersSelect value -> aggregation(value.getName(), new CountQuartersAggregation(ModelMapper.map(value)));
			case DurationSumSelect value -> aggregation(value.getName(), new DurationSumAggregation(
					ModelMapper.map(value), List.of()));
			case SumSelect value -> aggregation(value.getName(), ResolvedAggregationAdapter.sum(
					value.getColumn().resolve(), value.getSubtractColumn(), value.getDistinctByColumn()));
			case FlagSelect value -> aggregation(value.getName(), ResolvedAggregationAdapter.flags(value.getFlags()));
			case QuartersInYearSelect value -> aggregation(value.getName(),
					new QuartersInYearAggregation(ModelMapper.map(value.getColumn().resolve())));
			case DateDistanceSelect value -> new BuiltInSelects.DateDistance(
					value.getName(), ModelMapper.map(value.getColumn().resolve()), value.getTimeUnit(), endDate);
			case DateUnionSelect value -> new BuiltInSelects.DateUnion(value.getName(), ModelMapper.map(value));
			default -> throw new UnsupportedOperationException("SQL resolved select is not implemented for " + select.getClass());
		};
	}

	private static BuiltInSelects.Aggregation aggregation(String name, ResolvedAggregation aggregation) {
		return new BuiltInSelects.Aggregation(name, aggregation);
	}

	private static BuiltInSelects.Values values(MappableSingleColumnSelect select, BuiltInSelects.ValueOperation operation) {
		return new BuiltInSelects.Values(select.getName(), ModelMapper.map(select.getColumn().resolve()), operation,
				ModelMapper.substring(select.getSubstringRange()));
	}
}

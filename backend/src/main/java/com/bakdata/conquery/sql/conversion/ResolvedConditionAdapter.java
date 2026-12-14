package com.bakdata.conquery.sql.conversion;

import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.datasets.concepts.conditions.AndCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.CTCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.ColumnEqualCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.EqualCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.IsEmptyCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.IsPresentCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.NotCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.PrefixCondition;
import com.bakdata.conquery.models.datasets.concepts.conditions.PrefixRangeCondition;
import com.bakdata.conquery.sql.model.operation.BuiltInConditions;
import com.bakdata.conquery.sql.model.operation.ResolvedCondition;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import lombok.experimental.UtilityClass;

/** Converts backend tree conditions into SQL connector operations. */
@UtilityClass
class ResolvedConditionAdapter {

	static ResolvedCondition map(CTCondition condition, SqlTable table, Optional<ResolvedColumn> connectorColumn) {
		return switch (condition) {
			case AndCondition value -> new BuiltInConditions.AllOf(value.getConditions().stream()
					.map(child -> map(child, table, connectorColumn)).toList());
			case NotCondition value -> new BuiltInConditions.Not(map(value.getCondition(), table, connectorColumn));
			case EqualCondition value -> new BuiltInConditions.StringValues(connectorColumn.orElseThrow(), value.getValues());
			case ColumnEqualCondition value -> new BuiltInConditions.StringValues(stringColumn(table, value.getColumn()), value.getValues());
			case IsPresentCondition value -> new BuiltInConditions.Presence(stringColumn(table, value.getColumn()), true);
			case IsEmptyCondition value -> new BuiltInConditions.Presence(stringColumn(table, value.getColumn()), false);
			case PrefixCondition value -> new BuiltInConditions.Prefixes(connectorColumn.orElseThrow(), List.of(value.getPrefixes()));
			case PrefixRangeCondition value -> new BuiltInConditions.PrefixRange(
					connectorColumn.orElseThrow(), value.getMin(), value.getMax());
			default -> throw new UnsupportedOperationException("SQL resolved condition is not implemented for " + condition.getClass());
		};
	}

	private static ResolvedColumn stringColumn(SqlTable table, String physicalName) {
		return new ResolvedColumn(table.logicalId() + "." + physicalName, table, physicalName,
				MajorTypeId.STRING, true);
	}
}

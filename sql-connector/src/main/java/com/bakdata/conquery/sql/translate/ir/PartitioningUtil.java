package com.bakdata.conquery.sql.translate.ir;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import lombok.experimental.UtilityClass;
import org.jooq.Field;
import org.jooq.WindowSpecificationOrderByStep;
import org.jooq.impl.DSL;

@UtilityClass
public class PartitioningUtil {

	public static WindowSpecificationOrderByStep partitionBy(SqlIdColumns ids) {
		return partitionBy(ids, List.of());
	}

	public static WindowSpecificationOrderByStep partitionBy(
			SqlIdColumns ids,
			Collection<? extends Field<?>> additionalFields
	) {
		return DSL.partitionBy(partitioningFields(ids, additionalFields));
	}

	public static Field<Integer> rowNumber(SqlIdColumns ids, Collection<? extends Field<?>> additionalFields, String alias) {
		return DSL.rowNumber().over(partitionBy(ids, additionalFields)).as(alias);
	}

	private static List<Field<?>> partitioningFields(SqlIdColumns ids, Collection<? extends Field<?>> additionalFields) {
		return Stream.concat(ids.toFields().stream(), additionalFields.stream()).toList();
	}
}

package com.bakdata.conquery.sql.translate.ir;

import java.util.List;
import java.util.stream.Collectors;

import lombok.experimental.UtilityClass;
import org.jooq.Field;
import org.jooq.impl.DSL;

/** Utilities for rebinding translate IR fields to a table or CTE qualifier. */
@UtilityClass
public final class QualifyingUtil {

	public static <T> Field<T> qualify(Field<T> field, String qualifier) {
		return DSL.field(DSL.name(qualifier, field.getName()), field.getType());
	}

	public static List<Field<?>> qualify(List<Field<?>> fields, String qualifier) {
		return fields.stream()
				.<Field<?>>map(field -> qualify(field, qualifier))
				.collect(Collectors.toList());
	}
}

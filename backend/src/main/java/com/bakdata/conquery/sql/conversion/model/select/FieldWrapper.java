package com.bakdata.conquery.sql.conversion.model.select;

import lombok.EqualsAndHashCode;
import org.jooq.Field;
import org.jooq.impl.DSL;

/**
 * Wrapper for a {@link Field}.
 */
@EqualsAndHashCode
public class FieldWrapper<T> implements SingleColumnSqlSelect {

	private final Field<T> field;

	/**
	 * @param field The field to wrap, e.g. {@code DSL.sum(DSL.field(DSL.name("foo", "bar"))).as("foo_bar")};
	 */
	public FieldWrapper(Field<T> field) {
		this.field = field;
	}

	@Override
	public Field<T> select() {
		return field;
	}

	@Override
	public Field<T> aliased() {
		return DSL.field(DSL.name(field.getName()), field.getType());
	}

	@Override
	public ExtractingSqlSelect<T> qualify(String qualifier) {
		Field<T> aliased = aliased();
		return new ExtractingSqlSelect<>(
				qualifier,
				aliased.getName(),
				aliased.getType()
		);
	}

}

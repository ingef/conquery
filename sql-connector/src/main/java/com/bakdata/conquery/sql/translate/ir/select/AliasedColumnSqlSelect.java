package com.bakdata.conquery.sql.translate.ir.select;

import java.util.List;

import org.jooq.Field;
import org.jooq.impl.DSL;

/** Projects an input column under a different name in the current CTE. */
public record AliasedColumnSqlSelect<T>(ExtractingSqlSelect<T> source, String alias) implements SingleColumnSqlSelect {

	@Override
	public Field<T> select() {
		return source.select().as(alias);
	}

	@Override
	public Field<T> aliased() {
		return DSL.field(DSL.name(alias), source.columnClass());
	}

	@Override
	public List<String> requiredColumns() {
		return source.requiredColumns();
	}

	@Override
	public ExtractingSqlSelect<T> qualify(String qualifier) {
		return new ExtractingSqlSelect<>(qualifier, alias, source.columnClass());
	}

	public AliasedColumnSqlSelect<T> qualifySource(String qualifier) {
		return new AliasedColumnSqlSelect<>(source.qualify(qualifier), alias);
	}
}

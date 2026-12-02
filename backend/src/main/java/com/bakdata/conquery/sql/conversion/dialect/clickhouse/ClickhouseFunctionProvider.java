package com.bakdata.conquery.sql.conversion.dialect.clickhouse;

import java.sql.Date;

import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

public class ClickhouseFunctionProvider implements SqlFunctionProvider {

	public static final Integer MIN_DATE_VALUE = -25567;
	public static final Integer MAX_DATE_VALUE = 24855;
	private static final String ANY_CHAR_REGEX = ".*";

	@Override
	public Field<Date> getMinDateExpression() {
		return DSL.field("toDate32({0})", Date.class, MIN_DATE_VALUE);
	}

	@Override
	public Field<Date> getMaxDateExpression() {
		return DSL.field("toDate32({0})", Date.class, MAX_DATE_VALUE);
	}

	@Override
	public Field<Integer> dateToInteger(Field<Date> field) {
		return DSL.function(
				DSL.name("CAST"),
				Integer.class,
				DSL.field("{0} AS Nullable({1})", field, DSL.keyword(SQLDataType.INTEGER.getName()))
		);
	}

	@Override
	public String getAnyCharRegex() {
		return ANY_CHAR_REGEX;
	}

	@Override
	public Condition likeRegex(Field<String> field, String pattern) {
		return DSL.condition(DSL.function("match", Boolean.class, field, DSL.inline(pattern)));
	}

	@Override
	public Condition isNotEmptyDateRange(ColumnDateRange columnDateRange) {
		final Condition startNotMin = columnDateRange.getStart().notEqual(getMinDateExpression());
		final Condition endNotMax = columnDateRange.getEnd().notEqual(getMaxDateExpression());
		return DSL.condition(startNotMin.and(endNotMax).neg());
	}
}

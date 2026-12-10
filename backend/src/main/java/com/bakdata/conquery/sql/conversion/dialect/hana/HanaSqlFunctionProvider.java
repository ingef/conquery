package com.bakdata.conquery.sql.conversion.dialect.hana;

import static com.bakdata.conquery.sql.execution.ResultSetProcessor.UNIT_SEPARATOR;

import java.sql.Date;

import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

public class HanaSqlFunctionProvider implements SqlFunctionProvider {

	public static final String MAX_DATE_VALUE = "9999-12-31";
	public static final String MIN_DATE_VALUE = "0001-01-01";
	public static final char DATE_SET_SEPARATOR = UNIT_SEPARATOR;

	private static final String DATE_FORMAT = "yyyy-mm-dd";
	private static final String ANY_CHAR_REGEX = ".*";
	private static final String NOP_TABLE = "DUMMY";
	private final Field<Date> unixEpoch = toDateField("1970-01-01");

	@Override
	public Field<Date> getMinDateExpression() {
		return toDateField(MIN_DATE_VALUE);
	}

	@Override
	public Field<Date> getMaxDateExpression() {
		return toDateField(MAX_DATE_VALUE);
	}

	@Override
	public Field<Integer> dateToInteger(Field<Date> field) {
		return DSL.function("DAYS_BETWEEN", Integer.class, unixEpoch, field);
	}

	@Override
	public String getAnyCharRegex() {
		return ANY_CHAR_REGEX;
	}

	@Override
	public Condition likeRegex(Field<String> field, String pattern) {
		return DSL.condition("{0} {1} {2}", field, DSL.keyword("LIKE_REGEXPR"), pattern);
	}

	@Override
	public Table<? extends Record> getNoOpTable() {
		return DSL.table(DSL.name(NOP_TABLE));
	}

	@Override
	public Condition unconditionalJoinCondition() {
		return DSL.inline(true).eq(DSL.inline(true));
	}

	@Override
	public Field<Boolean> isNull(Field<?> field) {
		return DSL.function("IFNULL", Boolean.class, field, DSL.inline(true));
	}

	@Override
	public Condition isNotEmptyDateRange(ColumnDateRange columnDateRange) {
		return columnDateRange.getStart().notEqual(getMinDateExpression()).or(columnDateRange.getEnd().notEqual(getMaxDateExpression()));
	}

	private static Field<Date> toDateField(String dateExpression) {
		return DSL.function("TO_DATE", Date.class, DSL.inline(dateExpression), DSL.inline(DATE_FORMAT));
	}
}

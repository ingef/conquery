package com.bakdata.conquery.sql.conversion.dialect.clickhouse;

import java.sql.Date;
import java.util.List;

import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingTable;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.RowN;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

public class ClickhouseFunctionProvider implements SqlFunctionProvider {

	public static final Integer MIN_DATE_VALUE = -25567;
	public static final Integer MAX_DATE_VALUE = 24855;
	private static final String ANY_CHAR_REGEX = ".*";

	private static final int MAPPING_ROWS_PER_INSERT = 1_000;

	@Override
	public void insertMappings(DSLContext dslContext, Table<Record> table, List<Field<?>> fields, List<RowN> rows) {
		for (int start = 0; start < rows.size(); start += MAPPING_ROWS_PER_INSERT) {
			final int end = Math.min(start + MAPPING_ROWS_PER_INSERT, rows.size());
			dslContext.insertInto(table, fields).valuesOfRows(rows.subList(start, end)).execute();
		}
	}

	@Override
	public void createIndexes(DSLContext dslContext, ConceptIdMappingTable mapping) {
		// ClickHouse mapping tables do not use secondary indexes.
	}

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

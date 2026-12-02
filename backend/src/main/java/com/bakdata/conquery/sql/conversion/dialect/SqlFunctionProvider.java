package com.bakdata.conquery.sql.conversion.dialect;

import java.sql.Date;

import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

/** Dialect expressions used by backend runtime services and dataset conditions. */
public interface SqlFunctionProvider {

	/** The lower infinity sentinel for stored dates. */
	Field<Date> getMinDateExpression();

	/** The upper infinity sentinel for stored dates. */
	Field<Date> getMaxDateExpression();

	Field<Integer> dateToInteger(Field<Date> field);

	String getAnyCharRegex();

	Condition likeRegex(Field<String> field, String pattern);

	default Table<? extends Record> getNoOpTable() {
		return DSL.noTable();
	}

	default Condition unconditionalJoinCondition() {
		return DSL.noCondition();
	}

	default Field<Boolean> isNull(Field<?> field) {
		return field.isNull();
	}

	Condition isNotEmptyDateRange(ColumnDateRange columnDateRange);
}

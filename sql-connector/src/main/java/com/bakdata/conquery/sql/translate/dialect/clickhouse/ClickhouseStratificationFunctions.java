package com.bakdata.conquery.sql.translate.dialect.clickhouse;

import static com.bakdata.conquery.sql.translate.form.FormConstants.SERIES_INDEX;

import java.sql.Date;

import com.bakdata.conquery.sql.translate.form.StratificationFunctions;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

@Getter
@RequiredArgsConstructor
public class ClickhouseStratificationFunctions extends StratificationFunctions {

	private final ClickhouseTranslatorDialect dialect;

	@Override
	protected Field<Date> addMonths(Field<Date> date, Field<Integer> amount) {
		return DSL.function("addMonths", Date.class, date, amount);
	}

	@Override
	protected Field<Date> addYears(Field<Date> date, Field<Integer> amount) {
		return DSL.function("addYears", Date.class, date, amount);
	}

	@Override
	protected Field<Date> jumpToYearStart(Field<Date> date) {
		return DSL.function("toStartOfYear", Date.class, date);
	}

	@Override
	public Field<Date> upperBoundYearEnd(ColumnDateRange dateRange) {
		return DSL.field("addYears(toStartOfYear({0}), {1})", Date.class, dateRange.getEnd(), DSL.inline(1));
	}

	@Override
	public Field<Integer> intSeriesField() {
		return SERIES_INDEX;
	}

	@Override
	public Table<Record> generateIntSeries(int start, int end) {
		return DSL.table("generate_series({0}, {1}, 1)", start, end);
	}

}

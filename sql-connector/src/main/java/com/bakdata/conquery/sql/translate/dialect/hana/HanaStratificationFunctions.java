package com.bakdata.conquery.sql.translate.dialect.hana;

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
public class HanaStratificationFunctions extends StratificationFunctions {

	private static final int INCREMENT = 1;
	private static final String GENERATED_PERIOD_END = "GENERATED_PERIOD_END";

	private final HanaTranslatorDialect dialect;

	@Override
	protected Field<Date> addMonths(Field<Date> date, Field<Integer> amount) {
		return DSL.function("ADD_MONTHS", Date.class, date, amount);
	}

	@Override
	protected Field<Date> addYears(Field<Date> date, Field<Integer> amount) {
		return DSL.function("ADD_YEARS", Date.class, date, amount);
	}

	@Override
	protected Field<Date> jumpToYearStart(Field<Date> date) {
		return DSL.field("SERIES_ROUND({0}, {1}, {2})", Date.class, date, DSL.inline("INTERVAL 1 YEAR"), DSL.keyword("ROUND_DOWN"));
	}

	@Override
	public Field<Date> upperBoundYearEnd(ColumnDateRange dateRange) {
		return DSL.field(
				"SERIES_ROUND({0}, {1}, {2})",
				Date.class,
				dateRange.getEnd(),
				DSL.inline("INTERVAL 1 YEAR"),
				DSL.keyword("ROUND_UP")
		);
	}

	@Override
	public Field<Integer> intSeriesField() {
		return DSL.field(DSL.name(GENERATED_PERIOD_END), Integer.class);
	}

	@Override
	public Table<Record> generateIntSeries(int start, int end) {
		// Shift the start and use GENERATED_PERIOD_END so equal bounds generate one value.
		return DSL.table("SERIES_GENERATE_INTEGER({0}, {1}, {2})", INCREMENT, start - 1, end);
	}

}

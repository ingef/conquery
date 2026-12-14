package com.bakdata.conquery.sql.conversion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Date;
import java.util.Locale;

import com.bakdata.conquery.sql.conversion.dialect.clickhouse.ClickhouseDialectBundle;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Field;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SqlExtractionDialectTest {

	@Test
	void shouldKeepClickhouseRangeBoundsNullableAfterCoalesce() {
		final ClickhouseDialectBundle dialect = new ClickhouseDialectBundle();
		final ColumnDateRange range = dialect.getTranslatorDialect().dateRange(DSL.field(DSL.name("events", "start"), Date.class),
				DSL.field(DSL.name("events", "end"), Date.class));
		// ClickHouse otherwise replaces missing outer-join values with the epoch date.
		for (final Field<?> bound : range.toFields()) {
			String sql = DSL.using(SQLDialect.CLICKHOUSE).renderInlined(bound).toLowerCase(Locale.ROOT);
			assertTrue(sql.contains("::nullable(date32)"), sql);
		}
	}

	@Test
	void shouldPreserveClickhouseFormDateEmptinessCondition() {
		final ClickhouseDialectBundle dialect = new ClickhouseDialectBundle();
		ColumnDateRange range = ColumnDateRange.of(
				DSL.field(DSL.name("events", "start"), Date.class),
				DSL.field(DSL.name("events", "end"), Date.class));

		assertEquals(
				DSL.using(SQLDialect.CLICKHOUSE).renderInlined(
						dialect.getFunctionProvider().isNotEmptyDateRange(range)),
				DSL.using(SQLDialect.CLICKHOUSE).renderInlined(dialect.getTranslatorDialect().isNotEmptyDateRange(range))
		);
	}
}

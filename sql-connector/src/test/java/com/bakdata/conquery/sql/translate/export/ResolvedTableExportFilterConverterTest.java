package com.bakdata.conquery.sql.translate.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.range.NumberRange;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ResolvedTableExportFilterConverterTest {

	private static final SqlTable TABLE = SqlTable.of("table", "events");
	private static final ResolvedColumn VALUE = new ResolvedColumn(
			"value", TABLE, "value", MajorTypeId.DECIMAL, true);
	private static final ResolvedColumn SUBTRACT = new ResolvedColumn(
			"subtract", TABLE, "subtract", MajorTypeId.DECIMAL, true);
	private static final NumberRange RANGE = new NumberRange(
			Optional.of(BigDecimal.ONE), Optional.of(BigDecimal.TEN));
	private final ResolvedTableExportFilterConverter converter = new ResolvedTableExportFilterConverter();

	@Test
	void shouldApplySubtractionToIndividualRows() {
		final BuiltInFilters.AggregationRange filter = new BuiltInFilters.AggregationRange("sum",
				new SumAggregation(VALUE, Optional.of(SUBTRACT), List.of()), RANGE);

		String sql = DSL.using(SQLDialect.DEFAULT).renderInlined(
				converter.convert(filter, new HanaTranslatorDialect()));

		assertEquals("((\"events\".\"value\" - \"events\".\"subtract\") >= 1 and "
				+ "(\"events\".\"value\" - \"events\".\"subtract\") <= 10)", sql);
	}

	@Test
	void shouldTreatCountAsOneForEachExportedRow() {
		final BuiltInFilters.AggregationRange filter = new BuiltInFilters.AggregationRange("count",
				new CountAggregation(VALUE, List.of()), RANGE);

		String sql = DSL.using(SQLDialect.DEFAULT).renderInlined(
				converter.convert(filter, new HanaTranslatorDialect()));

		assertEquals("(1 >= 1 and 1 <= 10)", sql);
	}
}

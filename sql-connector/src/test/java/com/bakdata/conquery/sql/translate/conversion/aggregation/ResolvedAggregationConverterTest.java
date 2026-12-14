package com.bakdata.conquery.sql.translate.conversion.aggregation;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.CountQuartersAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.DurationSumAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.QuartersInYearAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.clickhouse.ClickhouseTranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import org.jooq.Field;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ResolvedAggregationConverterTest {

	private static final SqlTable TABLE = SqlTable.of("events", "analytics", "events");
	private static final ResolvedColumn VALUE = column("value", MajorTypeId.STRING);
	private static final ResolvedColumn PERSON = column("person_id", MajorTypeId.STRING);
	private static final ResolvedColumn AMOUNT = column("amount", MajorTypeId.DECIMAL);
	private static final ResolvedColumn DISCOUNT = column("discount", MajorTypeId.DECIMAL);
	private static final ResolvedColumn START = column("start_date", MajorTypeId.DATE);
	private static final ResolvedColumn END = column("end_date", MajorTypeId.DATE);
	private static final SqlTables TABLES = new SqlTables(
			"events",
			Map.of(ConceptCteStep.PREPROCESSING, "preprocessing"),
			Map.of(ConceptCteStep.AGGREGATION_SELECT, ConceptCteStep.PREPROCESSING)
	);
	private static final AggregationConversionContext CONTEXT = new AggregationConversionContext(
			new TestDialect(),
			new SqlNameGenerator(128),
			TABLES,
			new SqlIdColumns(field(name("events", "id"), String.class)),
			"event-count"
	);

	private final ResolvedAggregationConverter converter = new ResolvedAggregationConverter();

	@Test
	void shouldKeepWindowAliasesDistinctAndWithinTheDialectLimit() {
		final int limit = 127;
		final SqlNameGenerator names = new SqlNameGenerator(limit);
		final String commonTail = "x".repeat(limit - 3) + "-1";
		final AggregationConversionContext first = new AggregationConversionContext(
				CONTEXT.dialect(), names, TABLES, CONTEXT.ids(), "a" + commonTail
		);
		final AggregationConversionContext second = new AggregationConversionContext(
				CONTEXT.dialect(), names, TABLES, CONTEXT.ids(), "b" + commonTail
		);

		final List<CommonAggregationSelect<?>> results = List.of(
				converter.convert(new CountAggregation(VALUE, List.of(PERSON)), first),
				converter.convert(new CountAggregation(VALUE, List.of(PERSON)), second),
				converter.convert(new SumAggregation(AMOUNT, Optional.empty(), List.of(PERSON)), first),
				converter.convert(new QuartersInYearAggregation(START), first)
		);
		final List<String> windowAliases = results.stream()
				.map(result -> result.getRootSelects().getLast().select().getName())
				.toList();

		for (final String alias : windowAliases) {
			assertTrue(alias.length() <= limit, alias);
		}
		assertEquals(windowAliases.size(), windowAliases.stream().distinct().count());
	}

	@Test
	void shouldConvertCount() {
		CommonAggregationSelect<?> result = converter.convert(
				new CountAggregation(VALUE, List.of()),
				CONTEXT
		);

		assertEquals(List.of("\"events\".\"value\""), renderRootSelects(result));
		assertEquals(
				"nullif(count(\"preprocessing\".\"value\"), 0) as \"event-count\"",
				render(result.getGroupBy().select())
		);
	}

	@Test
	void shouldCountDistinctValuesNativelyOnHana() {
		assertNativeDistinctCount(new HanaTranslatorDialect(), SQLDialect.DEFAULT, "count(distinct \"preprocessing\".\"value\")");
	}

	@Test
	void shouldCountDistinctValuesNativelyOnClickhouse() {
		assertNativeDistinctCount(new ClickhouseTranslatorDialect(), SQLDialect.CLICKHOUSE, "uniqexact(\"preprocessing\".\"value\")");
	}

	private void assertNativeDistinctCount(TranslatorDialect dialect, SQLDialect sqlDialect, String expectedCount) {
		final AggregationConversionContext context = new AggregationConversionContext(
				dialect, CONTEXT.nameGenerator(), TABLES, CONTEXT.ids(), CONTEXT.alias()
		);
		final CommonAggregationSelect<?> result = converter.convert(new CountAggregation(VALUE, List.of(VALUE)), context);

		assertEquals(List.of("\"events\".\"value\""), renderRootSelects(result));
		final Field<?> groupedCount = result.getGroupBy().select();
		final String sql = render(groupedCount, sqlDialect);
		assertTrue(sql.startsWith("nullif(" + expectedCount + ", 0) "), sql);
		assertEquals(CONTEXT.alias(), groupedCount.getName());
	}

	@Test
	void shouldUseAWindowWhenCountingValuesByADifferentKey() {
		final CommonAggregationSelect<?> result = converter.convert(
				new CountAggregation(VALUE, List.of(PERSON)),
				CONTEXT
		);

		assertEquals(List.of("\"events\".\"value\"", "\"events\".\"person_id\""), renderRootSelects(result).subList(0, 2));
		assertEquals("row_number() over (partition by \"events\".\"id\", \"events\".\"person_id\") as \"event-count-row-number\"",
				renderRootSelects(result).getLast());
		assertTrue(result.getAdditionalPredecessor().isEmpty());
		final String count = render(result.getGroupBy().select(), SQLDialect.DEFAULT);
		assertTrue(count.contains("\"preprocessing\".\"event-count-row-number\" = 1"), count);
		assertTrue(count.contains("\"preprocessing\".\"person_id\" is not null"), count);
		assertTrue(count.contains("\"preprocessing\".\"value\""), count);
		assertFalse(count.contains("false"), count);
	}

	@Test
	void shouldCombineMultipleDistinctKeysWithoutABooleanLiteralIdentity() {
		final CommonAggregationSelect<?> result = converter.convert(
				new CountAggregation(VALUE, List.of(PERSON, VALUE)),
				CONTEXT
		);

		assertEquals("row_number() over (partition by \"events\".\"id\", \"events\".\"person_id\", \"events\".\"value\") as \"event-count-row-number\"",
				renderRootSelects(result).getLast());
		final String count = render(result.getGroupBy().select(), SQLDialect.DEFAULT);
		assertTrue(count.contains("\"preprocessing\".\"person_id\" is not null"), count);
		assertTrue(count.contains("\"preprocessing\".\"value\" is not null"), count);
		assertFalse(count.contains("false"), count);
	}

	private static List<String> renderRootSelects(CommonAggregationSelect<?> aggregation) {
		return aggregation.getRootSelects().stream()
				.map(select -> render(select.select()))
				.toList();
	}

	@Test
	void shouldConvertSumWithoutReplacingMissingValuesWithZero() {
		CommonAggregationSelect<?> result = converter.convert(new SumAggregation(AMOUNT, Optional.empty(), List.of()), CONTEXT);

		assertEquals(List.of("\"events\".\"amount\""), renderRootSelects(result));
		assertEquals("sum(\"preprocessing\".\"amount\") as \"event-count\"", render(result.getGroupBy().select()));
		assertTrue(result.getAdditionalPredecessor().isEmpty());
	}

	@Test
	void shouldSubtractWithZeroOnlyWhenAnOperandIsPresent() {
		CommonAggregationSelect<?> result = converter.convert(new SumAggregation(AMOUNT, Optional.of(DISCOUNT), List.of()), CONTEXT);

		assertEquals(List.of("\"events\".\"amount\"", "\"events\".\"discount\""), renderRootSelects(result));
		String zero = "coalesce((\"preprocessing\".\"amount\" * 0), (\"preprocessing\".\"discount\" * 0))";
		assertEquals(
				"sum((coalesce(\"preprocessing\".\"amount\", " + zero + ") - coalesce(\"preprocessing\".\"discount\", " + zero + "))) as \"event-count\"",
				render(result.getGroupBy().select())
		);
	}

	@Test
	void shouldSumDistinctRowsPartitionedByAllIdsAndKeys() {
		AggregationConversionContext context = new AggregationConversionContext(
				new TestDialect(), new SqlNameGenerator(128), TABLES,
				new SqlIdColumns(field(name("events", "id"), String.class), field(name("events", "secondary_id"), String.class)), "total"
		);
		CommonAggregationSelect<?> result = converter.convert(new SumAggregation(AMOUNT, Optional.empty(), List.of(PERSON, AMOUNT)), context);
		assertEquals(List.of("\"events\".\"amount\"", "\"events\".\"person_id\""), renderRootSelects(result).subList(0, 2));
		assertEquals(
				"row_number() over (partition by \"events\".\"id\", \"events\".\"secondary_id\", \"events\".\"person_id\", \"events\".\"amount\") as \"total-row-number\"",
				renderRootSelects(result).getLast()
		);
		assertEquals(
				"sum(case when \"preprocessing\".\"total-row-number\" = 1 then coalesce(\"preprocessing\".\"amount\", 0) end) as \"total\"",
				render(result.getGroupBy().select())
		);
		assertTrue(result.getAdditionalPredecessor().isEmpty());
	}

	@Test
	void shouldIgnoreSubtractionInsideDistinctSumLikeExistingBackend() {
		CommonAggregationSelect<?> result = converter.convert(new SumAggregation(AMOUNT, Optional.of(DISCOUNT), List.of(PERSON)), CONTEXT);
		assertEquals(
				"sum(case when \"preprocessing\".\"event-count-row-number\" = 1 then coalesce(\"preprocessing\".\"amount\", 0) end) as \"event-count\"",
				render(result.getGroupBy().select())
		);
		assertEquals(List.of("\"events\".\"amount\"", "\"events\".\"person_id\""), renderRootSelects(result).subList(0, 2));
	}

	@Test
	void shouldPreserveNumericInputTypes() {
		Map<MajorTypeId, Class<?>> types = Map.of(
				MajorTypeId.INTEGER, Integer.class,
				MajorTypeId.REAL, Double.class,
				MajorTypeId.DECIMAL, Double.class,
				MajorTypeId.MONEY, java.math.BigDecimal.class
		);
		for (final Map.Entry<MajorTypeId, Class<?>> entry : types.entrySet()) {
			ResolvedColumn amount = column("amount", entry.getKey());
			ResolvedColumn discount = column("discount", entry.getKey());
			for (List<ResolvedColumn> distinctBy : List.of(List.<ResolvedColumn>of(), List.of(PERSON))) {
				CommonAggregationSelect<?> result = converter.convert(
						new SumAggregation(amount, Optional.of(discount), distinctBy), CONTEXT);
				assertEquals(entry.getValue(), result.getRootSelects().getFirst().select().getType(), entry.getKey().name());
			}
		}
	}

	@Test
	void shouldCountDistinctYearQuartersForSingleDates() {
		CommonAggregationSelect<?> result = converter.convert(new CountQuartersAggregation(new DateColumns.Single(START)), CONTEXT);

		assertEquals(List.of("\"events\".\"start_date\""), renderRootSelects(result));
		assertEquals("nullif(count(distinct year_quarter(\"preprocessing\".\"start_date\")), 0) as \"event-count\"", render(result.getGroupBy().select()));
	}

	@Test
	void shouldSumQuarterCountsForDatePairs() {
		CommonAggregationSelect<?> result = converter.convert(new CountQuartersAggregation(new DateColumns.Pair(START, END)), CONTEXT);

		assertEquals(List.of("(date_distance('months', quarter_start(\"events\".\"start_date\"), next_quarter_start(\"events\".\"end_date\")) / 3) as \"event-count\""), renderRootSelects(result));
		assertEquals("nullif(sum(\"preprocessing\".\"event-count\"), 0) as \"event-count\"", render(result.getGroupBy().select()));
	}

	@Test
	void shouldSelectMaximumDistinctQuarterCountAcrossCalendarYears() {
		final CommonAggregationSelect<?> result = converter.convert(
				new QuartersInYearAggregation(START), CONTEXT);
		final String rank = renderRootSelects(result).getFirst();
		assertTrue(rank.contains("\"events\".\"start_date\" is not null"), rank);
		assertTrue(rank.contains("dense_rank() over (partition by \"events\".\"id\""), rank);
		assertTrue(rank.contains("order by year_quarter(\"events\".\"start_date\")"), rank);
		assertEquals("max(\"preprocessing\".\"event-count-quarter-rank\") as \"event-count\"",
				render(result.getGroupBy().select()));
		assertTrue(result.getAdditionalPredecessor().isEmpty());
	}

	@Test
	void shouldPackIntervalsBeforeSummingDurationsAndExcludeInfiniteBounds() {
		CommonAggregationSelect<?> result = converter.convert(new DurationSumAggregation(new DateColumns.Pair(START, END), List.of()), CONTEXT);
		QueryStep sum = result.getAdditionalPredecessor().orElseThrow();

		assertEquals(List.of(
				"coalesce(\"events\".\"start_date\", \"minimum_date\") as \"event-count_start\"",
				"coalesce(add_days(\"events\".\"end_date\", 1), \"maximum_date\") as \"event-count_end\""
		), renderRootSelects(result));
		assertEquals("event-count-interval_packing_selects", sum.getCteName());
		assertEquals("event-count-interval_complete", sum.getPredecessors().getFirst().getCteName());
		assertEquals(List.of(result.getGroupBy()), sum.getSelects().getSqlSelects());
		String sql = render(result.getGroupBy().select());
		assertTrue(sql.contains("\"event-count-interval_complete\".\"event-count_start\" = \"minimum_date\""), sql);
		assertTrue(sql.contains("\"event-count-interval_complete\".\"event-count_end\" = \"maximum_date\""), sql);
		assertTrue(sql.contains("then null else date_distance('days'"), sql);
	}

	@Test
	void shouldTreatSingleDateAsOneInclusiveDayForDuration() {
		CommonAggregationSelect<?> result = converter.convert(new DurationSumAggregation(new DateColumns.Single(START), List.of()), CONTEXT);
		assertEquals("coalesce(add_days(\"events\".\"start_date\", 1), \"maximum_date\") as \"event-count_end\"", renderRootSelects(result).getLast());
	}

	@Test
	void shouldIgnoreDurationDistinctKeysLikeExistingBackend() {
		CommonAggregationSelect<?> result = converter.convert(
				new DurationSumAggregation(new DateColumns.Pair(START, END), List.of(PERSON)), CONTEXT);
		assertEquals(List.of(
				"coalesce(\"events\".\"start_date\", \"minimum_date\") as \"event-count_start\"",
				"coalesce(add_days(\"events\".\"end_date\", 1), \"maximum_date\") as \"event-count_end\""
		), renderRootSelects(result));
		assertEquals("event-count-interval_packing_selects", result.getAdditionalPredecessor().orElseThrow().getCteName());
	}

	@Test
	void shouldRequireDialectSupportForPhysicalRangeColumns() {
		assertThrows(UnsupportedOperationException.class, () -> converter.convert(
				new DurationSumAggregation(new DateColumns.Single(column("range", MajorTypeId.DATE_RANGE)), List.of()), CONTEXT
		));
	}

	private static String render(Field<?> field) {
		return render(field, SQLDialect.POSTGRES);
	}

	private static String render(Field<?> field, SQLDialect dialect) {
		return DSL.using(dialect).renderInlined(DSL.select(field)).substring("select ".length()).toLowerCase(Locale.ROOT);
	}

	private static ResolvedColumn column(String name, MajorTypeId type) {
		return new ResolvedColumn("events." + name, TABLE, name, type, true);
	}

	private static final class TestDialect implements TranslatorDialect {

		@Override
		public Field<Integer> dateDistance(ChronoUnit unit, Field<Date> start, Field<Date> end) {
			return DSL.function("date_distance", Integer.class, DSL.inline(unit.name()), start, end);
		}

		@Override
		public Field<Date> addDays(Field<Date> date, Field<Integer> days) {
			return DSL.function("add_days", Date.class, date, days);
		}

		@Override
		public Field<String> yearQuarter(Field<Date> date) {
			return DSL.function("year_quarter", String.class, date);
		}

		@Override
		public Field<Integer> year(Field<Date> date) {
			return DSL.function("year", Integer.class, date);
		}

		@Override
		public Field<Date> quarterStart(Field<Date> date) {
			return DSL.function("quarter_start", Date.class, date);
		}

		@Override
		public Field<Date> nextQuarterStart(Field<Date> date) {
			return DSL.function("next_quarter_start", Date.class, date);
		}

		@Override
		public Field<Date> minimumDate() {
			return field(name("minimum_date"), Date.class);
		}

		@Override
		public Field<Date> maximumDate() {
			return field(name("maximum_date"), Date.class);
		}

		@Override
		public <T> Field<T> anyValue(Field<T> value) {
			return value;
		}

		@Override
		public Field<?> renderDateRange(Field<Date> start, Field<Date> end) {
			return field(name("rendered_range"), Object.class);
		}

		@Override
		public Field<?> aggregateDateRanges(Field<Date> start, Field<Date> end) {
			return field(name("aggregated_ranges"), Object.class);
		}

		@Override
		public int getNameMaxLength() {
			return 128;
		}
	}
}

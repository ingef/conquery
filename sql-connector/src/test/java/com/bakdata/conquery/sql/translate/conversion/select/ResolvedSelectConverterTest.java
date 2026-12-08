package com.bakdata.conquery.sql.translate.conversion.select;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.forms.util.IndexSelector;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.operation.aggregation.FlagsAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.range.SubstringRange;
import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.conversion.select.SelectConversionContext.ConceptColumnSource;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.clickhouse.ClickhouseTranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ResolvedSelectConverterTest {

	private static final ResolvedColumn VALUE = new ResolvedColumn("events.value", SqlTable.of("events", "events"), "value", MajorTypeId.STRING, true);
	private final ResolvedSelectConverter converter = new ResolvedSelectConverter();

	@Test
	void shouldRejectMissingSelectRegistration() {
		assertThrows(IllegalStateException.class, () -> converter.convert(new UnsupportedSelect("value"), context()));
	}

	@Test
	void shouldProjectExistsForConnectorAndConceptConversions() {
		final ConnectorSqlSelects connector = converter.convert(new BuiltInSelects.Exists("exists"), context());
		final ConceptSqlSelects concept = converter.conceptSelect(new BuiltInSelects.Exists("exists"), context());

		assertEquals("1 as \"value\"", render(connector.getFinalSelects().getFirst().toFields().getFirst()));
		assertEquals("1 as \"value\"", render(concept.getFinalSelects().getFirst().toFields().getFirst()));
		assertEquals(List.of(), connector.getFinalSelects().getFirst().requiredColumns());
		assertEquals(1, connector.getFinalSelects().size());
		assertEquals(1, concept.getFinalSelects().size());
		assertTrue(connector.getPreprocessingSelects().isEmpty());
		assertTrue(connector.getAdditionalPredecessor().isEmpty());
	}

	@Test
	void shouldSelfUnionOneConceptValueColumn() {
		final ConceptSqlSelects result = converter.conceptSelect(new BuiltInSelects.ConceptValues("value", List.of(VALUE)), context());
		final QueryStep union = result.getAdditionalPredecessor().orElseThrow().getPredecessors().getFirst();
		assertEquals(1, union.getUnion().size());
		assertFalse(union.isUnionAll());
	}

	@Test
	void shouldRenderConceptValuesAsClickhouseArrays() {
		final String sql = renderConceptValues(new ClickhouseTranslatorDialect(), SQLDialect.CLICKHOUSE, false);
		assertTrue(sql.contains("groupArray("), sql);
	}

	@Test
	void shouldKeepDelimitedConceptValuesOnHana() {
		final String sql = renderConceptValues(new HanaTranslatorDialect(), SQLDialect.DEFAULT, false);
		assertTrue(sql.toLowerCase(Locale.ROOT).contains("string_agg("), sql);
		assertTrue(sql.contains(String.valueOf((char) 31)), sql);
		assertEquals(sql, renderConceptValues(new HanaTranslatorDialect(), SQLDialect.DEFAULT, true));
	}

	private String renderConceptValues(TranslatorDialect dialect, SQLDialect sqlDialect, boolean asIds) {
		final SelectConversionContext base = context();
		final SelectConversionContext context = new SelectConversionContext(
				dialect, base.nameGenerator(), base.tables(), base.ids(), base.validityDate(), base.alias());
		final ConceptSqlSelects result = converter.conceptSelect(new BuiltInSelects.ConceptValues("value", List.of(VALUE), asIds), context);
		final QueryStep aggregate = result.getAdditionalPredecessor().orElseThrow();
		return DSL.using(sqlDialect).renderInlined(DSL.select(aggregate.getSelects().getSqlSelects().getFirst().toFields()));
	}

	@Test
	void shouldUsePreparedConceptIdExpressionForConnectorPreprocessing() {
		final ConceptColumnSource source = new ConceptColumnSource(
				"events",
				DSL.table(DSL.name("events")),
				DSL.coalesce(DSL.field(DSL.name("concept_ids", "resolved_id"), Integer.class), DSL.inline(0)),
				List.of()
		);
		final ConnectorSqlSelects result = converter.convert(
				new BuiltInSelects.ConceptValues("value", List.of(VALUE)),
				context(List.of(source))
		);

		assertEquals("coalesce(\"concept_ids\".\"resolved_id\", 0) as \"value\"",
				render(result.getPreprocessingSelects().getFirst().toFields().getFirst()));
	}

	@Test
	void shouldUsePreparedConceptIdJoinForUnconvertedConceptConnector() {
		final Table<Record> events = DSL.table(DSL.name("events"));
		final Table<Record> mapping = DSL.table(DSL.name("concept_ids"));
		final Table<Record> sourceTable = events.leftJoin(mapping).on(
				DSL.field(DSL.name("events", "value")).eq(DSL.field(DSL.name("concept_ids", "value")))
		);
		final Condition rawValuePresent = DSL.field(DSL.name("events", "value")).isNotNull();
		final ConceptColumnSource source = new ConceptColumnSource(
				"events",
				sourceTable,
				DSL.coalesce(DSL.field(DSL.name("concept_ids", "resolved_id"), Integer.class), DSL.inline(0)),
				List.of(rawValuePresent)
		);
		final ConceptSqlSelects result = converter.conceptSelect(
				new BuiltInSelects.ConceptValues("value", List.of(VALUE)),
				context(List.of(source))
		);
		final QueryStep union = result.getAdditionalPredecessor().orElseThrow().getPredecessors().getFirst();

		assertTrue(DSL.using(SQLDialect.POSTGRES).renderInlined(union.getFromTables().getFirst()).toLowerCase(Locale.ROOT)
				.contains("left outer join \"concept_ids\""));
		assertEquals(List.of(rawValuePresent), union.getConditions());
		assertEquals("cast(coalesce(\"concept_ids\".\"resolved_id\", 0) as varchar) as \"value\"",
				render(union.getSelects().getSqlSelects().getFirst().toFields().getFirst()));
	}

	@Test
	void shouldKeepPreparedSourcesDistinctForDuplicateConceptColumns() {
		final ConceptColumnSource firstSource = new ConceptColumnSource(
				"events",
				DSL.table(DSL.name("events")).leftJoin(DSL.table(DSL.name("concept_ids_a"))).on(DSL.trueCondition()),
				DSL.field(DSL.name("concept_ids_a", "resolved_id"), Integer.class),
				List.of()
		);
		final ConceptColumnSource secondSource = new ConceptColumnSource(
				"events",
				DSL.table(DSL.name("events")).leftJoin(DSL.table(DSL.name("concept_ids_b"))).on(DSL.trueCondition()),
				DSL.field(DSL.name("concept_ids_b", "resolved_id"), Integer.class),
				List.of()
		);
		final ConceptSqlSelects result = converter.conceptSelect(
				new BuiltInSelects.ConceptValues("value", List.of(VALUE, VALUE)),
				context(List.of(firstSource, secondSource))
		);
		final QueryStep union = result.getAdditionalPredecessor().orElseThrow().getPredecessors().getFirst();

		assertTrue(DSL.using(SQLDialect.POSTGRES).renderInlined(union.getFromTables().getFirst()).contains("concept_ids_a"));
		assertTrue(DSL.using(SQLDialect.POSTGRES).renderInlined(union.getUnion().getFirst().getFromTables().getFirst()).contains("concept_ids_b"));
	}

	@Test
	void shouldDispatchDateUnionToIntervalPacking() {
		final ResolvedColumn date = new ResolvedColumn("events.date", VALUE.table(), "date", MajorTypeId.DATE, true);
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.DateUnion("value", new DateColumns.Single(date)), context());
		assertEquals("value-interval_packing_selects", result.getAdditionalPredecessor().orElseThrow().getCteName());
		assertEquals(2, result.getPreprocessingSelects().size());
		assertTrue(result.getAggregationSelects().isEmpty());
	}

	@Test
	void shouldKeepEventDatesInEventBranch() {
		final SelectConversionContext base = context();
		final ColumnDateRange dates = ColumnDateRange.of(DSL.field(DSL.name("start"), Date.class), DSL.field(DSL.name("end"), Date.class));
		final SelectConversionContext context = new SelectConversionContext(base.dialect(), base.nameGenerator(), base.tables(), base.ids(), Optional.of(dates), base.alias());
		for (final ResolvedSelect operation : List.of(new BuiltInSelects.EventDateUnion("value"), new BuiltInSelects.EventDurationSum("value"))) {
			final ConnectorSqlSelects result = converter.convert(operation, context);
			assertEquals(1, result.getEventDateSelects().size());
			assertTrue(result.getAggregationSelects().isEmpty());
		}
	}

	@Test
	void shouldSelectQuarterFromSampledValidityDateForConnectorAndConcept() {
		final SelectConversionContext base = context();
		final ColumnDateRange dates = ColumnDateRange.of(
				DSL.field(DSL.name("validity", "start"), Date.class),
				DSL.field(DSL.name("validity", "end"), Date.class));
		final SelectConversionContext context = new SelectConversionContext(
				new HanaTranslatorDialect(), base.nameGenerator(), base.tables(), base.ids(), Optional.of(dates), base.alias());
		final BuiltInSelects.Quarter select = new BuiltInSelects.Quarter("value", IndexSelector.EARLIEST);

		final String connectorSql = render(converter.convert(select, context).getEventDateSelects().getFirst().toFields().getFirst());
		final String conceptSql = render(converter.conceptSelect(select, context).getEventDateSelects().getFirst().toFields().getFirst());

		assertTrue(connectorSql.contains("quarter("), connectorSql);
		assertTrue(conceptSql.contains("quarter("), conceptSql);
	}

	@Test
	void shouldCompileFlagsThroughAggregation() {
		final ResolvedColumn flag = new ResolvedColumn("events.flag", VALUE.table(), "flag", MajorTypeId.BOOLEAN, true);
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Aggregation("value", new FlagsAggregation(Map.of("A", flag))), context());
		assertEquals(1, result.getAggregationSelects().size());
		assertTrue(render(result.getAggregationSelects().getFirst().toFields().getFirst()).contains("then 'a'"));
	}

	@Test
	void shouldCompileDateDistanceMinimum() {
		final ResolvedColumn date = new ResolvedColumn("events.date", VALUE.table(), "date", MajorTypeId.DATE, true);
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.DateDistance("value", date, ChronoUnit.YEARS, LocalDate.of(2020, 6, 15)), context());
		assertEquals("min(\"preprocessing\".\"value\") as \"value\"", render(result.getAggregationSelects().getFirst().toFields().getFirst()));
	}

	@Test
	void shouldUseInclusiveStratificationEndForDateDistance() {
		final SelectConversionContext base = context();
		final ResolvedColumn date = new ResolvedColumn("events.date", VALUE.table(), "date", MajorTypeId.DATE, true);
		final ColumnDateRange stratificationDate = ColumnDateRange.of(
				DSL.field(DSL.name("window", "start"), Date.class),
				DSL.field(DSL.name("window", "end"), Date.class)
		);
		final SelectConversionContext context = new SelectConversionContext(
				base.dialect(), base.nameGenerator(), base.tables(), base.ids(), base.validityDate(),
				Optional.of(stratificationDate), base.alias(), base.conceptColumnTables(), base.conceptColumnSources()
		);

		final ConnectorSqlSelects result = converter.convert(
				new BuiltInSelects.DateDistance("value", date, ChronoUnit.YEARS, LocalDate.of(2020, 6, 15)),
				context
		);

		assertEquals(
				"date_distance(\"events\".\"date\", add_days(\"window\".\"end\", -1)) as \"value\"",
				render(result.getPreprocessingSelects().getFirst().toFields().getFirst())
		);
	}

	@Test
	void shouldConvertDistinctWithEventFilteringAndOrderedStringAggregation() {
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Values("value", VALUE, BuiltInSelects.ValueOperation.DISTINCT, Optional.empty()), context());
		final QueryStep aggregation = result.getAdditionalPredecessor().orElseThrow();
		final QueryStep distinct = aggregation.getPredecessors().getFirst();
		assertTrue(distinct.isSelectDistinct());
		assertEquals("value-distinct", distinct.getCteName());
		assertEquals("\"preprocessing\".\"value\"", render(distinct.getSelects().getSqlSelects().getFirst().toFields().getFirst()));
		assertTrue(result.getAggregationSelects().isEmpty());
		assertTrue(render(aggregation.getSelects().getSqlSelects().getFirst().toFields().getFirst()).contains("string_agg("));
	}

	@Test
	void shouldKeepFirstAndLastWindowAliasesWithinTheDialectLimit() {
		final int limit = 127;
		final SelectConversionContext base = context();
		final SelectConversionContext longAlias = new SelectConversionContext(
				base.dialect(), new SqlNameGenerator(limit), base.tables(), base.ids(), Optional.empty(), "x".repeat(limit)
		);
		for (final BuiltInSelects.ValueOperation operation : List.of(BuiltInSelects.ValueOperation.FIRST, BuiltInSelects.ValueOperation.LAST)) {
			final ConnectorSqlSelects result = converter.convert(
					new BuiltInSelects.Values("value", VALUE, operation, Optional.empty()), longAlias
			);
			final String windowAlias = result.getPreprocessingSelects().getLast().toFields().getFirst().getName();
			assertTrue(windowAlias.length() <= limit, windowAlias);
		}
	}

	@Test
	void shouldRankFirstAndLastNonNullSubstringValues() {
		for (final BuiltInSelects.ValueOperation operation : List.of(BuiltInSelects.ValueOperation.FIRST, BuiltInSelects.ValueOperation.LAST)) {
			final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Values("value", VALUE, operation, Optional.of(SubstringRange.between(2, 5))), context());
			assertEquals("substring(\"events\".\"value\", 3, 3) as \"value\"", render(result.getPreprocessingSelects().getFirst().toFields().getFirst()));
			final String ranking = render(result.getPreprocessingSelects().getLast().toFields().getFirst());
			assertTrue(ranking.contains("substring(\"events\".\"value\", 3, 3) is null"), ranking);
			assertTrue(result.getAdditionalPredecessor().isEmpty());
			final String selection = render(result.getAggregationSelects().getFirst().toFields().getFirst());
			assertTrue(selection.contains("\"preprocessing\".\"value-row-number\" = 1"), selection);
			assertEquals(1, result.getFinalSelects().size());
		}
	}

	@Test
	void shouldPreserveOpenSubstringBounds() {
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Values("value", VALUE, BuiltInSelects.ValueOperation.FIRST,
				Optional.of(SubstringRange.from(2))), context());
		assertEquals("substring(\"events\".\"value\", 3) as \"value\"", render(result.getPreprocessingSelects().getFirst().toFields().getFirst()));
	}

	@Test
	void shouldAggregateDistinctSumDuringConnectorGrouping() {
		final ResolvedColumn amount = new ResolvedColumn("events.amount", VALUE.table(), "amount", MajorTypeId.INTEGER, true);
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Aggregation("value", new SumAggregation(amount, Optional.empty(), List.of(VALUE))), context());
		assertTrue(result.getAdditionalPredecessor().isEmpty());
		assertEquals(1, result.getAggregationSelects().size());
		assertEquals("\"aggregation\".\"value\"", render(result.getFinalSelects().getFirst().toFields().getFirst()));
	}

	@Test
	void shouldConvertRandomWithoutApplyingSubstring() {
		final ConnectorSqlSelects result = converter.convert(new BuiltInSelects.Values("value", VALUE, BuiltInSelects.ValueOperation.RANDOM,
				Optional.of(SubstringRange.from(2))), context());
		assertEquals("\"events\".\"value\"", render(result.getPreprocessingSelects().getFirst().toFields().getFirst()));
		assertEquals("random_value(\"preprocessing\".\"value\") as \"value\"", render(result.getAggregationSelects().getFirst().toFields().getFirst()));
	}

	private static SelectConversionContext context() {
		return context(List.of());
	}

	private static SelectConversionContext context(List<SelectConversionContext.ConceptColumnSource> conceptColumnSources) {
		return new SelectConversionContext(new TestDialect(), new SqlNameGenerator(127),
				new SqlTables("events", Map.of(ConceptCteStep.PREPROCESSING, "preprocessing", ConceptCteStep.AGGREGATION_SELECT, "aggregation"),
						Map.of(ConceptCteStep.AGGREGATION_SELECT, ConceptCteStep.PREPROCESSING, ConceptCteStep.AGGREGATION_FILTER, ConceptCteStep.AGGREGATION_SELECT)),
				new SqlIdColumns(DSL.field(DSL.name("events", "id"), String.class)), Optional.empty(), "value", Map.of(), conceptColumnSources);
	}

	private static String render(Field<?> field) {
		return DSL.using(SQLDialect.POSTGRES).renderInlined(DSL.select(field)).substring("select ".length()).toLowerCase(Locale.ROOT);
	}

	private static class TestDialect implements TranslatorDialect {
		@Override
		public org.jooq.Condition orAgg(Field<Boolean> field) {
			return DSL.max(field.cast(Integer.class)).gt(0);
		}

		@Override
		public Field<?> arrayOut(List<Field<String>> fields) {
			return DSL.array(fields);
		}

		@Override
		public Field<Integer> dateDistance(ChronoUnit unit, Field<Date> start, Field<Date> end) {
			return DSL.function("date_distance", Integer.class, start, end);
		}

		@Override
		public Field<Integer> dateDistance(ChronoUnit unit, Field<Date> start, LocalDate end) {
			return dateDistance(unit, start, DSL.inline(Date.valueOf(end)));
		}

		@Override
		public Field<Date> addDays(Field<Date> date, Field<Integer> days) {
			return DSL.function("add_days", Date.class, date, days);
		}

		@Override
		public Field<String> castToString(Field<?> field) {
			return field.cast(String.class);
		}

		@Override
		public Field<Integer> castToInteger(Field<?> field) {
			return field.cast(Integer.class);
		}

		@Override
		public Field<String> stringAggregation(Field<String> field, Field<String> delimiter, List<Field<?>> order) {
			return DSL.field("string_agg({0}, {1} {2})", String.class, field, delimiter, DSL.orderBy(order));
		}

		@Override
		public Field<Date> minimumDate() {
			return DSL.field("minimum_date", Date.class);
		}

		@Override
		public Field<Date> maximumDate() {
			return DSL.field("maximum_date", Date.class);
		}

		@Override
		public <T> Field<T> anyValue(Field<T> field) {
			return field;
		}

		@Override
		public <T> Field<T> random(Field<T> field) {
			return DSL.function("random_value", field.getDataType(), field);
		}

		@Override
		public Field<?> renderDateRange(Field<Date> start, Field<Date> end) {
			return start;
		}

		@Override
		public Field<?> aggregateDateRanges(Field<Date> start, Field<Date> end) {
			return start;
		}

		@Override
		public int getNameMaxLength() {
			return 127;
		}
	}

	private record UnsupportedSelect(String name) implements ResolvedSelect {
	}
}

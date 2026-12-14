package com.bakdata.conquery.sql.translate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.forms.util.IndexSelector;
import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.models.types.ResultType;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingSelection;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingSource;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingTable;
import com.bakdata.conquery.sql.model.ResolvedQuery;
import com.bakdata.conquery.sql.model.node.AllEntitiesNode;
import com.bakdata.conquery.sql.model.node.AndNode;
import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.node.DateRestrictionNode;
import com.bakdata.conquery.sql.model.node.ExternalEntity;
import com.bakdata.conquery.sql.model.node.ExternalNode;
import com.bakdata.conquery.sql.model.node.NegationNode;
import com.bakdata.conquery.sql.model.node.OrNode;
import com.bakdata.conquery.sql.model.node.QueryNode;
import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.range.NumberRange;
import com.bakdata.conquery.sql.model.result.ResultColumn;
import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.model.schema.EntitySchema;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.ResolvedConnector;
import com.bakdata.conquery.sql.model.schema.ResolvedValidityDate;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.clickhouse.ClickhouseTranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.ResolvedQueryStepTranslator;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.junit.jupiter.api.Test;

class DefaultSqlTranslatorTest {

	private static final SqlTable ENTITIES = SqlTable.of("entities", "catalog", "entities");
	private static final ResolvedColumn ENTITY_ID = new ResolvedColumn(
			"entity-id", ENTITIES, "person_id", MajorTypeId.STRING, false
	);

	@Test
	void shouldCompileAllEntitiesWithOrderedColumnMetadata() {
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new AllEntitiesNode(),
				false,
				List.of()
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("\"catalog\".\"entities\""));
		assertEquals(List.of(new TranslatedColumn(
				"entity-id", "person_id", ResultType.Primitive.STRING, ColumnRole.ENTITY_ID
		)), compiled.columns());
	}

	@Test
	void shouldCompileAResolvedConceptThroughTheConnectorPipeline() {
		SqlTable events = SqlTable.of("events", "catalog", "events");
		ResolvedConnector connector = new ResolvedConnector(
				"claims",
				events,
				new ResolvedColumn("events.entity-id", events, "person_id", MajorTypeId.STRING, false),
				Optional.empty(),
				new ResolvedValidityDate.None(),
				List.of(),
				List.of(),
				List.of()
		);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode(
						"diagnosis",
						List.of(connector),
						List.of(new BuiltInSelects.Exists("Diagnosis exists")),
						DateAggregationAction.BLOCK
				),
				false,
				List.of(new ResultColumn("diagnosis.exists", ResultType.Primitive.BOOLEAN))
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("concept_diagnosis_claims-0-preprocessing"));
		assertEquals("diagnosis_exists-1", compiled.columns().get(1).sqlAlias());
		assertEquals("diagnosis.exists", compiled.columns().get(1).outputId());
	}

	@Test
	void shouldComputeOneDistinctSumForTheFilterAndSelect() {
		final ResolvedColumn amount = new ResolvedColumn("amount", ENTITIES, "amount", MajorTypeId.INTEGER, true);
		final ResolvedConnector connector = new ResolvedConnector(
				"claims", ENTITIES, ENTITY_ID, Optional.empty(), new ResolvedValidityDate.None(),
				List.of(new BuiltInFilters.AggregationRange("minimum total",
						new SumAggregation(amount, Optional.empty(), List.of(amount)), NumberRange.atLeast(10))),
				List.of(new BuiltInSelects.Aggregation("total", new SumAggregation(amount, Optional.empty(), List.of(amount)))),
				List.of());
		final ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode("claims", List.of(connector), List.of(), DateAggregationAction.BLOCK),
				false,
				List.of(new ResultColumn("total", ResultType.Primitive.INTEGER)));

		final TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());
		final String sql = compiled.sql();

		assertEquals(1, Pattern.compile("\\bsum\\(").matcher(sql).results().count(), sql);
		assertEquals(1, Pattern.compile("\\brow_number\\(").matcher(sql).results().count(), sql);
		assertTrue(sql.contains("-group_select\".\"minimum_total-1\" >= 10"), sql);
		assertFalse(sql.contains("join_branches"), sql);
		assertProjectionAlias(sql, "minimum_total-1", "total-1");
		assertEquals("total-1", compiled.columns().get(1).sqlAlias());
	}

	@Test
	void shouldShareANativeDistinctCountOnHana() {
		assertSharedDistinctCount(new HanaTranslatorDialect(), SQLDialect.DEFAULT, "\\bcount\\(distinct\\s");
	}

	@Test
	void shouldShareANativeDistinctCountOnClickhouse() {
		assertSharedDistinctCount(new ClickhouseTranslatorDialect(), SQLDialect.CLICKHOUSE, "\\buniqExact\\(");
	}

	private static void assertSharedDistinctCount(TranslatorDialect dialect, SQLDialect sqlDialect, String countPattern) {
		final ResolvedColumn code = new ResolvedColumn("code", ENTITIES, "code", MajorTypeId.STRING, true);
		final ResolvedConnector connector = new ResolvedConnector(
				"claims", ENTITIES, ENTITY_ID, Optional.empty(), new ResolvedValidityDate.None(),
				List.of(new BuiltInFilters.AggregationRange("minimum count",
						new CountAggregation(code, List.of(code)), NumberRange.atLeast(2))),
				List.of(new BuiltInSelects.Aggregation("code count", new CountAggregation(code, List.of(code)))),
				List.of());
		final ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode("claims", List.of(connector), List.of(), DateAggregationAction.BLOCK),
				false,
				List.of(new ResultColumn("code-count", ResultType.Primitive.INTEGER)));

		final TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(sqlDialect)).translate(query, dialect);
		final String sql = compiled.sql();

		assertEquals(1, Pattern.compile(countPattern).matcher(sql).results().count(), sql);
		assertFalse(Pattern.compile("\\brow_number\\s*\\(", Pattern.CASE_INSENSITIVE).matcher(sql).find(), sql);
		assertTrue(sql.contains("\"minimum_count-1\" >= 2"), sql);
		assertProjectionAlias(sql, "minimum_count-1", "code_count-1");
		assertEquals("code_count-1", compiled.columns().get(1).sqlAlias());
	}

	private static void assertProjectionAlias(String sql, String source, String alias) {
		final String projection = "\"%s\"\\s+(?:as\\s+)?\"%s\"".formatted(Pattern.quote(source), Pattern.quote(alias));
		assertTrue(Pattern.compile(projection).matcher(sql).find(), sql);
	}

	@Test
	void shouldPlanIntervalPackingForQuarterSelects() {
		final SqlTable events = SqlTable.of("table", "table");
		final ResolvedColumn primaryId = new ResolvedColumn(
				"table.primary-id", events, "pid", MajorTypeId.STRING, false
		);
		final ResolvedColumn eventDate = new ResolvedColumn(
				"table.datum", events, "datum", MajorTypeId.DATE, true
		);
		final ResolvedConnector connector = new ResolvedConnector(
				"connector",
				events,
				primaryId,
				Optional.empty(),
				new ResolvedValidityDate.Point(eventDate),
				List.of(),
				List.of(new BuiltInSelects.Quarter("select", IndexSelector.LATEST)),
				List.of()
		);
		final ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(primaryId),
				new ConceptNode(
						"concept",
						List.of(connector),
						List.of(new BuiltInSelects.Quarter("earliest-quarter", IndexSelector.EARLIEST)),
						DateAggregationAction.MERGE
				),
				false,
				List.of(
						new ResultColumn("result-0", ResultType.Primitive.STRING),
						new ResultColumn("result-1", ResultType.Primitive.STRING)
				)
		);

		final TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new ClickhouseTranslatorDialect());

		assertFalse(compiled.sql().contains("\"\" as ("), compiled.sql());
		assertTrue(compiled.sql().contains("concept_concept_connector-0-interval_packing_selects"), compiled.sql());
		assertTrue(compiled.sql().contains("concept_concept-1-interval_packing_selects"), compiled.sql());
	}

	@Test
	void shouldKeepRawConceptValuesWhenAlsoResolvingConceptIds() {
		SqlTable events = SqlTable.of("events", "catalog", "events");
		ResolvedColumn conceptColumn = new ResolvedColumn(
				"events.diagnosis", events, "diagnosis", MajorTypeId.STRING, true
		);
		ConceptIdMappingSource mappingSource = new ConceptIdMappingSource(
				new ConceptIdMappingTable(
						DSL.name("diagnosis_ids"),
						List.of(DSL.field(DSL.name("code"), SQLDataType.VARCHAR)),
						List.of()
				),
				Map.of("code", DSL.field(DSL.name("events", "diagnosis"), String.class))
		);
		ResolvedConnector connector = new ResolvedConnector(
				"claims",
				events,
				new ResolvedColumn("events.entity-id", events, "person_id", MajorTypeId.STRING, false),
				Optional.empty(),
				new ResolvedValidityDate.None(),
				List.of(),
				List.of(),
				List.of(),
				Optional.of(new ConceptIdMappingSelection(mappingSource, Set.of(4, 7), false, true, 0)),
				Optional.of(conceptColumn)
		);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode(
						"diagnosis",
						List.of(connector),
						List.of(new BuiltInSelects.ConceptValues("concept ids", List.of(conceptColumn), true),
								new BuiltInSelects.ConceptValues("raw values", List.of(conceptColumn), false)),
						DateAggregationAction.BLOCK
				),
				false,
				List.of(new ResultColumn("concept-ids", new ResultType.ListT(ResultType.Primitive.STRING)),
						new ResultColumn("raw-values", new ResultType.ListT(ResultType.Primitive.STRING)))
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(
				compiled.sql().contains("\"diagnosis_ids\".\"resolved_id\" in (4, 7)")
						|| compiled.sql().contains("\"diagnosis_ids\".\"resolved_id\" in (7, 4)"),
				compiled.sql()
		);
		assertTrue(compiled.sql().contains("coalesce(\"diagnosis_ids\".\"resolved_id\", 0)"), compiled.sql());
		final String preprocessingProjection = compiled.sql().substring(0, compiled.sql().indexOf(" from "));
		assertTrue(preprocessingProjection.contains("\"events\".\"diagnosis\""), compiled.sql());
		assertEquals("concept-ids", compiled.columns().get(1).outputId());
		assertEquals("raw-values", compiled.columns().get(2).outputId());
	}

	@Test
	void shouldKeepConceptValueSourcesSeparateForConnectorsSharingOneTable() {
		final SqlTable events = SqlTable.of("events", "catalog", "events");
		final ResolvedColumn conceptColumn = new ResolvedColumn(
				"events.diagnosis", events, "diagnosis", MajorTypeId.STRING, true);
		final ResolvedColumn outpatientColumn = new ResolvedColumn(
				"events.outpatient_diagnosis", events, "outpatient_diagnosis", MajorTypeId.STRING, true);
		final ResolvedColumn primary = new ResolvedColumn(
				"events.entity-id", events, "person_id", MajorTypeId.STRING, false);
		final ResolvedConnector first = new ResolvedConnector(
				"inpatient", events, primary, Optional.empty(), new ResolvedValidityDate.None(),
				List.of(), List.of(), List.of(), Optional.empty(), Optional.of(conceptColumn));
		final ResolvedConnector second = new ResolvedConnector(
				"outpatient", events, primary, Optional.empty(), new ResolvedValidityDate.None(),
				List.of(), List.of(), List.of(), Optional.empty(), Optional.of(outpatientColumn));
		final ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode("diagnosis", List.of(first, second),
						List.of(new BuiltInSelects.ConceptValues(
								"raw values", List.of(conceptColumn, outpatientColumn), false)),
						DateAggregationAction.BLOCK),
				false,
				List.of(new ResultColumn("raw-values", new ResultType.ListT(ResultType.Primitive.STRING))));

		final TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("\"concept_diagnosis_inpatient-0-preprocessing\".\"diagnosis\""), compiled.sql());
		assertTrue(compiled.sql().contains("\"concept_diagnosis_outpatient-0-preprocessing\".\"outpatient_diagnosis\""), compiled.sql());
		assertTrue(compiled.sql().contains("\"events\".\"outpatient_diagnosis\""), compiled.sql());
	}

	@Test
	void shouldExposeASecondaryIdAsTheFirstResultColumn() {
		SqlTable events = SqlTable.of("events", "catalog", "events");
		ResolvedColumn secondaryId = new ResolvedColumn(
				"events.insurance-id", events, "insurance_id", MajorTypeId.STRING, false
		);
		ResolvedConnector connector = new ResolvedConnector(
				"claims", events,
				new ResolvedColumn("events.entity-id", events, "person_id", MajorTypeId.STRING, false),
				Optional.of(secondaryId), new ResolvedValidityDate.None(), List.of(), List.of(), List.of()
		);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode("diagnosis", List.of(connector), List.of(), DateAggregationAction.BLOCK),
				false,
				List.of(new ResultColumn("secondary-id", ResultType.Primitive.STRING))
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertEquals(ColumnRole.ENTITY_ID, compiled.columns().get(0).role());
		assertTrue(compiled.sql().contains("\"insurance_id\" is not null"), compiled.sql());
		assertFalse(compiled.sql().contains("join_branches"), compiled.sql());
		assertEquals(new TranslatedColumn(
				"secondary-id", "secondary_id", ResultType.Primitive.STRING, ColumnRole.RESULT
		), compiled.columns().get(1));
	}

	@Test
	void shouldKeepDatePredicatesWithoutPackingExcludedEvents() {
		final ConceptNode events = datedConcept("claims");
		final DateRange bounds = DateRange.closed(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31));
		final String sql = datedSql(new NegationNode(new DateRestrictionNode(bounds, events)));

		assertTrue(sql.contains("\"event_date\" is not null"), sql);
		assertTrue(sql.contains("2020-01-01"), sql);
		assertTrue(sql.contains("2020-12-31") || sql.contains("2021-01-01"), sql);
		assertTrue(sql.contains("left outer join"), sql);
		assertTrue(sql.contains("\"primary_id\" is null"), sql);
		assertFalse(sql.contains("previous_end"), sql);
		assertFalse(sql.contains("interval_complete"), sql);
		assertFalse(sql.contains("join_branches"), sql);
	}

	@Test
	void shouldReadOnlyPositiveDatesForAnAntiJoinButInvertDatesForOr() {
		final List<QueryNode> operands = List.of(datedConcept("included"), new NegationNode(
				datedConcept("excluded"), DateAggregationAction.NEGATE));
		final String and = datedSql(new AndNode(operands, DateAggregationAction.INTERSECT, false));
		assertTrue(and.contains("included-0-interval_complete"), and);
		assertFalse(and.contains("excluded-1-interval_complete"), and);
		assertTrue(and.contains("left outer join"), and);

		final String or = datedSql(new OrNode(operands, DateAggregationAction.MERGE, false));
		assertTrue(or.contains("excluded-1-interval_complete"), or);
		assertTrue(or.contains("inverted_dates"), or);
		assertFalse(or.contains("membership-source"), or);
	}

	@Test
	void shouldPreserveIntersectionFilteringInsideNegation() {
		final AndNode intersection = new AndNode(List.of(datedConcept("a"), datedConcept("b")),
				DateAggregationAction.INTERSECT, false);
		final String sql = datedSql(new NegationNode(intersection));
		assertTrue(sql.contains("interval_complete"), sql);
		assertTrue(sql.contains("greatest("), sql);
		assertTrue(sql.contains("least("), sql);
	}

	@Test
	void shouldOrderFirstAndLastValuesWithoutPackingNegatedEvents() {
		final SqlTable events = SqlTable.of("events", "catalog", "events");
		final ResolvedColumn value = new ResolvedColumn("value", events, "value", MajorTypeId.STRING, true);
		for (final BuiltInSelects.ValueOperation operation : List.of(BuiltInSelects.ValueOperation.FIRST, BuiltInSelects.ValueOperation.LAST)) {
			final ResolvedSelect select = new BuiltInSelects.Values("value", value, operation, Optional.empty());
			final ConceptNode concept = new ConceptNode("events", List.of(connectorWithEventDate("events", events, select)),
					List.of(), DateAggregationAction.MERGE);
			final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), new NegationNode(concept), true,
					List.of(new ResultColumn("dates", ResultType.Primitive.DATE_RANGE), new ResultColumn("value", ResultType.Primitive.STRING)));
			final String sql = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect()).sql();
			assertTrue(sql.contains("row_number() over"), sql);
			assertTrue(sql.substring(sql.indexOf("order by"), sql.indexOf(" from ")).contains("\"event_date\""), sql);
			assertFalse(sql.contains("interval_complete"), sql);
			assertFalse(sql.contains("join_branches"), sql);
		}
	}

	@Test
	void shouldRetainIndependentDateUnionBranchWithoutPackingValidity() {
		final SqlTable events = SqlTable.of("events", "catalog", "events");
		final ResolvedColumn date = new ResolvedColumn("other", events, "other_date", MajorTypeId.DATE, true);
		final ResolvedSelect union = new BuiltInSelects.DateUnion("other_dates", new DateColumns.Single(date));
		final ConceptNode concept = new ConceptNode("events", List.of(connectorWithEventDate("claims", events, union)),
				List.of(), DateAggregationAction.MERGE);
		final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), concept, false,
				List.of(new ResultColumn("other_dates", new ResultType.ListT(ResultType.Primitive.DATE_RANGE))));
		final String sql = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect()).sql();

		assertTrue(sql.contains("interval_packing_selects"), sql);
		assertTrue(sql.contains("full outer join"), sql);
		assertFalse(sql.contains("claims-0-interval_complete"), sql);
		assertFalse(sql.contains("claims-0_validity_date"), sql);
	}

	private static ConceptNode datedConcept(String name) {
		return new ConceptNode(name, List.of(connectorWithEventDate(name, SqlTable.of(name, "catalog", name))),
				List.of(), DateAggregationAction.MERGE);
	}

	private static String datedSql(QueryNode root) {
		final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), root, true,
				List.of(new ResultColumn("dates", ResultType.Primitive.DATE_RANGE)));
		return new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect()).sql();
	}

	@Test
	void shouldAggregateMissingConnectorMarkersWithoutGroupingByThem() {
		final ResolvedConnector first = connectorWithEventDate("first", SqlTable.of("first", "catalog", "first"),
				new BuiltInSelects.Exists("found"));
		final ResolvedConnector second = connectorWithEventDate("second", SqlTable.of("second", "catalog", "second"));
		final String sql = markers(new ConceptNode("cases", List.of(first, second), List.of(), DateAggregationAction.BLOCK), "found").sql();

		assertTrue(sql.contains("full outer join"), sql);
		assertTrue(sql.contains("max(coalesce(\"OR-1\".\"found-1\", 0)) as \"found-1\""), sql);
		assertFalse(sql.contains("membership-source"), sql);
	}

	@Test
	void shouldKeepOriginalMarkersInOperandOrderForMixedNegation() {
		final List<QueryNode> operands = List.of(new NegationNode(markedConcept("excluded")), markedConcept("included"));
		for (final QueryNode logical : List.<QueryNode>of(
				new AndNode(operands, DateAggregationAction.BLOCK, true),
				new OrNode(operands, DateAggregationAction.BLOCK, true))) {
			final TranslatedQuery result = markers(logical, "excluded", "included", "logical");
			assertEquals(List.of("excluded-1", "included-1"), result.columns().stream()
					.skip(1).limit(2).map(TranslatedColumn::sqlAlias).toList());
			assertTrue(result.sql().contains("max(coalesce("), result.sql());
			assertFalse(result.sql().contains("membership-source"), result.sql());
		}
	}

	@Test
	void shouldRecoverPartialMatchesInsideANegatedConjunction() {
		final QueryNode both = new AndNode(List.of(markedConcept("a"), markedConcept("b")), DateAggregationAction.BLOCK, true);
		final TranslatedQuery result = markers(new NegationNode(both), "a", "b", "both");
		final String sql = result.sql();
		// The anti-join still determines the IDs. A-only and B-only matches need their own grouped inputs.
		assertTrue(sql.contains("\"primary_id\" is null"), sql);
		assertEquals(2, Pattern.compile(" as \"matched\"").matcher(sql).results().count(), sql);
		assertTrue(sql.contains("case when"), sql);
		assertTrue(sql.contains("\"a-1\", 0) = 1 and"), sql);
		assertTrue(sql.contains("\"b-1\", 0) = 1"), sql);
		assertEquals(List.of("a-1", "b-1"), result.columns().stream().skip(1).limit(2).map(TranslatedColumn::sqlAlias).toList());
	}

	@Test
	void shouldEvaluateNegativeSiblingsSeparatelyFromTheAntiJoin() {
		final List<QueryNode> negative = List.of(new NegationNode(markedConcept("a")), new NegationNode(markedConcept("b")));
		for (final QueryNode logical : List.<QueryNode>of(
				new AndNode(negative, DateAggregationAction.BLOCK, true),
				new OrNode(negative, DateAggregationAction.BLOCK, true))) {
			final String sql = markers(logical, "a", "b", "logical").sql();
			final int start = sql.lastIndexOf("case when");
			final int end = sql.lastIndexOf("then 1");
			assertTrue(start >= 0 && end > start, sql);
			final String expression = sql.substring(start, end);
			assertTrue(expression.contains(logical instanceof AndNode ? " and " : " or "), expression);
			assertTrue(expression.contains("\"a-1\"") && expression.contains("\"b-1\""), expression);
			assertTrue(expression.contains("not") || expression.contains("<>"), expression);
		}
	}

	@Test
	void shouldPreserveTheOriginalLeafMarkerUnderRootNegation() {
		final String sql = markers(new NegationNode(markedConcept("a")), "a").sql();
		assertTrue(sql.contains("\"primary_id\" is null"), sql);
		assertTrue(sql.contains("\"a-1\", 0)) as \"a-1\""), sql);
		assertFalse(sql.contains("membership-source"), sql);
	}

	@Test
	void shouldGroupPartialMatchesBySecondaryIdAndReuseLookupsForRepeatedMarkers() {
		final ResolvedColumn key = new ResolvedColumn("key", ENTITIES, "key", MajorTypeId.STRING, false);
		final ResolvedConnector connector = new ResolvedConnector("cases", ENTITIES, ENTITY_ID, Optional.of(key),
				new ResolvedValidityDate.None(), List.of(), List.of(), List.of());
		final ConceptNode repeated = new ConceptNode("cases", List.of(connector),
				List.of(new BuiltInSelects.Exists("case"), new BuiltInSelects.Exists("case")), DateAggregationAction.BLOCK);
		final AndNode partial = new AndNode(List.of(repeated, new AllEntitiesNode()), DateAggregationAction.BLOCK, false);
		final String sql = markers(new OrNode(List.of(partial, new AllEntitiesNode()), DateAggregationAction.BLOCK, false),
				"first", "second").sql();
		assertEquals(1, Pattern.compile(" as \"matched\"").matcher(sql).results().count(), sql);
		assertTrue(sql.contains("\"secondary_id\" = \"membership-source"), sql);
		assertTrue(sql.contains("\"case-1\", 0)") && sql.contains("\"case-2\", 0)"), sql);
	}

	@Test
	void shouldRebindNegativeFieldsAfterDateInversion() {
		final OrNode either = new OrNode(List.of(datedConcept("included"), new NegationNode(markedConcept("excluded"))),
				DateAggregationAction.MERGE, false);
		final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), either, true, List.of(
				new ResultColumn("dates", ResultType.Primitive.DATE_RANGE), new ResultColumn("excluded", ResultType.Primitive.BOOLEAN)));
		final String sql = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect()).sql();
		assertTrue(sql.contains("\"rows_left\".\"excluded-1\""), sql);
		assertTrue(sql.contains("\"rows_right\".\"excluded-1\""), sql);
		assertTrue(sql.contains("inverted_dates\".\"excluded-1\""), sql);
	}

	private static ConceptNode markedConcept(String name) {
		return new ConceptNode(name, List.of(connectorWithEventDate(name, SqlTable.of(name, "catalog", name))),
				List.of(new BuiltInSelects.Exists(name)), DateAggregationAction.MERGE);
	}

	private static TranslatedQuery markers(QueryNode node, String... columns) {
		final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), node, false,
				Arrays.stream(columns).map(name -> new ResultColumn(name, ResultType.Primitive.BOOLEAN)).toList());
		return new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect());
	}

	@Test
	void shouldKeepNestedNegationStickyLikeTheExistingBackend() {
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new NegationNode(new NegationNode(new AllEntitiesNode())),
				false,
				List.of()
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("all_ids-source-1_negated"));
	}

	@Test
	void shouldKeepExternalValuesInDeclaredOrderWhenJoiningLogicalBranches() {
		ExternalNode external = new ExternalNode(
				List.of(new ExternalEntity("person-1", List.of(), Map.of(
						"first value", List.of("a"),
						"second value", List.of("b")
				))),
				List.of("second value", "first value")
		);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new OrNode(List.of(new AllEntitiesNode(), external), DateAggregationAction.BLOCK, false),
				false,
				List.of(
						new ResultColumn("second", ResultType.Primitive.STRING),
						new ResultColumn("first", ResultType.Primitive.STRING)
				)
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("external_extra-source-3"));
		assertEquals(List.of("primary_id", "second_value", "first_value"),
				compiled.columns().stream().map(TranslatedColumn::sqlAlias).toList());
		assertEquals(List.of("entity-id", "second", "first"),
				compiled.columns().stream().map(TranslatedColumn::outputId).toList());
	}

	@Test
	void shouldKeepExcludedEventDatesLocalToTheirConnector() {
		final ResolvedConnector events = connectorWithEventDate("events", SqlTable.of("events", "catalog", "events"),
				new BuiltInSelects.EventDateUnion("event_dates"));
		final ConceptNode excluded = new ConceptNode("excluded", List.of(events), List.of(), DateAggregationAction.BLOCK);
		final OrNode root = new OrNode(List.of(excluded, datedConcept("included")), DateAggregationAction.MERGE, false);
		final ResolvedQuery query = new ResolvedQuery(new EntitySchema(ENTITY_ID), root, true, List.of(
				new ResultColumn("dates", ResultType.Primitive.DATE_RANGE),
				new ResultColumn("event_dates", new ResultType.ListT(ResultType.Primitive.DATE_RANGE))));
		final TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("events-0-interval_packing_selects"), compiled.sql());
		assertTrue(compiled.sql().contains("included-1-interval_complete"), compiled.sql());
		assertFalse(compiled.sql().contains("no_overlap"), compiled.sql());
		assertEquals(List.of("entity-id", "dates", "event_dates"),
				compiled.columns().stream().map(TranslatedColumn::outputId).toList());
	}

	@Test
	void shouldKeepValidityDateBeforeRepeatedConceptSelectsAcrossConnectors() {
		SqlTable claims = SqlTable.of("claims", "catalog", "claims");
		SqlTable prescriptions = SqlTable.of("prescriptions", "catalog", "prescriptions");
		ResolvedConnector first = new ResolvedConnector(
				"claims", claims,
				new ResolvedColumn("claims.entity-id", claims, "person_id", MajorTypeId.STRING, false),
				Optional.empty(),
				new ResolvedValidityDate.Point(new ResolvedColumn(
						"claims.date", claims, "event_date", MajorTypeId.DATE, true
				)),
				List.of(), List.of(), List.of()
		);
		ResolvedConnector second = new ResolvedConnector(
				"prescriptions", prescriptions,
				new ResolvedColumn("prescriptions.entity-id", prescriptions, "person_id", MajorTypeId.STRING, false),
				Optional.empty(),
				new ResolvedValidityDate.Point(new ResolvedColumn(
						"prescriptions.date", prescriptions, "event_date", MajorTypeId.DATE, true
				)),
				List.of(), List.of(), List.of()
		);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode(
						"events",
						List.of(first, second),
						List.of(new BuiltInSelects.Exists("found"), new BuiltInSelects.Exists("found")),
						DateAggregationAction.MERGE
				),
				true,
				List.of(
						new ResultColumn("validity", ResultType.Primitive.DATE_RANGE),
						new ResultColumn("first-found", ResultType.Primitive.BOOLEAN),
						new ResultColumn("second-found", ResultType.Primitive.BOOLEAN)
				)
		);

		TranslatedQuery compiled = new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, new HanaTranslatorDialect());

		assertTrue(compiled.sql().contains("concept_events_claims-0-preprocessing"));
		assertTrue(compiled.sql().contains("concept_events_prescriptions-0-preprocessing"));
		assertTrue(compiled.sql().contains("no_overlap"), compiled.sql());
		assertTrue(compiled.sql().contains("merge-interval_complete"), compiled.sql());
		assertEquals(List.of("primary_id", "dates", "found-1", "found-2"),
				compiled.columns().stream().map(TranslatedColumn::sqlAlias).toList());
		assertEquals(List.of("entity-id", "validity", "first-found", "second-found"),
				compiled.columns().stream().map(TranslatedColumn::outputId).toList());
	}

	@Test
	void shouldCompileConceptEventDateUnionWithBlockedDateAggregation() {
		assertConceptEventDateSelectCompiles(
				new BuiltInSelects.EventDateUnion("event dates"),
				new ResultType.ListT(ResultType.Primitive.DATE_RANGE)
		);
	}

	@Test
	void shouldCompileConceptEventDurationSumWithBlockedDateAggregation() {
		assertConceptEventDateSelectCompiles(
				new BuiltInSelects.EventDurationSum("event duration"),
				ResultType.Primitive.NUMERIC
		);
	}

	private static void assertConceptEventDateSelectCompiles(ResolvedSelect select, ResultType resultType) {
		SqlTable claims = SqlTable.of("claims", "catalog", "claims");
		SqlTable prescriptions = SqlTable.of("prescriptions", "catalog", "prescriptions");
		ResolvedConnector first = connectorWithEventDate("claims", claims);
		ResolvedConnector second = connectorWithEventDate("prescriptions", prescriptions);
		ResolvedQuery query = new ResolvedQuery(
				new EntitySchema(ENTITY_ID),
				new ConceptNode("events", List.of(first, second), List.of(select), DateAggregationAction.BLOCK),
				false,
				List.of(new ResultColumn("event-select", resultType))
		);
		HanaTranslatorDialect dialect = new HanaTranslatorDialect();
		ResolvedQueryStepTranslator.TranslatedQuerySteps compiledSteps = assertDoesNotThrow(
				() -> new ResolvedQueryStepTranslator().translate(query, dialect, new SqlNameGenerator(128), Optional.empty())
		);

		assertTrue(compiledSteps.step().getSelects().getValidityDate().isEmpty());

		TranslatedQuery compiled = assertDoesNotThrow(() -> new DefaultSqlTranslator(DSL.using(SQLDialect.DEFAULT))
				.translate(query, dialect));

		assertEquals("event-select", compiled.columns().get(1).outputId());
	}

	private static ResolvedConnector connectorWithEventDate(String logicalId, SqlTable table, ResolvedSelect... selects) {
		return new ResolvedConnector(
				logicalId,
				table,
				new ResolvedColumn(logicalId + ".entity-id", table, "person_id", MajorTypeId.STRING, false),
				Optional.empty(),
				new ResolvedValidityDate.Point(new ResolvedColumn(
						logicalId + ".date", table, "event_date", MajorTypeId.DATE, true
				)),
				List.of(),
				List.of(selects),
				List.of()
		);
	}

}

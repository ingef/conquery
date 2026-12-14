package com.bakdata.conquery.sql.translate;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.models.types.ResultType;
import com.bakdata.conquery.sql.model.ResolvedQuery;
import com.bakdata.conquery.sql.model.ResolvedQuerySource;
import com.bakdata.conquery.sql.model.export.ResolvedExportTable;
import com.bakdata.conquery.sql.model.export.ResolvedTableExportQuery;
import com.bakdata.conquery.sql.model.node.AllEntitiesNode;
import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.result.ResultColumn;
import com.bakdata.conquery.sql.model.schema.EntitySchema;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.ResolvedConnector;
import com.bakdata.conquery.sql.model.schema.ResolvedValidityDate;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.ProjectionMode;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.ValidityDateRequirement;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ResolvedQuerySourceStepTranslatorTest {

	@Test
	void shouldTranslateAUnionToDistinctCanonicalIdsWithUniqueNames() {
		EntitySchema schema = schema();
		ResolvedQuerySource.Standard first = standard(schema);
		ResolvedQuerySource.Standard second = standard(schema);
		HanaTranslatorDialect dialect = new HanaTranslatorDialect();
		QueryStep union = new ResolvedQuerySourceStepTranslator().translate(
				new ResolvedQuerySource.Union(schema, List.of(first, second), false),
				dialect,
				new SqlNameGenerator(dialect.getNameMaxLength()));

		assertTrue(union.isUnion());
		assertFalse(union.isUnionAll());
		assertEquals(2, union.getPredecessors().size());
		assertNotEquals(union.getPredecessors().get(0).getCteName(), union.getPredecessors().get(1).getCteName());
		assertEquals("person_id", union.getSelects().getIds().getPrimaryColumn().getName());
		assertTrue(union.getSelects().getValidityDate().isEmpty());
	}

	@Test
	void shouldPropagateIdOnlyDemandThroughDatedUnions() {
		final EntitySchema schema = schema();
		final ResolvedQuerySource.Standard dated = datedSource(schema);
		final ResolvedQuerySource.Union union = new ResolvedQuerySource.Union(schema, List.of(dated, dated), true);
		final QueryStep step = new ResolvedQuerySourceStepTranslator().translate(
				union, new HanaTranslatorDialect(), new SqlNameGenerator(128), ValidityDateRequirement.PREDICATE_ONLY);

		assertTrue(step.isUnion());
		assertFalse(step.isUnionAll());
		assertTrue(step.getSelects().getValidityDate().isEmpty());
		assertTrue(step.getPredecessors().stream().allMatch(QueryStep::isSelectDistinct));
		assertFalse(containsIntervalPacking(step));
	}

	@Test
	void shouldOnlyUsePrerequisiteIdsForTableExports() {
		final EntitySchema schema = schema();
		final ResolvedExportTable table = new ResolvedExportTable("concept", "table", schema.table(), schema.primaryId(),
				new ResolvedValidityDate.Point(new ResolvedColumn("date", schema.table(), "export_date", MajorTypeId.DATE, true)),
				"source", List.of(), List.of());
		final ResolvedTableExportQuery query = new ResolvedTableExportQuery(
				datedSource(schema), DateRange.closed(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31)), List.of(table),
				List.of(new ResultColumn("dates", ResultType.Primitive.DATE_RANGE), new ResultColumn("source", ResultType.Primitive.STRING)));
		final String sql = new TableExportSqlTranslator(DSL.using(SQLDialect.DEFAULT)).translate(query, new HanaTranslatorDialect()).sql();

		assertTrue(sql.contains("full outer join"), sql);
		assertTrue(sql.contains("\"export_date\""), sql);
		assertTrue(sql.contains("\"event_date\" is not null"), sql);
		assertFalse(sql.contains("interval_complete"), sql);
		assertFalse(sql.contains("join_branches"), sql);
	}

	private static boolean containsIntervalPacking(QueryStep step) {
		return step.getCteName().contains("interval_complete")
				|| step.getPredecessors().stream().anyMatch(ResolvedQuerySourceStepTranslatorTest::containsIntervalPacking);
	}

	private static ResolvedQuerySource.Standard datedSource(EntitySchema schema) {
		final ResolvedValidityDate date = new ResolvedValidityDate.Point(
				new ResolvedColumn("date", schema.table(), "event_date", MajorTypeId.DATE, true));
		final List<ResolvedConnector> connectors = List.of("first", "second").stream()
				.map(name -> new ResolvedConnector(name, schema.table(), schema.primaryId(), Optional.empty(), date,
						List.of(), List.of(), List.of())).toList();
		return new ResolvedQuerySource.Standard(new ResolvedQuery(schema,
				new ConceptNode("events", connectors, List.of(), DateAggregationAction.MERGE), true, List.of()));
	}

	@Test
	void shouldKeepTheUniqueSuffixWhenNamesAreTruncated() {
		SqlNameGenerator names = new SqlNameGenerator(16);
		String first = names.reusableStepName("a_very_long_reusable_query_step");
		String second = names.reusableStepName("a_very_long_reusable_query_step");

		assertEquals(16, first.length());
		assertEquals(16, second.length());
		assertTrue(first.endsWith("-source-1"));
		assertTrue(second.endsWith("-source-2"));
	}

	@Test
	void shouldAggregateValidityAfterUnioningChildren() {
		EntitySchema schema = schema();
		HanaTranslatorDialect dialect = new HanaTranslatorDialect();
		ResolvedQuery dated = new ResolvedQuery(schema, new AllEntitiesNode(), true, List.of());
		QueryStep result = new ResolvedQuerySourceStepTranslator().translate(
				new ResolvedQuerySource.Union(
						schema, List.of(new ResolvedQuerySource.Standard(dated)), true),
				dialect,
				new SqlNameGenerator(dialect.getNameMaxLength()));

		assertTrue(result.getSelects().getValidityDate().isPresent());
		assertTrue(result.isGroupBy());
		assertEquals(1, result.getPredecessors().size());
		assertTrue(result.getPredecessors().getFirst().getCteName().startsWith("query_union"));
	}

	@Test
	void shouldAliasEmptyValidityBeforeUnionProjection() {
		EntitySchema schema = schema();
		HanaTranslatorDialect dialect = new HanaTranslatorDialect();
		QueryStep result = new ResolvedQuerySourceStepTranslator().translate(
				new ResolvedQuerySource.Union(schema, List.of(standard(schema)), true),
				dialect,
				new SqlNameGenerator(dialect.getNameMaxLength()));

		QueryStep union = result.getPredecessors().getFirst();
		assertTrue(union.getSelects().getValidityDate().orElseThrow().getStart().getName()
				.startsWith("query_union-source-"));
	}

	@Test
	void shouldKeepStandardSourceValidityAsIntermediateColumns() {
		EntitySchema schema = schema();
		HanaTranslatorDialect dialect = new HanaTranslatorDialect();
		QueryStep result = new ResolvedQuerySourceStepTranslator().translate(
				new ResolvedQuerySource.Standard(new ResolvedQuery(
						schema, new AllEntitiesNode(), true, List.of())),
				dialect,
				new SqlNameGenerator(dialect.getNameMaxLength()));

		assertEquals(ProjectionMode.INTERMEDIATE, result.getProjectionMode());
		assertTrue(result.getSelects().getValidityDate().isPresent());
		assertEquals(2, result.getSelects().getValidityDate().orElseThrow().toFields().size());
		assertTrue(result.getSelects().getValidityDate().orElseThrow().getStart().getName()
				.startsWith("query_result-source-"));
	}

	private static ResolvedQuerySource.Standard standard(EntitySchema schema) {
		return new ResolvedQuerySource.Standard(new ResolvedQuery(schema, new AllEntitiesNode(), false, List.of()));
	}

	private static EntitySchema schema() {
		SqlTable table = SqlTable.of("entities", "catalog", "entities");
		return new EntitySchema(new ResolvedColumn("entity-id", table, "person_id", MajorTypeId.STRING, false));
	}
}

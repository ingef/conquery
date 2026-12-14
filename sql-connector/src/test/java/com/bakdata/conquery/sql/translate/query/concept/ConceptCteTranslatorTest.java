package com.bakdata.conquery.sql.translate.query.concept;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Field;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ConceptCteTranslatorTest {

	@Test
	void shouldCompileIntervalSelectBranchFromResolvedConceptInput() {
		QueryStep predecessor = queryStep("connector");
		final Field<Integer> eventDuration = field(name("event_duration"), Integer.class);
		ConceptSqlSelects conceptSelects = ConceptSqlSelects.builder()
				.eventDateSelect(eventDuration)
				.build();
		SqlTables tables = new SqlTables(
				"connector",
				Map.of(
						ConceptCteStep.INTERVAL_PACKING_SELECTS, "interval_packing",
						ConceptCteStep.UNIVERSAL_SELECTS, "concept"
				),
				Map.of()
		);

		QueryStep result = ConceptCteTranslator.translateConcept(new ConceptCteInput(
				predecessor,
				List.of(conceptSelects),
				tables,
				false,
				false
		));

		assertEquals(List.of("connector", "interval_packing"), result.getPredecessors().stream().map(QueryStep::getCteName).toList());
		QueryStep intervalPacking = result.getPredecessors().getLast();
		assertEquals(List.of(eventDuration), intervalPacking.getSelects().explicitSelects());
	}

	@Test
	void shouldCompileUniversalConceptStep() {
		final Field<Integer> connectorMetric = field(name("connector_metric"), Integer.class);
		QueryStep predecessor = queryStep("connector", connectorMetric);
		QueryStep additional = queryStep("additional");
		QueryStep intervalPacking = queryStep("interval_packing");
		final Field<Integer> conceptMetric = field(name("concept_metric"), Integer.class);
		final Field<Integer> universal = DSL.inline(1).as("exists");
		ConceptSqlSelects conceptSelects = ConceptSqlSelects.builder()
				.additionalPredecessor(Optional.of(additional))
				.finalSelect(conceptMetric)
				.finalSelect(universal)
				.existenceAlias("exists")
				.build();
		SqlTables tables = new SqlTables(
				"connector",
				Map.of(ConceptCteStep.UNIVERSAL_SELECTS, "concept"),
				Map.of()
		);

		QueryStep result = ConceptCteTranslator.translateUniversalSelects(
				predecessor,
				List.of(conceptSelects),
				Optional.of(intervalPacking),
				tables,
				true,
				false
		);

		assertEquals("concept", result.getCteName());
		assertEquals(List.of(predecessor, additional, intervalPacking), result.getPredecessors());
		assertTrue(result.isNegate());
		final List<Field<?>> sqlSelects = result.getSelects().getFields();
		assertSame(conceptMetric, sqlSelects.getFirst());
		assertSame(universal, sqlSelects.get(1));
		assertEquals(name("connector", "connector_metric"), sqlSelects.getLast().getQualifiedName());
		assertEquals(
				List.of(
						name("connector", "person"),
						name("connector", "validity_start"),
						name("connector", "validity_end"),
						name("concept_metric"),
						name("connector", "connector_metric")
				),
				result.getGroupBy().stream().map(Field::getQualifiedName).toList()
		);
		String renderedFrom = DSL.using(SQLDialect.POSTGRES)
				.select()
				.from(result.getFromTables().getFirst())
				.getSQL()
				.toLowerCase(Locale.ROOT);
		assertTrue(renderedFrom.contains("from \"connector\" join \"additional\""));
		assertTrue(renderedFrom.contains("join \"interval_packing\""));
	}

	private static QueryStep queryStep(String cteName, Field<?>... sqlSelects) {
		return QueryStep.builder()
				.cteName(cteName)
				.selects(Selects.builder()
						.ids(new SqlIdColumns(field(name("person"), String.class)))
						.validityDate(Optional.of(ColumnDateRange.of(
								field(name("validity_start"), Date.class),
								field(name("validity_end"), Date.class)
						)))
						.fields(List.of(sqlSelects))
						.build())
				.build();
	}
}

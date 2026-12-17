package com.bakdata.conquery.sql.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.clickhouse.ClickhouseDialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.clickhouse.ClickhouseFunctionProvider;
import com.bakdata.conquery.sql.conversion.dialect.hana.HanaDialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.hana.HanaSqlFunctionProvider;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;

class ConceptIdMappingTableManagerTest {

	@Test
	void shouldCombineMappingRowsForClickHouseAndKeepSingleRowInsertsForHana() {
		final Field<String> code = DSL.field(DSL.name("code"), SQLDataType.VARCHAR(12));
		final ConceptIdMappingTable mapping = new ConceptIdMappingTable(
				DSL.name("diagnosis_ids"),
				List.of(code),
				List.of(
						DSL.row(List.of(DSL.inline(7), DSL.inline("A12"))),
						DSL.row(List.of(DSL.inline(8), DSL.inline("B34"))),
						DSL.row(List.of(DSL.inline(9), DSL.inline("C56")))
				)
		);

		final List<String> grouped = mappingInserts(mapping, new ClickhouseDialectBundle());
		assertEquals(1, grouped.size());
		assertTrue(grouped.getFirst().contains("A12") && grouped.getFirst().contains("B34"));
		assertTrue(grouped.getLast().contains("C56"));

		final List<String> single = mappingInserts(mapping, new HanaDialectBundle());
		assertEquals(3, single.size());
		assertTrue(single.getFirst().contains("A12"));
		assertTrue(single.get(1).contains("B34"));
		assertTrue(single.getLast().contains("C56"));
	}

	private static List<String> mappingInserts(ConceptIdMappingTable mapping, DialectBundle dialect) {
		final List<String> statements = new ArrayList<>();
		final MockConnection connection = new MockConnection(context -> {
			statements.addAll(Arrays.asList(context.batchSQL()));
			return new MockResult[] {new MockResult(1, DSL.using(dialect.getJooqDialect()).newResult())};
		});
		final DSLContext dsl = DSL.using(connection, dialect.getJooqDialect());
		new ConceptIdMappingTableManager(dialect.getFunctionProvider()).create(dsl, mapping);
		return statements.stream().filter(sql -> sql.startsWith("insert")).toList();
	}

	@Test
	void shouldRecreateAndPopulateTheMappingTableInTheExistingOrder() {
		List<String> statements = new ArrayList<>();
		MockConnection connection = new MockConnection(context -> {
			statements.addAll(Arrays.asList(context.batchSQL()));
			return new MockResult[] {new MockResult(1, DSL.using(SQLDialect.POSTGRES).newResult())};
		});
		DSLContext dsl = DSL.using(connection, SQLDialect.POSTGRES);
		Field<Integer> resolvedId = DSL.field(DSL.name("resolved_id"), Integer.class);
		Field<String> code = DSL.field(DSL.name("code"), SQLDataType.VARCHAR(12));
		ConceptIdMappingTable mapping = new ConceptIdMappingTable(
				DSL.name("diagnosis_ids"),
				List.of(code),
				List.of(DSL.row(List.of(DSL.val(7), DSL.val("A12"))))
		);

		new ConceptIdMappingTableManager(new HanaSqlFunctionProvider()).recreate(dsl, mapping);

		assertEquals(List.of(
				"drop table \"diagnosis_ids\"",
				"create table \"diagnosis_ids\" (\"resolved_id\" int, \"code\" varchar(12))",
				"insert into \"diagnosis_ids\" (\"resolved_id\", \"code\") values (7, 'A12')",
				"create index \"cq_map_44649089_keys\" on \"diagnosis_ids\"(\"code\")",
				"create index \"cq_map_44649089_id\" on \"diagnosis_ids\"(\"resolved_id\")"
		), statements);
		assertEquals(List.of(resolvedId, code), mapping.tableFields());
	}

	@Test
	void shouldKeepSkippingIndexesForClickHouse() {
		List<String> statements = new ArrayList<>();
		MockConnection connection = new MockConnection(context -> {
			statements.addAll(Arrays.asList(context.batchSQL()));
			return new MockResult[] {new MockResult(1, DSL.using(SQLDialect.CLICKHOUSE).newResult())};
		});
		DSLContext dsl = DSL.using(connection, SQLDialect.CLICKHOUSE);
		Field<String> code = DSL.field(DSL.name("code"), SQLDataType.VARCHAR(12));
		ConceptIdMappingTable mapping = new ConceptIdMappingTable(
				DSL.name("diagnosis_ids"),
				List.of(code),
				List.of(DSL.row(List.of(DSL.val(7), DSL.val("A12"))))
		);

		new ConceptIdMappingTableManager(new ClickhouseFunctionProvider()).recreate(dsl, mapping);

		assertFalse(statements.stream().anyMatch(statement -> statement.startsWith("create index")));
	}
}

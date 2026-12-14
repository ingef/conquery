package com.bakdata.conquery.sql.translate.ir;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.jooq.Field;
import org.junit.jupiter.api.Test;

class QualifyingUtilTest {

	@Test
	void shouldQualifyFieldsWithoutChangingTheirType() {
		final Field<Integer> qualified = QualifyingUtil.qualify(field(name("result"), Integer.class), "query_step");

		assertEquals(name("query_step", "result"), qualified.getQualifiedName());
		assertEquals(Integer.class, qualified.getType());
	}

	@Test
	void shouldQualifySelectLists() {
		final Field<Integer> select = field(name("source", "result"), Integer.class);

		final List<Field<?>> qualified = QualifyingUtil.qualify(List.of(select), "query_step");

		assertEquals(name("query_step", "result"), qualified.getFirst().getQualifiedName());
	}
}

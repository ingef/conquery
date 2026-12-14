package com.bakdata.conquery.sql.translate.ir;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Date;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Field;
import org.junit.jupiter.api.Test;

class SelectsTest {

	@Test
	void shouldBuildImmutableSelectsWithDefaultDates() {
		final Field<Integer> explicit = field(name("value"), Integer.class);
		Selects selects = Selects.builder()
				.ids(new SqlIdColumns(field(name("person"), String.class)))
				.field(explicit)
				.build();

		assertTrue(selects.getValidityDate().isEmpty());
		assertTrue(selects.getStratificationDate().isEmpty());
		assertEquals(List.of(explicit), selects.explicitSelects());
		assertThrows(UnsupportedOperationException.class, () -> selects.getFields().clear());
	}

	@Test
	void shouldAppendFieldsInProjectionOrder() {
		final Field<Integer> first = field(name("first"), Integer.class);
		final Field<Integer> second = field(name("second"), Integer.class);
		Selects selects = Selects.builder()
				.ids(new SqlIdColumns(field(name("person"), String.class)))
				.field(first)
				.build();

		Selects extended = selects.toBuilder().fields(List.of(second)).build();

		assertEquals(List.of(first, second), extended.explicitSelects());
	}

	@Test
	void shouldQualifyAllCompilerFields() {
		ColumnDateRange validityDate = ColumnDateRange.of(
				field(name("valid_from"), Date.class),
				field(name("valid_to"), Date.class)
		);
		Selects selects = Selects.builder()
				.ids(new SqlIdColumns(field(name("person"), String.class)))
				.validityDate(Optional.of(validityDate))
				.field(field(name("value"), Integer.class))
				.build();

		Selects qualified = selects.qualify("step");

		assertEquals(
				List.of(name("step", "person"), name("step", "valid_from"), name("step", "valid_to"), name("step", "value")),
				qualified.all().stream().map(Field::getQualifiedName).toList()
		);
		assertFalse(qualified.blockValidityDate().getValidityDate().isPresent());
	}
}

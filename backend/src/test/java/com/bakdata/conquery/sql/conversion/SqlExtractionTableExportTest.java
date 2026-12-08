package com.bakdata.conquery.sql.conversion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import com.bakdata.conquery.apiv1.query.ConceptQuery;
import com.bakdata.conquery.apiv1.query.SecondaryIdQuery;
import com.bakdata.conquery.apiv1.query.TableExportQuery;
import com.bakdata.conquery.apiv1.query.concept.filter.CQTable;
import com.bakdata.conquery.apiv1.query.concept.specific.CQConcept;
import com.bakdata.conquery.models.common.Range;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.datasets.Table;
import com.bakdata.conquery.models.datasets.concepts.Connector;
import com.bakdata.conquery.models.datasets.concepts.ValidityDate;
import com.bakdata.conquery.models.forms.managed.AbsoluteFormQuery;
import com.bakdata.conquery.models.i18n.I18n;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.models.identifiable.ids.specific.ConnectorId;
import com.bakdata.conquery.models.identifiable.ids.specific.TableId;
import com.bakdata.conquery.sql.model.ResolvedQuery;
import com.bakdata.conquery.sql.model.ResolvedQuerySource;
import com.bakdata.conquery.sql.model.export.ResolvedExportTable;
import com.bakdata.conquery.sql.model.export.ResolvedTableExportQuery;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.ResolvedValidityDate;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.TableExportSqlTranslator;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import org.junit.jupiter.api.Test;

class SqlExtractionTableExportTest {

	@Test
	void shouldRejectAnInvalidPhysicalTableNameBeforeRendering() {
		final TableExportQuery query = mock(TableExportQuery.class);
		final ConceptQuery prerequisite = mock(ConceptQuery.class);
		final ResolvedQuery prerequisiteQuery = mock(ResolvedQuery.class);
		final ResolvedQuerySource.Standard source = new ResolvedQuerySource.Standard(prerequisiteQuery);
		final ResolvedQueryMapper queryMapper = mock(ResolvedQueryMapper.class);
		final ResolvedTableExportMapper tableExportMapper = mock(ResolvedTableExportMapper.class);
		final ResolvedFormMapper formMapper = mock(ResolvedFormMapper.class);
		final TableExportSqlTranslator translator = mock(TableExportSqlTranslator.class);
		final SqlTable table = SqlTable.of("dataset.events", " ");
		final ResolvedExportTable export = new ResolvedExportTable(
				"diagnosis", "claims", table,
				new ResolvedColumn("id", table, "pid", MajorTypeId.STRING, false),
				new ResolvedValidityDate.None(), "events", List.of(), List.of());
		when(query.getQuery()).thenReturn(prerequisite);
		when(queryMapper.map(prerequisite, List.of())).thenReturn(prerequisiteQuery);
		when(tableExportMapper.map(query, source)).thenReturn(new ResolvedTableExportQuery(
				source,
				new DateRange(Optional.empty(), Optional.empty()), List.of(export), List.of()));

		try (final ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
			final ResolvedQuerySourceMapper mapper = new ResolvedQuerySourceMapper(
					queryMapper, formMapper, tableExportMapper, factory.getValidator());
			final ResolvedTableExportAdapter adapter = new ResolvedTableExportAdapter(mapper, translator);
			final ConstraintViolationException error = assertThrows(ConstraintViolationException.class,
					() -> adapter.translate(query, new HanaTranslatorDialect()));
			assertTrue(error.getConstraintViolations().stream()
					.anyMatch(violation -> violation.getPropertyPath().toString().equals("tables[0].table.physicalName")));
			final AbsoluteFormQuery form = mock(AbsoluteFormQuery.class);
			when(form.getQuery()).thenReturn(query);
			assertThrows(ConstraintViolationException.class, () -> mapper.mapForm(form));
			verifyNoInteractions(translator, formMapper);
		}
	}

	@Test
	void shouldMapASecondaryIdQueryAsTableExportPrerequisite() {
		SecondaryIdQuery prerequisite = mock(SecondaryIdQuery.class);
		TableExportQuery query = mock(TableExportQuery.class);
		ResolvedQuery resolvedPrerequisite = mock(ResolvedQuery.class);
		ResolvedQueryMapper queryMapper = mock(ResolvedQueryMapper.class);
		when(query.getQuery()).thenReturn(prerequisite);
		when(query.getDateRange()).thenReturn(Range.all());
		when(query.getConcepts()).thenReturn(List.of());
		when(query.getResultInfos()).thenReturn(List.of());
		when(queryMapper.map(same(prerequisite), eq(List.of()))).thenReturn(resolvedPrerequisite);
		ResolvedTableExportMapper tableExportMapper = new ResolvedTableExportMapper(Clock.systemUTC(), "id");
		ResolvedQuerySourceMapper mapper = new ResolvedQuerySourceMapper(
				queryMapper, mock(ResolvedFormMapper.class), tableExportMapper, mock(Validator.class));

		ResolvedTableExportQuery resolved = mapper.mapTableExport(query);

		assertSame(resolvedPrerequisite, ((ResolvedQuerySource.Standard) resolved.prerequisite()).query());
		verify(queryMapper).map(same(prerequisite), eq(List.of()));
	}

	@Test
	void shouldPreserveExportLayoutAndUseRequestLocaleForConceptName() {
		final ColumnId columnId = mock(ColumnId.class);
		final TableId tableId = mock(TableId.class);
		final Table physicalTable = mock(Table.class);
		final Column column = mock(Column.class);
		final ColumnId dateId = mock(ColumnId.class);
		final Column date = mock(Column.class);
		when(dateId.resolve()).thenReturn(date);
		when(date.getId()).thenReturn(dateId);
		when(date.getTable()).thenReturn(physicalTable);
		when(date.getName()).thenReturn("event_date");
		when(date.getType()).thenReturn(MajorTypeId.DATE);
		when(tableId.toString()).thenReturn("dataset.events");
		when(physicalTable.getId()).thenReturn(tableId);
		when(physicalTable.getName()).thenReturn("events");
		when(physicalTable.getColumns()).thenReturn(new Column[]{date, column});
		when(column.getId()).thenReturn(columnId);
		when(column.getTable()).thenReturn(physicalTable);
		when(column.getName()).thenReturn("diagnosis");
		when(column.getType()).thenReturn(MajorTypeId.STRING);

		final Connector connector = mock(Connector.class);
		when(connector.getResolvedTable()).thenReturn(physicalTable);
		when(connector.getName()).thenReturn("claims");
		final ConnectorId connectorId = mock(ConnectorId.class);
		when(connectorId.resolve()).thenReturn(connector);
		final CQTable table = mock(CQTable.class);
		final ValidityDate validityDate = mock(ValidityDate.class);
		when(validityDate.isSingleColumnDaterange()).thenReturn(true);
		when(validityDate.getColumn()).thenReturn(dateId);
		when(table.findValidityDate()).thenReturn(validityDate);
		when(table.getConnector()).thenReturn(connectorId);
		when(table.getFilters()).thenReturn(List.of());
		final CQConcept concept = mock(CQConcept.class);
		when(concept.getTables()).thenReturn(List.of(table));
		when(concept.userLabel(Locale.GERMAN)).thenReturn("Diagnosen");

		final TableExportQuery query = mock(TableExportQuery.class);
		when(query.getDateRange()).thenReturn(Range.all());
		when(query.getConcepts()).thenReturn(List.of(concept));
		when(query.getPositions()).thenReturn(Map.of(columnId, 2));
		when(query.getResultInfos()).thenReturn(List.of());
		final ResolvedTableExportMapper mapper = new ResolvedTableExportMapper(Clock.systemUTC(), "person_id");
		final Locale previous = I18n.LOCALE.get();
		try {
			I18n.LOCALE.set(Locale.GERMAN);
			final ResolvedTableExportQuery resolved = mapper.map(
					query, new ResolvedQuerySource.Standard(mock(ResolvedQuery.class)));

			assertEquals("Diagnosen", resolved.tables().getFirst().conceptName());
			assertEquals(2, resolved.tables().getFirst().outputColumns().size());
			assertTrue(resolved.tables().getFirst().outputColumns().getFirst().isEmpty());
			assertEquals("diagnosis", resolved.tables().getFirst().outputColumns().get(1).orElseThrow().physicalName());
			assertEquals("event_date", ((ResolvedValidityDate.Point) resolved.tables().getFirst().validityDate()).column().physicalName());
		}
		finally {
			I18n.LOCALE.set(previous);
		}
	}
}

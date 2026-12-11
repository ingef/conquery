package com.bakdata.conquery.models.datasets.concepts.select.concept;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.bakdata.conquery.models.config.ConqueryConfig;
import com.bakdata.conquery.models.datasets.concepts.tree.ConceptTreeChild;
import com.bakdata.conquery.models.datasets.concepts.tree.TreeConcept;
import com.bakdata.conquery.models.identifiable.ids.specific.ConceptId;
import com.bakdata.conquery.models.identifiable.ids.specific.ConceptTreeChildId;
import com.bakdata.conquery.models.identifiable.ids.specific.DatasetId;
import com.bakdata.conquery.models.query.PrintSettings;
import com.bakdata.conquery.models.query.resultinfo.printers.Printer;
import com.bakdata.conquery.models.query.resultinfo.printers.StringResultPrinters;
import org.junit.jupiter.api.Test;

class ConceptColumnSelectTest {

	private final StringResultPrinters printers = StringResultPrinters.forCharset(StandardCharsets.UTF_8);
	private final PrintSettings settings = new PrintSettings(false, Locale.ENGLISH, new ConqueryConfig(), null, null);

	@Test
	@SuppressWarnings("unchecked")
	void shouldPrintRawValuesInLexicalOrder() {
		final ConceptColumnSelect select = new ConceptColumnSelect();
		final Printer<Object> printer = select.createPrinter(printers, settings);

		assertEquals("{10,2,A1,B2}", printer.apply(Arrays.asList("B2", 2, null, "A1", 10)));
	}

	@Test
	@SuppressWarnings("unchecked")
	void shouldPrintResolvedValuesInNumericIdOrderBeforeFormatting() {
		final ConceptId conceptId = new ConceptId(new DatasetId("dataset"), "tree");
		final TreeConcept concept = mock(TreeConcept.class);
		doReturn(concept).when(concept).findConcept();
		final ConceptTreeChild first = mock(ConceptTreeChild.class);
		when(first.getId()).thenReturn(new ConceptTreeChildId(conceptId, "z"));
		doReturn(first).when(concept).getElementByLocalId(2);
		final ConceptTreeChild second = mock(ConceptTreeChild.class);
		when(second.getId()).thenReturn(new ConceptTreeChildId(conceptId, "a"));
		doReturn(second).when(concept).getElementByLocalId(10);
		final ConceptColumnSelect select = new ConceptColumnSelect();
		select.setHolder(concept);
		select.setAsIds(true);
		final Printer<Object> printer = select.createPrinter(printers, settings);

		assertEquals("{dataset.tree.z,dataset.tree.a}", printer.apply(List.of(10, 2)));
	}
}

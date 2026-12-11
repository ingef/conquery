package com.bakdata.conquery.sql.model.export;

import java.util.List;
import jakarta.validation.Valid;

import com.bakdata.conquery.sql.model.ResolvedQuerySource;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.result.ResultColumn;

/** Fully resolved input for exporting individual physical rows. */
public record ResolvedTableExportQuery(
		ResolvedQuerySource prerequisite,
		DateRange dateRestriction,
		List<@Valid ResolvedExportTable> tables,
		List<ResultColumn> resultColumns
) {
	public ResolvedTableExportQuery {
		tables = List.copyOf(tables);
		resultColumns = List.copyOf(resultColumns);
	}
}

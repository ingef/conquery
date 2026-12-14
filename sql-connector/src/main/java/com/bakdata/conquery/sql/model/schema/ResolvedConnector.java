package com.bakdata.conquery.sql.model.schema;

import java.util.List;
import java.util.Optional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.bakdata.conquery.sql.mapping.ConceptIdMappingSelection;
import com.bakdata.conquery.sql.model.internal.ModelNormalization;
import com.bakdata.conquery.sql.model.operation.ResolvedCondition;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;

/** A selected connector with all physical columns and operations resolved. */
public record ResolvedConnector(
		@NotBlank String logicalId,
		@NotNull @Valid SqlTable table,
		@NotNull @Valid ResolvedColumn primaryId,
		@NotNull Optional<@Valid ResolvedColumn> secondaryId,
		@NotNull @Valid ResolvedValidityDate validityDate,
		@NotNull List<@NotNull @Valid ResolvedFilter> filters,
		@NotNull List<@NotNull @Valid ResolvedSelect> selects,
		@NotNull List<@NotNull @Valid ResolvedCondition> conditions,
		@NotNull Optional<ConceptIdMappingSelection> conceptIdMapping,
		@NotNull Optional<@Valid ResolvedColumn> conceptColumn
) {

	public ResolvedConnector(
			String logicalId,
			SqlTable table,
			ResolvedColumn primaryId,
			Optional<ResolvedColumn> secondaryId,
			ResolvedValidityDate validityDate,
			List<ResolvedFilter> filters,
			List<ResolvedSelect> selects,
			List<ResolvedCondition> conditions
	) {
		this(logicalId, table, primaryId, secondaryId, validityDate, filters, selects, conditions, Optional.empty(), Optional.empty());
	}

	public ResolvedConnector {
		filters = ModelNormalization.immutableCopy(filters);
		selects = ModelNormalization.immutableCopy(selects);
		conditions = ModelNormalization.immutableCopy(conditions);
	}

	@AssertTrue(message = "identifier columns must belong to the connector table")
	public boolean isIdentifierColumnsOnConnectorTable() {
		return table == null
				|| primaryId == null
				|| secondaryId == null
				|| table.equals(primaryId.table()) && secondaryId.stream().map(ResolvedColumn::table).allMatch(table::equals);
	}

	@AssertTrue(message = "concept column must belong to the connector table")
	public boolean isConceptColumnOnConnectorTable() {
		return table == null || conceptColumn == null || conceptColumn.stream().map(ResolvedColumn::table).allMatch(table::equals);
	}

	@AssertTrue(message = "validity-date columns must belong to the connector table")
	public boolean isValidityDateOnConnectorTable() {
		if (validityDate == null || table == null) {
			return true;
		}
		switch (validityDate) {
			case ResolvedValidityDate.None ignored -> {
				return true;
			}
			case ResolvedValidityDate.Point point -> {
				return point.column() == null || table.equals(point.column().table());
			}
			case ResolvedValidityDate.Range range -> {
				return range.start() == null || range.end() == null
						|| table.equals(range.start().table()) && table.equals(range.end().table());
			}
		}
	}
}

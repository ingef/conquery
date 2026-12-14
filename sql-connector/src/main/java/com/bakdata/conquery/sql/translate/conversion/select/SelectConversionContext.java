package com.bakdata.conquery.sql.translate.conversion.select;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import lombok.NonNull;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.TableLike;

/** Resolved state used by select SQL helpers; aliases are allocated by the caller. */
public record SelectConversionContext(
		TranslatorDialect dialect,
		SqlNameGenerator nameGenerator,
		SqlTables tables,
		SqlIdColumns ids,
		Optional<ColumnDateRange> validityDate,
		Optional<ColumnDateRange> stratificationDate,
		String alias,
		Map<String, String> conceptColumnTables,
		List<ConceptColumnSource> conceptColumnSources,
		Optional<ColumnDateRange> preprocessingValidityDate
) {
	public SelectConversionContext(TranslatorDialect dialect, SqlNameGenerator nameGenerator, SqlTables tables, SqlIdColumns ids,
								   Optional<ColumnDateRange> validityDate, String alias) {
		this(dialect, nameGenerator, tables, ids, validityDate, Optional.empty(), alias, Map.of(), List.of(), validityDate);
	}

	public SelectConversionContext(TranslatorDialect dialect, SqlNameGenerator nameGenerator, SqlTables tables, SqlIdColumns ids,
								   Optional<ColumnDateRange> validityDate, String alias, Map<String, String> conceptColumnTables) {
		this(dialect, nameGenerator, tables, ids, validityDate, Optional.empty(), alias, conceptColumnTables, List.of(), validityDate);
	}

	public SelectConversionContext(TranslatorDialect dialect, SqlNameGenerator nameGenerator, SqlTables tables, SqlIdColumns ids,
								   Optional<ColumnDateRange> validityDate, String alias, Map<String, String> conceptColumnTables,
								   List<ConceptColumnSource> conceptColumnSources) {
		this(dialect, nameGenerator, tables, ids, validityDate, Optional.empty(), alias, conceptColumnTables,
				conceptColumnSources, validityDate);
	}

	public SelectConversionContext(TranslatorDialect dialect, SqlNameGenerator nameGenerator, SqlTables tables, SqlIdColumns ids,
								   Optional<ColumnDateRange> validityDate, Optional<ColumnDateRange> stratificationDate,
								   String alias, Map<String, String> conceptColumnTables, List<ConceptColumnSource> conceptColumnSources) {
		this(dialect, nameGenerator, tables, ids, validityDate, stratificationDate, alias, conceptColumnTables,
				conceptColumnSources, validityDate);
	}

	public SelectConversionContext {
		conceptColumnTables = Map.copyOf(conceptColumnTables);
		conceptColumnSources = List.copyOf(conceptColumnSources);
	}

	/** SQL-resolved source for a concept-value column whose physical table needs preparation before selection. */
	public record ConceptColumnSource(
			@NonNull String qualifier,
			@NonNull TableLike<? extends Record> table,
			@NonNull Field<?> value,
			List<Condition> conditions
	) {
		public ConceptColumnSource {
			conditions = List.copyOf(conditions);
		}
	}
}

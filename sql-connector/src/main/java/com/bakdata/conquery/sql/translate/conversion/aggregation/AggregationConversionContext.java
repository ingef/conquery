package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.util.Optional;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import lombok.NonNull;
import org.jooq.Field;

/** Compiler state available while converting a resolved aggregation into connector IR. */
public record AggregationConversionContext(
		@NonNull TranslatorDialect dialect,
		@NonNull SqlNameGenerator nameGenerator,
		@NonNull SqlTables tables,
		@NonNull SqlIdColumns ids,
		@NonNull String alias,
		@NonNull Optional<ColumnDateRange> stratificationDate
) {

	public AggregationConversionContext(TranslatorDialect dialect, SqlNameGenerator nameGenerator, SqlTables tables,
										SqlIdColumns ids, String alias) {
		this(dialect, nameGenerator, tables, ids, alias, Optional.empty());
	}

	SqlIdColumns preprocessingIds() {
		return ids.getPredecessor().orElse(ids);
	}

	Stream<Field<?>> stratificationFields() {
		return stratificationDate.stream().flatMap(range -> range.toFields().stream());
	}

	public AggregationConversionContext {
		if (alias.isBlank()) {
			throw new IllegalArgumentException("alias must not be blank");
		}
	}
}

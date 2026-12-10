package com.bakdata.conquery.sql.translate.conversion.aggregation;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.bakdata.conquery.sql.model.operation.ResolvedAggregation;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import lombok.RequiredArgsConstructor;

/** Compiles and places each aggregation once within a single connector's input and grouping scope. */
@RequiredArgsConstructor
public final class ConnectorAggregationPlan {

	private final TranslatorDialect dialect;
	private final SqlNameGenerator names;
	private final SqlTables tables;
	private final SqlIdColumns ids;
	private final Optional<ColumnDateRange> stratificationDate;

	private final ResolvedAggregationConverter converter = new ResolvedAggregationConverter();
	private final Map<ResolvedAggregation, CommonAggregationSelect<?>> aggregations = new HashMap<>();

	public CommonAggregationSelect<?> use(ResolvedAggregation aggregation, String alias,
										  ConnectorSqlSelects.ConnectorSqlSelectsBuilder selects) {
		return aggregations.computeIfAbsent(aggregation, key -> {
			final CommonAggregationSelect<?> compiled = converter.convert(key,
					new AggregationConversionContext(dialect, names, tables, ids, alias, stratificationDate));
			compiled.addInputsTo(selects);
			return compiled;
		});
	}
}

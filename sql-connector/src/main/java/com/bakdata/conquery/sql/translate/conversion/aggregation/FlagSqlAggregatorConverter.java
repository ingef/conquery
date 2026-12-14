package com.bakdata.conquery.sql.translate.conversion.aggregation;

import static org.jooq.impl.DSL.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.bakdata.conquery.sql.model.operation.aggregation.FlagsAggregation;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.query.concept.CommonAggregationSelect;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import org.jooq.Condition;
import org.jooq.Field;

final class FlagSqlAggregatorConverter {
	static CommonAggregationSelect<?> convert(FlagsAggregation aggregation, AggregationConversionContext context) {
		final Map<String, Field<Object>> rootSelects = createFlagRootSelectMap(aggregation, context.tables().getRootTable());
		return aggregation(rootSelects, createFlagSelect(context.alias(), context.tables(), context.dialect(), rootSelects));
	}

	private static <T> CommonAggregationSelect<T> aggregation(Map<String, Field<Object>> roots, Field<T> grouped) {
		return CommonAggregationSelect.<T>builder().rootSelects(roots.values()).groupBy(grouped).build();
	}

	private static Map<String, Field<Object>> createFlagRootSelectMap(FlagsAggregation flagSelect, String rootTable) {
		return flagSelect.columns().entrySet().stream()
				.collect(Collectors.toMap(Map.Entry::getKey, entry -> {
					final ResolvedColumn column = entry.getValue();
					return SchemaSql.field(rootTable, column, Object.class).as(column.physicalName());
				}));
	}

	private static Field<?> createFlagSelect(
			String alias,
			SqlTables connectorTables,
			TranslatorDialect functionProvider,
			Map<String, Field<Object>> flagRootSelectMap
	) {
		final Map<String, Field<Boolean>> flagFieldsMap = createRootSelectReferences(connectorTables, flagRootSelectMap);

		// we first aggregate each flag column
		final List<Field<String>> flagAggregations = new ArrayList<>();
		for (final Map.Entry<String, Field<Boolean>> entry : flagFieldsMap.entrySet()) {
			final Field<Boolean> boolColumn = entry.getValue();
			final Condition anyTrue = functionProvider.orAgg(boolColumn);

			final String flagName = entry.getKey();
			final Field<String> flag = when(anyTrue, inline(flagName)).otherwise(""); // else null is implicit in SQL
			flagAggregations.add(flag);
		}

		// and stuff them into 1 array field
		return functionProvider.arrayOut(flagAggregations).as(alias);
	}

	private static Map<String, Field<Boolean>> createRootSelectReferences(
			SqlTables connectorTables,
			Map<String, Field<Object>> flagRootSelectMap
	) {
		final String source = connectorTables.getPredecessor(ConceptCteStep.AGGREGATION_SELECT);
		return flagRootSelectMap.entrySet().stream()
				.collect(Collectors.toMap(
						Map.Entry::getKey,
						entry -> QualifyingUtil.qualify(entry.getValue(), source).coerce(Boolean.class)
				));
	}

}

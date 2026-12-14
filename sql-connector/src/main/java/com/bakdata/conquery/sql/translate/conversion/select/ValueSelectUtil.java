package com.bakdata.conquery.sql.translate.conversion.select;

import static org.jooq.impl.DSL.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import com.bakdata.conquery.sql.model.range.SubstringRange;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.SortField;

class ValueSelectUtil {

	static ConnectorSqlSelects createValueSelect(
			ResolvedColumn column,
			String alias,
			Function<Field<?>, ? extends SortField<?>> ordering,
			Optional<SubstringRange> substringRange,
			SelectConversionContext context
	) {
		final String rootTable = context.tables().getRootTable();
		final Field<String> rootField = SubstringSelect.getSubstringField(column, substringRange, rootTable);
		final Field<String> rootSelect = alias == null ? rootField : rootField.as(name(alias));
		final Field<Integer> rowNumber = rowNumberField(rootField, ordering, alias, context);

		final String preprocessing = context.tables().cteName(ConceptCteStep.PREPROCESSING);
		final Field<?> rankedValue = when(
				QualifyingUtil.qualify(rowNumber, preprocessing).eq(inline(1)),
				QualifyingUtil.qualify(rootSelect, preprocessing)
		);
		final Field<?> aggregation = context.dialect().anyValue(rankedValue).as(alias);

		return ConnectorSqlSelects.builder()
				.preprocessingSelect(rootSelect)
				.preprocessingSelect(rowNumber)
				.aggregationSelect(aggregation)
				.finalSelect(source -> QualifyingUtil.qualify(aggregation, source))
				.build();
	}

	private static Field<Integer> rowNumberField(
			Field<?> rootField,
			Function<Field<?>, ? extends SortField<?>> ordering,
			String alias,
			SelectConversionContext context
	) {
		final SqlIdColumns ids = context.ids().getPredecessor().orElse(context.ids());
		final List<Field<?>> stratificationFields = context.stratificationDate().stream()
				.flatMap(range -> range.toFields().stream())
				.toList();
		final List<OrderField<?>> orderBy = new ArrayList<>();
		// Rank non-null values first without filtering events needed by other aggregations.
		orderBy.add(when(rootField.isNull(), inline(1)).otherwise(inline(0)).asc());
		final Optional<ColumnDateRange> validityDate = context.preprocessingValidityDate();
		if (validityDate.isPresent()) {
			orderBy.addAll(context.dialect().orderByValidityDates(ordering, validityDate.get().toFields()));
		}
		else {
			orderBy.addAll(ids.toFields());
		}
		return rowNumber().over(PartitioningUtil.partitionBy(ids, stratificationFields).orderBy(orderBy))
				.as(context.nameGenerator().intermediateColumnName(alias, "row-number"));
	}
}

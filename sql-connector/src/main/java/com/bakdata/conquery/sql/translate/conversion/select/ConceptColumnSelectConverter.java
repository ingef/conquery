package com.bakdata.conquery.sql.translate.conversion.select;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.CteStep;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

public class ConceptColumnSelectConverter {

	@Getter
	@RequiredArgsConstructor
	private enum CONCEPT_COLUMN_STEPS implements CteStep {

		UNIONED_COLUMNS("unioned_columns"),
		AGGREGATED("concept_column_aggregated");

		private final String suffix;
	}

	public ConnectorSqlSelects connectorSelect(BuiltInSelects.ConceptValues select, SelectConversionContext context) {
		return ConnectorSqlSelects.builder().preprocessingSelects(IntStream.range(0, select.columns().size())
				.mapToObj(index -> {
					final ResolvedColumn column = select.columns().get(index);
					final SelectConversionContext.ConceptColumnSource source = preparedSource(context, index);
					if (source != null) {
						return source.value().as(select.asIds() ? context.alias() : column.physicalName());
					}
					return SchemaSql.field(SchemaSql.tableName(column.table()).last(), column, Object.class);
				})
				.toList()).build();
	}

	public ConceptSqlSelects conceptSelect(BuiltInSelects.ConceptValues select, SelectConversionContext selectContext) {

		// we will do a union distinct on all Connector tables
		List<Integer> connectorIndexes;
		if (select.columns().size() == 1) {
			// Preserve the self-union for a single connector.
			connectorIndexes = List.of(0, 0);
		}
		else {
			connectorIndexes = IntStream.range(0, select.columns().size()).boxed().toList();
		}
		final SqlNameGenerator nameGenerator = selectContext.nameGenerator();
		final String alias = selectContext.alias();
		final QueryStep unionStep = createUnionConnectorConnectorsStep(select.columns(), connectorIndexes, alias, selectContext);

		final Field<String> unionedColumn = DSL.field(DSL.name(unionStep.getCteName(), alias), String.class);
		final Field<?> conceptColumnSelect = selectContext.dialect().aggregateConceptValues(unionedColumn, select.asIds()).as(alias);
		final Selects unionStepSelects = unionStep.getQualifiedSelects();
		final Selects selects = Selects.builder()
								 .ids(unionStepSelects.getIds())
								 .field(conceptColumnSelect)
								 .build();

		final String aggregateCteName = nameGenerator.cteStepName(CONCEPT_COLUMN_STEPS.AGGREGATED, alias);
		final QueryStep aggregateStep = QueryStep.builder()
										   .cteName(aggregateCteName)
										   .selects(selects)
										   .fromTable(QueryStep.toTableLike(unionStep.getCteName()))
										   .groupBy(unionStepSelects.getIds().toFields())
										   .predecessor(unionStep)
										   .build();

		return ConceptSqlSelects.builder()
								.additionalPredecessor(Optional.of(aggregateStep))
								.finalSelect(QualifyingUtil.qualify(conceptColumnSelect, aggregateCteName))
								.build();
	}

	private static QueryStep createUnionConnectorConnectorsStep(
			List<ResolvedColumn> connectors,
			List<Integer> connectorIndexes,
			String alias,
			SelectConversionContext selectContext
	) {
		final List<QueryStep> unionSteps = connectorIndexes.stream()
				.map(index -> createConnectorColumnSelectQuery(connectors.get(index), preparedSource(selectContext, index), alias, selectContext))
				.toList();
		final String unionedColumnsCteName = selectContext.nameGenerator().cteStepName(CONCEPT_COLUMN_STEPS.UNIONED_COLUMNS, alias);
		return QueryStep.createUnionStep(unionSteps, unionedColumnsCteName, Collections.emptyList(), false); //TODO is false correct here?
	}

	private static QueryStep createConnectorColumnSelectQuery(
			ResolvedColumn connector,
			SelectConversionContext.ConceptColumnSource preparedSource,
			String alias,
			SelectConversionContext selectContext
	) {
		// a  ConceptColumn select uses all connectors a Concept has, even if they are not part of the CQConcept
		// but if they are, we need to make sure we use the preprocessed and event-filtered table instead of the root table
		final String physicalTable = SchemaSql.tableName(connector.table()).last();
		final String tableName = preparedSource != null
				? preparedSource.qualifier()
				: selectContext.conceptColumnTables().getOrDefault(physicalTable, physicalTable);
		final Table<Record> connectorTable = DSL.table(DSL.name(tableName));
		final SqlIdColumns ids = selectContext.ids().qualify(connectorTable.getName());
		final Field<?> connectorColumn = preparedSource != null
				? preparedSource.value()
				: SchemaSql.field(connectorTable.getName(), connector, Object.class);
		final Field<String> casted = selectContext.dialect().castToString(connectorColumn).as(alias);

		final Selects selects = Selects.builder()
								 .ids(ids)
								 .field(casted)
								 .build();

		return QueryStep.builder()
						.selects(selects)
						.fromTable(preparedSource != null ? preparedSource.table() : connectorTable)
						.conditions(preparedSource != null ? preparedSource.conditions() : List.of())
						.build();
	}

	private static SelectConversionContext.ConceptColumnSource preparedSource(SelectConversionContext context, int index) {
		return context.conceptColumnSources().isEmpty() ? null : context.conceptColumnSources().get(index);
	}

}

package com.bakdata.conquery.sql.translate.query;

import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.sql.mapping.ConceptIdMappingSelection;
import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.model.schema.EntitySchema;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.ResolvedConnector;
import com.bakdata.conquery.sql.model.schema.ResolvedValidityDate;
import com.bakdata.conquery.sql.translate.conversion.aggregation.ConnectorAggregationPlan;
import com.bakdata.conquery.sql.translate.conversion.condition.ResolvedConditionConverter;
import com.bakdata.conquery.sql.translate.conversion.filter.FilterConversionContext;
import com.bakdata.conquery.sql.translate.conversion.filter.ResolvedFilterConverter;
import com.bakdata.conquery.sql.translate.conversion.select.ResolvedSelectConverter;
import com.bakdata.conquery.sql.translate.conversion.select.SelectConversionContext;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.Conditions;
import com.bakdata.conquery.sql.translate.ir.JoinMode;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.WhereClauses;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteInput;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCtePlanner;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteTranslator;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorCtePipelineAssembler;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorCtePlan;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorCteTranslator;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.SqlFilters;
import lombok.experimental.UtilityClass;
import org.jooq.Condition;
import org.jooq.impl.DSL;

/** Connects resolved concepts to the connector-owned CTE pipeline. */
@UtilityClass
final class ResolvedConceptTranslator {

	static QueryStep translate(ConceptNode concept, EntitySchema entitySchema, TranslatorDialect dialect,
							   SqlNameGenerator names, boolean negate, Optional<DateRange> restriction,
							   Optional<QueryStep> stratificationTable) {
		ResolvedSelectConverter selectConverter = new ResolvedSelectConverter();
		List<ConnectorCompilation> connectors = concept.connectors().stream()
				.map(connector -> translateConnector(concept, connector, dialect, names, restriction, selectConverter, stratificationTable))
				.flatMap(Optional::stream)
				.toList();
		QueryStep joined = LogicalQueryStepTranslator.translate(
				connectors.stream().map(ConnectorCompilation::step).toList(), JoinMode.FULL_OUTER,
				DateAggregationAction.MERGE, false, entitySchema, dialect, names);
		SqlTables tables = ConceptCtePlanner.planConcept(joined, names.conceptName(concept),
				concept.selects().stream().anyMatch(ResolvedConceptTranslator::isEventDateSelect), dialect, names);
		Selects joinedSelects = joined.getQualifiedSelects();
		List<ConceptSqlSelects> selects = concept.selects().stream()
				.map(select -> selectConverter.conceptSelect(select, new SelectConversionContext(
						dialect, names, tables, joinedSelects.getIds(), joinedSelects.getValidityDate(),
						names.selectName(select), Map.of(), conceptValueSources(select, connectors))))
				.toList();
		return ConceptCteTranslator.translateConcept(new ConceptCteInput(
				joined, selects, tables, negate, concept.dateAction() == DateAggregationAction.BLOCK
		));
	}

	private static Optional<ConnectorCompilation> translateConnector(ConceptNode concept, ResolvedConnector connector,
																	 TranslatorDialect dialect, SqlNameGenerator names,
																	 Optional<DateRange> restriction, ResolvedSelectConverter selectConverter,
																	 Optional<QueryStep> stratificationTable) {
		String connectorName = names.conceptConnectorName(concept, connector);
		boolean connectorEventDateSelectsPresent = connector.selects().stream().anyMatch(ResolvedConceptTranslator::isEventDateSelect);
		boolean conceptEventDateSelectsPresent = concept.selects().stream().anyMatch(ResolvedConceptTranslator::isEventDateSelect);
		ConnectorCtePlan plan = ConceptCtePlanner.planConnector(connector.table(), connectorName,
				concept.dateAction() != DateAggregationAction.BLOCK,
				connectorEventDateSelectsPresent, conceptEventDateSelectsPresent, dialect, names);
		SqlIdColumns ids = connector.secondaryId()
				.map(secondary -> new SqlIdColumns(SchemaSql.field(connector.primaryId(), String.class),
						SchemaSql.field(secondary, String.class)))
				.orElseGet(() -> new SqlIdColumns(SchemaSql.field(connector.primaryId(), String.class)))
				.withAlias();
		SqlIdColumns operationIds = stratificationTable
				.map(table -> table.getQualifiedSelects().getIds())
				.orElse(ids);
		Optional<ColumnDateRange> stratificationDate = stratificationTable
				.flatMap(table -> table.getQualifiedSelects().getStratificationDate());
		final ConnectorAggregationPlan aggregations = new ConnectorAggregationPlan(dialect, names, plan.tables(), operationIds, stratificationDate);
		ColumnDateRange validityDate = validityDate(connector.validityDate(), restriction, dialect);
		List<SqlFilters> filters = new ArrayList<>();
		ResolvedFilterConverter filterConverter = new ResolvedFilterConverter();
		FilterConversionContext filterContext = new FilterConversionContext(
				dialect, names, plan.tables(), operationIds, stratificationDate);
		connector.filters().stream().map(filter -> filterConverter.convert(filter, filterContext, aggregations)).forEach(filters::add);
		ResolvedConditionConverter conditionConverter = new ResolvedConditionConverter();
		List<Condition> conditions = connector.conditions().stream()
				.map(condition -> conditionConverter.convert(condition, dialect))
				.collect(Collectors.toCollection(ArrayList::new));
		validityPresentCondition(connector.validityDate()).ifPresent(conditions::add);
		filters.add(new SqlFilters(ConnectorSqlSelects.none(),
				WhereClauses.builder().preprocessingConditions(conditions).build()));
		restriction.ifPresent(range -> filters.add(new SqlFilters(ConnectorSqlSelects.none(),
				WhereClauses.builder().eventFilter(Conditions.dateRestriction(dialect.dateRangeLiteral(range), validityDate)).build())));
		List<ConnectorSqlSelects> selects = new ArrayList<>();
		String conceptIdColumn = null;
		final ResolvedColumn column = connector.conceptColumn().orElse(null);
		for (ResolvedSelect select : concept.selects()) {
			if (column == null || !(select instanceof BuiltInSelects.ConceptValues values) || !values.columns().contains(column)) {
				continue;
			}
			final List<SelectConversionContext.ConceptColumnSource> sources = values.asIds()
					? conceptValueSources(column, connector, plan, dialect)
					: List.of();
			final String alias;
			if (sources.isEmpty()) {
				alias = names.selectName(select);
			}
			else {
				if (conceptIdColumn != null) {
					continue;
				}
				conceptIdColumn = names.intermediateColumnName(names.selectName(select), "resolved-concept-id");
				alias = conceptIdColumn;
			}
			final BuiltInSelects.ConceptValues connectorValues = new BuiltInSelects.ConceptValues(
					values.name(), List.of(column), values.asIds());
			selects.add(selectConverter.convert(connectorValues,
					selectContext(dialect, names, plan, operationIds, validityDate, stratificationDate, connectorName,
							alias, sources)));
		}
		for (ResolvedSelect select : connector.selects()) {
			selects.add(selectConverter.convert(select, selectContext(dialect, names, plan, operationIds, validityDate,
					stratificationDate,
					connectorName, names.selectName(select)), aggregations));
		}
		org.jooq.Table<org.jooq.Record> sourceTable = connector.conceptIdMapping()
				.map(mapping -> mapping.selectedConcepts(plan.sourceTable(), dialect))
				.orElse(plan.sourceTable());
		final Optional<String> resolvedIdColumn = Optional.ofNullable(conceptIdColumn);
		return ConnectorCteTranslator.translateConnector(ConnectorCtePipelineAssembler.assemble(
						plan, sourceTable, ids, validityDate, selects, filters, stratificationTable))
				.map(step -> new ConnectorCompilation(connector, plan, step, resolvedIdColumn));
	}

	private static List<SelectConversionContext.ConceptColumnSource> conceptValueSources(
			ResolvedColumn column,
			ResolvedConnector connector,
			ConnectorCtePlan plan,
			TranslatorDialect dialect
	) {
		if (!connector.conceptIdMapping().map(ConceptIdMappingSelection::resolveConceptIds).orElse(false)) {
			return List.of();
		}
		ConceptIdMappingSelection mapping = connector.conceptIdMapping().orElseThrow();
		return List.of(new SelectConversionContext.ConceptColumnSource(
				plan.sourceTable().getName(),
				mapping.source().resolvedConceptIds(plan.sourceTable(), dialect),
				mapping.source().resolvedIdOrRoot(mapping.rootLocalId()),
				List.of(SchemaSql.field(column, Object.class).isNotNull())
		));
	}

	private static List<SelectConversionContext.ConceptColumnSource> conceptValueSources(
			ResolvedSelect select,
			List<ConnectorCompilation> connectors
	) {
		if (!(select instanceof BuiltInSelects.ConceptValues values)) {
			return List.of();
		}
		final Map<ResolvedColumn, Integer> nextConnector = new HashMap<>();
		return values.columns().stream().map(column -> {
			final List<ConnectorCompilation> candidates = connectors.stream()
					.filter(item -> item.connector().conceptColumn().filter(column::equals).isPresent())
					.toList();
			final int index = nextConnector.merge(column, 1, Integer::sum) - 1;
			if (index >= candidates.size()) {
				final String qualifier = SchemaSql.tableName(column.table()).last();
				return new SelectConversionContext.ConceptColumnSource(
						qualifier,
						DSL.table(DSL.name(qualifier)),
						SchemaSql.field(column, Object.class),
						List.of());
			}
			final ConnectorCompilation candidate = candidates.get(index);
			final String qualifier = candidate.plan().tables().cteName(ConceptCteStep.PREPROCESSING);
			final String name = values.asIds()
					? candidate.conceptIdColumn().orElse(column.physicalName())
					: column.physicalName();
			return new SelectConversionContext.ConceptColumnSource(
					qualifier,
					DSL.table(DSL.name(qualifier)),
					DSL.field(DSL.name(qualifier, name), Object.class),
					List.of());
		}).toList();
	}

	private static SelectConversionContext selectContext(TranslatorDialect dialect, SqlNameGenerator names,
														 ConnectorCtePlan plan, SqlIdColumns ids, ColumnDateRange validityDate,
														 Optional<ColumnDateRange> stratificationDate, String connectorName, String alias) {
		return new SelectConversionContext(dialect, names, plan.tables(), ids,
				Optional.of(validityDate.asValidityDateRange(connectorName)), stratificationDate, alias, Map.of(), List.of(), Optional.of(validityDate));
	}

	private static SelectConversionContext selectContext(TranslatorDialect dialect, SqlNameGenerator names,
														 ConnectorCtePlan plan, SqlIdColumns ids, ColumnDateRange validityDate,
														 Optional<ColumnDateRange> stratificationDate, String connectorName, String alias,
														 List<SelectConversionContext.ConceptColumnSource> conceptColumnSources) {
		return new SelectConversionContext(dialect, names, plan.tables(), ids,
				Optional.of(validityDate.asValidityDateRange(connectorName)), stratificationDate, alias, Map.of(),
				conceptColumnSources, Optional.of(validityDate));
	}

	private static ColumnDateRange validityDate(ResolvedValidityDate value, Optional<DateRange> restriction,
												TranslatorDialect dialect) {
		ColumnDateRange physical = switch (value) {
			case ResolvedValidityDate.None ignored ->
					restriction.map(dialect::dateRangeLiteral).orElseGet(dialect::unboundedDateRange);
			case ResolvedValidityDate.Point point -> dialect.dateRange(SchemaSql.field(point.column(), Date.class),
					SchemaSql.field(point.column(), Date.class));
			case ResolvedValidityDate.Range range -> dialect.dateRange(SchemaSql.field(range.start(), Date.class),
					SchemaSql.field(range.end(), Date.class));
		};
		if (restriction.isEmpty() || value instanceof ResolvedValidityDate.None) {
			return physical;
		}
		ColumnDateRange bounds = dialect.dateRangeLiteral(restriction.orElseThrow());
		return ColumnDateRange.of(
				DSL.when(physical.getStart().lessThan(bounds.getStart()), bounds.getStart()).otherwise(physical.getStart()),
				DSL.when(physical.getEnd().greaterThan(bounds.getEnd()), bounds.getEnd()).otherwise(physical.getEnd()));
	}

	private static Optional<Condition> validityPresentCondition(ResolvedValidityDate value) {
		return switch (value) {
			case ResolvedValidityDate.None ignored -> Optional.empty();
			case ResolvedValidityDate.Point point ->
					Optional.of(SchemaSql.field(point.column(), Object.class).isNotNull());
			case ResolvedValidityDate.Range range ->
					Optional.of(SchemaSql.field(range.start(), Object.class).isNotNull()
							.or(SchemaSql.field(range.end(), Object.class).isNotNull()));
		};
	}

	private static boolean isEventDateSelect(ResolvedSelect select) {
		return select instanceof BuiltInSelects.EventDateUnion
				|| select instanceof BuiltInSelects.EventDurationSum
				|| select instanceof BuiltInSelects.Quarter;
	}

	private record ConnectorCompilation(
			ResolvedConnector connector, ConnectorCtePlan plan, QueryStep step, Optional<String> conceptIdColumn
	) {
	}
}

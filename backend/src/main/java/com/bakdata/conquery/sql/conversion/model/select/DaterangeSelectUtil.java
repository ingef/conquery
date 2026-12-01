package com.bakdata.conquery.sql.conversion.model.select;

import static com.bakdata.conquery.sql.conversion.cqelement.concept.ConceptCteStep.*;
import static com.bakdata.conquery.sql.conversion.cqelement.intervalpacking.IntervalPackingCteStep.INTERVAL_COMPLETE;
import static org.jooq.impl.DSL.*;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.concepts.DaterangeSelectOrFilter;
import com.bakdata.conquery.models.datasets.concepts.select.Select;
import com.bakdata.conquery.models.identifiable.LabeledNamespaceIdentifiable;
import com.bakdata.conquery.sql.conversion.Context;
import com.bakdata.conquery.sql.conversion.cqelement.concept.ConceptCteStep;
import com.bakdata.conquery.sql.conversion.cqelement.concept.ConnectorSqlTables;
import com.bakdata.conquery.sql.conversion.cqelement.concept.FilterContext;
import com.bakdata.conquery.sql.conversion.cqelement.concept.IntervalPackingSelectsCte;
import com.bakdata.conquery.sql.conversion.cqelement.intervalpacking.IntervalPackingContext;
import com.bakdata.conquery.sql.conversion.cqelement.intervalpacking.IntervalPackingCteStep;
import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.conversion.model.ColumnDateRange;
import com.bakdata.conquery.sql.conversion.model.CteStep;
import com.bakdata.conquery.sql.conversion.model.PartitioningUtil;
import com.bakdata.conquery.sql.conversion.model.QueryStep;
import com.bakdata.conquery.sql.conversion.model.SqlIdColumns;
import com.bakdata.conquery.sql.conversion.model.SqlTables;
import com.bakdata.conquery.sql.conversion.model.filter.SqlFilters;
import com.bakdata.conquery.sql.conversion.model.filter.WhereClauses;
import com.bakdata.conquery.sql.conversion.model.filter.WhereCondition;
import org.jooq.Condition;
import org.jooq.Field;

public class DaterangeSelectUtil {

	/**
	 * Aggregates the daterange of a corresponding {@link DaterangeSelectOrFilter} and applies the respective converted aggregation via
	 * {@link IntervalPackingSelectsCte}s using additional predecessor tables.
	 */
	public static <S extends Select & DaterangeSelectOrFilter> ConnectorSqlSelects createForSelect(
			S select,
			AggregationFunction aggregationFunction,
			SelectContext<ConnectorSqlTables> context
	) {
		String alias = context.getNameGenerator().selectName(select);
		SqlFunctionProvider functionProvider = context.getFunctionProvider();

		ColumnDateRange daterange = functionProvider.forArbitraryDateRange(select).as(alias);
		List<SqlSelect> rootSelects = daterange.toFields().stream()
											   .map(FieldWrapper::new)
											   .collect(Collectors.toList());

		SqlTables daterangeSelectTables = createTables(alias, context.getTables(), context);
		QueryStep lastIntervalPackingStep = applyIntervalPacking(
				daterange,
				daterangeSelectTables,
				context.getIds(),
				context.getTables(),
				context.getDialectBundle(),
				List.of()
		);

		ColumnDateRange qualified = daterange.qualify(daterangeSelectTables.getPredecessor(INTERVAL_PACKING_SELECTS));
		FieldWrapper<?> aggregationField = aggregationFunction.apply(qualified, alias, functionProvider);

		QueryStep intervalPackingSelectsStep = IntervalPackingSelectsCte.forSelect(
				lastIntervalPackingStep,
				qualified,
				aggregationField,
				daterangeSelectTables,
				context.getDialectBundle()
		);

		ConnectorSqlTables tables = context.getTables();
		ExtractingSqlSelect<?> finalSelect = aggregationField.qualify(tables.getPredecessor(ConceptCteStep.AGGREGATION_FILTER));

		return ConnectorSqlSelects.builder()
								  .preprocessingSelects(rootSelects)
								  .additionalPredecessor(Optional.of(intervalPackingSelectsStep))
								  .finalSelect(finalSelect)
								  .build();
	}

	/**
	 * Aggregates the daterange of a corresponding {@link DaterangeSelectOrFilter} and applies the respective converted aggregation via
	 * {@link IntervalPackingSelectsCte}s using additional predecessor tables. Finally, the filter condition is created.
	 */
	public static SqlFilters createForFilter(
			DaterangeSelectOrFilter filter,
			AggregationFunction aggregationFunction,
			Function<Field<?>, WhereCondition> filterFunction,
			FilterContext<?> context
	) {
		return createForFilter(filter, List.of(), aggregationFunction, filterFunction, context);
	}

	public static SqlFilters createForFilter(
			DaterangeSelectOrFilter filter,
			List<Column> distinctByColumns,
			AggregationFunction aggregationFunction,
			Function<Field<?>, WhereCondition> filterFunction,
			FilterContext<?> context
	) {
		String alias = context.getNameGenerator().selectName((LabeledNamespaceIdentifiable<?>) filter);
		SqlFunctionProvider functionProvider = context.getDialectBundle().getFunctionProvider();

		ColumnDateRange daterange = functionProvider.forArbitraryDateRange(filter).as(alias);
		final List<SqlSelect> rootSelects = new ArrayList<>(daterange.toFields().stream()
																					 .map(FieldWrapper::new)
																					 .collect(Collectors.toList()));
		// Duration sums interval-pack their input before aggregating it. Distinct-by therefore has to filter the source rows here: after interval packing,
		// duplicate events can no longer be identified by their distinct-by values.
		final List<Condition> intervalPackingConditions = new ArrayList<>();

		if (!distinctByColumns.isEmpty()) {
			// This is the SQL equivalent of DistinctValuesWrapperAggregator: its seen-value set is reset per entity, so the row number is partitioned by
			// entity IDs and the complete distinct-by tuple.
			final List<ExtractingSqlSelect<?>> distinctByRootSelects = distinctByColumns.stream()
																		  .map(column -> new ExtractingSqlSelect<>(
																				  context.getTables().getRootTable(),
																				  column.getName(),
																				  Object.class
																		  ))
																		  .collect(Collectors.toList());
			rootSelects.addAll(distinctByRootSelects);

			final List<? extends Field<?>> distinctByFields = distinctByRootSelects.stream()
																	.map(ExtractingSqlSelect::select)
																	.toList();
			final FieldWrapper<Integer> rowNumber = PartitioningUtil.rowNumber(context.getPreprocessingIds(), distinctByFields, alias);
			rootSelects.add(rowNumber);

			final String preprocessingCteName = context.getTables().cteName(PREPROCESSING);
			// DistinctValuesWrapperAggregator.consumeEvent ignores a tuple when all its values are absent and forwards only the first event for every
			// other tuple. Combining these two conditions reproduces that behavior before the dateranges enter interval packing.
			final Condition anyDistinctByValuePresent = distinctByRootSelects.stream()
																		 .map(select -> select.qualify(preprocessingCteName).select().isNotNull())
																		 .reduce(Condition::or)
																		 .orElseThrow();
			final Condition firstDistinctRow = rowNumber.qualify(preprocessingCteName).select().eq(inline(1));
			intervalPackingConditions.add(firstDistinctRow.and(anyDistinctByValuePresent));
		}

		SqlTables daterangeSelectTables = createTables(alias, context.getTables(), context);
		QueryStep lastIntervalPackingStep = applyIntervalPacking(
				daterange,
				daterangeSelectTables,
				context.getIds(),
				context.getTables(),
				context.getDialectBundle(),
				intervalPackingConditions
		);

		ColumnDateRange qualified = daterange.qualify(daterangeSelectTables.getPredecessor(INTERVAL_PACKING_SELECTS));
		FieldWrapper<?> aggregationField = aggregationFunction.apply(qualified, alias, functionProvider);

		QueryStep intervalPackingSelectsStep = IntervalPackingSelectsCte.forSelect(
				lastIntervalPackingStep,
				qualified,
				aggregationField,
				daterangeSelectTables,
				context.getDialectBundle()
		);

		ConnectorSqlSelects sqlSelects = ConnectorSqlSelects.builder()
															.preprocessingSelects(rootSelects)
															.additionalPredecessor(Optional.of(intervalPackingSelectsStep))
															.build();

		ConnectorSqlTables tables = context.getTables();
		Field<?> qualifiedAggregationField = aggregationField.qualify(tables.getPredecessor(ConceptCteStep.AGGREGATION_FILTER)).select();
		WhereClauses whereClauses = WhereClauses.builder().groupFilter(filterFunction.apply(qualifiedAggregationField)).build();

		return new SqlFilters(sqlSelects, whereClauses);
	}

	public static FieldWrapper<BigDecimal> createDurationSumSqlSelect(String alias, ColumnDateRange validityDate, SqlFunctionProvider functionProvider) {
		Field<Integer> dateDistanceInDays = functionProvider.dateDistance(ChronoUnit.DAYS, validityDate.getStart(), validityDate.getEnd());
		Field<BigDecimal> durationSum = sum(when(containsInfinityDate(validityDate, functionProvider), inline(null, Integer.class))
													.otherwise(dateDistanceInDays)
		)
				.as(alias);
		return new FieldWrapper<>(durationSum);
	}

	private static Condition containsInfinityDate(ColumnDateRange validityDate, SqlFunctionProvider functionProvider) {
		Field<Date> negativeInfinity = functionProvider.getMinDateExpression();
		Field<Date> positiveInfinity = functionProvider.getMaxDateExpression();

		return validityDate.getStart().eq(negativeInfinity).or(validityDate.getEnd().eq(positiveInfinity));
	}

	private static SqlTables createTables(String alias, ConnectorSqlTables connectorTables, Context context) {
		Map<CteStep, CteStep> predecessorMapping = new HashMap<>();
		String preprocessingCteName = connectorTables.cteName(PREPROCESSING);
		predecessorMapping.putAll(IntervalPackingCteStep.getMappings(context.getDialectBundle()));
		if (context.getDialectBundle().supportsSingleColumnRanges()) {
			predecessorMapping.put(UNNEST_DATE, INTERVAL_COMPLETE);
			predecessorMapping.put(INTERVAL_PACKING_SELECTS, UNNEST_DATE);
		}
		else {
			predecessorMapping.put(INTERVAL_PACKING_SELECTS, INTERVAL_COMPLETE);
		}
		Map<CteStep, String> cteNameMap = CteStep.createCteNameMap(predecessorMapping.keySet(), alias, context.getNameGenerator());
		return new SqlTables(preprocessingCteName, cteNameMap, predecessorMapping);
	}

	private static QueryStep applyIntervalPacking(
			ColumnDateRange daterange,
			SqlTables dateUnionTables,
			SqlIdColumns idColumns,
			ConnectorSqlTables connectorSqlTables,
			DialectBundle sqlDialect,
			List<Condition> conditions
	) {
		String preprocessingCteName = connectorSqlTables.cteName(PREPROCESSING);
		final IntervalPackingContext intervalPackingContext = IntervalPackingContext.builder()
																						.ids(idColumns.qualify(preprocessingCteName))
																						.daterange(daterange.qualify(preprocessingCteName))
																						.conditions(conditions)
																						.tables(dateUnionTables)
																						.build();

		return sqlDialect
				.getIntervalPacker()
				.aggregateAsArbitrarySelect(intervalPackingContext);
	}

	@FunctionalInterface
	public interface AggregationFunction {
		FieldWrapper<?> apply(ColumnDateRange daterange, String alias, SqlFunctionProvider functionProvider);
	}

}

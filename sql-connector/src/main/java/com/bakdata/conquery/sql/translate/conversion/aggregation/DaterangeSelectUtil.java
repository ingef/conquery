package com.bakdata.conquery.sql.translate.conversion.aggregation;

import static com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep.PREPROCESSING;

import java.util.Optional;

import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.translate.conversion.select.SelectConversionContext;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingSelectPreparation;
import com.bakdata.conquery.sql.translate.query.interval.IntervalPackingSelectTranslator;
import lombok.experimental.UtilityClass;
import org.jooq.Field;

@UtilityClass
public class DaterangeSelectUtil {
	public static ConnectorSqlSelects createForSelect(
			DateColumns dates,
			AggregationFunction aggregationFunction,
			SelectConversionContext context
	) {
		final String alias = context.alias();
		final TranslatorDialect functionProvider = context.dialect();

		final ColumnDateRange daterange = DateAggregationConverters.dateRange(dates, new AggregationConversionContext(context.dialect(), context.nameGenerator(), context.tables(), context.ids(), alias)).as(alias);
		final IntervalPackingSelectPreparation preparation = prepareIntervalSelect(
				alias,
				daterange,
				context.ids(),
				context.tables(),
				context
		);
		final ColumnDateRange qualified = preparation.dateRange();
		final Field<?> aggregationField = aggregationFunction.apply(qualified, alias, functionProvider);

		final QueryStep intervalPackingSelectsStep = IntervalPackingSelectTranslator.translateArbitrarySelect(
				preparation.predecessor(),
				qualified,
				aggregationField,
				preparation.tables(),
				context.dialect()
		);

		return ConnectorSqlSelects.builder()
								  .preprocessingSelects(daterange.toFields())
								  .additionalPredecessor(Optional.of(intervalPackingSelectsStep))
								  .finalSelect(source -> QualifyingUtil.qualify(aggregationField, source))
								  .build();
	}

	private static IntervalPackingSelectPreparation prepareIntervalSelect(
			String alias,
			ColumnDateRange daterange,
			SqlIdColumns ids,
			SqlTables tables,
			SelectConversionContext context
	) {
		return IntervalPackingSelectTranslator.prepareArbitrarySelect(
				alias,
				tables.cteName(PREPROCESSING),
				ids,
				daterange,
				context.dialect(),
				context.nameGenerator()
		);
	}

	@FunctionalInterface
	public interface AggregationFunction {
		Field<?> apply(ColumnDateRange daterange, String alias, TranslatorDialect functionProvider);
	}

}

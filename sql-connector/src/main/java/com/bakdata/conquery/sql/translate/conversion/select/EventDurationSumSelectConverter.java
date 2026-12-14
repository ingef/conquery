package com.bakdata.conquery.sql.translate.conversion.select;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.temporal.ChronoUnit;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

public class EventDurationSumSelectConverter {

	public ConnectorSqlSelects connectorSelect(BuiltInSelects.EventDurationSum select, SelectConversionContext selectContext) {

		final Field<BigDecimal> durationSum = createEventDurationSumAggregation(select, selectContext);

		return ConnectorSqlSelects.builder()
								  .eventDateSelect(durationSum)
								  .finalSelect(source -> QualifyingUtil.qualify(durationSum, source))
								  .build();
	}

	public ConceptSqlSelects conceptSelect(BuiltInSelects.EventDurationSum select, SelectConversionContext selectContext) {

		final Field<BigDecimal> durationSum = createEventDurationSumAggregation(select, selectContext);
		final Field<?> finalSelect = QualifyingUtil.qualify(durationSum, selectContext.tables().getPredecessor(ConceptCteStep.UNIVERSAL_SELECTS));

		return ConceptSqlSelects.builder()
								.eventDateSelect(durationSum)
								.finalSelect(finalSelect)
								.build();
	}

	private Field<BigDecimal> createEventDurationSumAggregation(BuiltInSelects.EventDurationSum select, SelectConversionContext selectContext) {

		if (selectContext.validityDate().isEmpty()) { throw new IllegalArgumentException("Can't convert an EventDateUnionSelect without a validity date being present"); }
		final String predecessorCteName = selectContext.tables().getPredecessor(ConceptCteStep.INTERVAL_PACKING_SELECTS);
		final ColumnDateRange qualified = selectContext.validityDate().get().qualify(predecessorCteName);
		final ColumnDateRange asDualColumn = selectContext.dialect().toDualColumn(qualified);

		final TranslatorDialect functionProvider = selectContext.dialect();
		final String alias = selectContext.alias();

		return DSL.sum(
				DSL.when(containsInfinityDate(asDualColumn, functionProvider), DSL.inline(null, Integer.class))
						.otherwise(functionProvider.dateDistance(ChronoUnit.DAYS, asDualColumn.getStart(), asDualColumn.getEnd()))
		).as(alias);
	}

	private static Condition containsInfinityDate(ColumnDateRange validityDate, TranslatorDialect functionProvider) {
		final Field<Date> negativeInfinity = functionProvider.minimumDate();
		final Field<Date> positiveInfinity = functionProvider.maximumDate();
		return validityDate.getStart().eq(negativeInfinity).or(validityDate.getEnd().eq(positiveInfinity));
	}

}

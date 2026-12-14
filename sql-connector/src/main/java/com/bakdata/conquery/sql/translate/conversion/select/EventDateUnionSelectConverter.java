package com.bakdata.conquery.sql.translate.conversion.select;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConceptSqlSelects;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Field;

public class EventDateUnionSelectConverter {

	public ConnectorSqlSelects connectorSelect(BuiltInSelects.EventDateUnion select, SelectConversionContext selectContext) {

		final Field<?> stringAggregation = createEventDateUnionAggregation(select, selectContext);

		return ConnectorSqlSelects.builder()
								  .eventDateSelect(stringAggregation)
								  .finalSelect(source -> QualifyingUtil.qualify(stringAggregation, source))
								  .build();
	}

	public ConceptSqlSelects conceptSelect(BuiltInSelects.EventDateUnion select, SelectConversionContext selectContext) {

		final Field<?> stringAggregation = createEventDateUnionAggregation(select, selectContext);
		final Field<?> finalSelect = QualifyingUtil.qualify(stringAggregation, selectContext.tables().getPredecessor(ConceptCteStep.UNIVERSAL_SELECTS));

		return ConceptSqlSelects.builder()
								.eventDateSelect(stringAggregation)
								.finalSelect(finalSelect)
								.build();
	}

	private static Field<?> createEventDateUnionAggregation(BuiltInSelects.EventDateUnion select, SelectConversionContext selectContext) {

		if (selectContext.validityDate().isEmpty()) { throw new IllegalArgumentException("Can't convert an EventDateUnionSelect without a validity date being present"); }
		final ColumnDateRange validityDate = selectContext.validityDate().get();

		final TranslatorDialect functionProvider = selectContext.dialect();
		final String alias = selectContext.alias();

		final ColumnDateRange qualified = validityDate.qualify(selectContext.tables().getPredecessor(ConceptCteStep.INTERVAL_PACKING_SELECTS));
		return functionProvider.aggregateDateRanges(qualified.getStart(), qualified.getEnd()).as(alias);
	}

}

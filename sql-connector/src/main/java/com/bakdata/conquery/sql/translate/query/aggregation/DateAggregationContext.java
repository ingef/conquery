package com.bakdata.conquery.sql.translate.query.aggregation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.Qualifiable;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.select.SqlSelect;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import lombok.Builder;
import lombok.Value;

@Value
@Builder(toBuilder = true)
class DateAggregationContext implements Qualifiable<DateAggregationContext> {

	SqlIdColumns ids;
	List<SqlSelect> carryThroughSelects;
	SqlTables dateAggregationTables;
	DateAggregationDates dateAggregationDates;
	@Builder.Default
	Map<DateAggregationCteStep, QueryStep> dateAggregationSteps = new HashMap<>();
	TranslatorDialect translatorDialect;

	public DateAggregationContext withStep(DateAggregationCteStep dateAggregationCteStep, QueryStep queryStep) {
		this.dateAggregationSteps.put(dateAggregationCteStep, queryStep);
		return this;
	}

	public QueryStep getStep(DateAggregationCteStep dateAggregationCteStep) {
		return this.dateAggregationSteps.get(dateAggregationCteStep);
	}

	@Override
	public DateAggregationContext qualify(String qualifier) {
		return this.toBuilder()
				   .ids(this.ids.qualify(qualifier))
				   .carryThroughSelects(QualifyingUtil.qualify(this.carryThroughSelects, qualifier))
				   .dateAggregationDates(this.dateAggregationDates.qualify(qualifier))
				   .build();
	}

}

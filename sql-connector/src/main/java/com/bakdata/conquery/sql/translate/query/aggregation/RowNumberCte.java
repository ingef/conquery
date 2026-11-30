package com.bakdata.conquery.sql.translate.query.aggregation;

import java.util.ArrayList;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.PartitioningUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.ir.select.FieldWrapper;
import com.bakdata.conquery.sql.translate.ir.select.SqlSelect;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import org.jooq.Field;
import org.jooq.impl.DSL;

/**
 * Concept for date range inversion taken from <a href="https://explainextended.com/2009/11/09/inverting-date-ranges/">Inverting date ranges</a>.
 */
class RowNumberCte extends DateAggregationCte {

	public static final String ROW_NUMBER_FIELD_NAME = "row_number";

	@Override
	protected QueryStep.QueryStepBuilder convertStep(DateAggregationContext context, String predecessor) {

		SqlIdColumns ids = context.getIds();

		ColumnDateRange aggregatedValidityDate = context.getDateAggregationDates().getValidityDates().getFirst();
		Field<Integer> rowNumber = DSL.rowNumber().over(PartitioningUtil.partitionBy(ids).orderBy(aggregatedValidityDate.getStart()))
									  .as(ROW_NUMBER_FIELD_NAME);

		ArrayList<SqlSelect> selects = new ArrayList<>(context.getCarryThroughSelects());
		selects.add(new FieldWrapper<>(rowNumber));

		Selects rowNumberSelects = Selects.builder()
										  .ids(ids)
										  .validityDate(Optional.of(aggregatedValidityDate))
										  .sqlSelects(selects)
										  .build();

		return QueryStep.builder()
						.selects(rowNumberSelects)
						.fromTable(QueryStep.toTableLike(predecessor));
	}

	@Override
	public DateAggregationCteStep getCteStep() {
		return DateAggregationCteStep.ROW_NUMBER;
	}

}

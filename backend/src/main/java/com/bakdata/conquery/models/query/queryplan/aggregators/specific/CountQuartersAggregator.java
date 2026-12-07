package com.bakdata.conquery.models.query.queryplan.aggregators.specific;

import java.time.LocalDate;
import java.time.temporal.IsoFields;

import com.bakdata.conquery.models.common.CDate;
import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.events.Bucket;
import com.bakdata.conquery.models.query.QueryExecutionContext;
import com.bakdata.conquery.models.query.entity.Entity;
import com.bakdata.conquery.models.query.queryplan.aggregators.SingleColumnAggregator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import lombok.ToString;

/**
 * Counts the distinct calendar quarters covered by event dates and date ranges.
 */
@ToString(callSuper = true, onlyExplicitlyIncluded = true)
public class CountQuartersAggregator extends SingleColumnAggregator<Long> {

	private final IntSet quarters = new IntOpenHashSet();

	public CountQuartersAggregator(Column column) {
		super(column);
	}

	@Override
	public void init(Entity entity, QueryExecutionContext context) {
		quarters.clear();
	}

	@Override
	public void consumeEvent(Bucket bucket, int event) {
		if (!bucket.has(event, getColumn())) {
			return;
		}

		CDateRange dateRange = bucket.getAsDateRange(event, getColumn());

		if (dateRange.isAll()) {
			return;
		}

		// An open-ended event range contributes the quarter containing its finite bound.
		if (dateRange.isAtLeast()) {
			dateRange = CDateRange.exactly(dateRange.getMinValue());
		}
		else if (dateRange.isAtMost()) {
			dateRange = CDateRange.exactly(dateRange.getMaxValue());
		}

		final LocalDate start = CDate.toLocalDate(dateRange.getMinValue());
		final LocalDate end = CDate.toLocalDate(dateRange.getMaxValue());
		final int startQuarter = start.getYear() * 4 + start.get(IsoFields.QUARTER_OF_YEAR);
		final int endQuarter = end.getYear() * 4 + end.get(IsoFields.QUARTER_OF_YEAR);

		for (int quarter = startQuarter; quarter <= endQuarter; quarter++) {
			quarters.add(quarter);
		}
	}

	@Override
	public Long createAggregationResult() {
		return quarters.isEmpty() ? null : (long) quarters.size();
	}
}

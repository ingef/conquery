package com.bakdata.conquery.models.query.filter.event;

import java.util.Set;
import javax.annotation.Nullable;

import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.Table;
import com.bakdata.conquery.models.events.Bucket;
import com.bakdata.conquery.models.query.queryplan.filter.EventFilterNode;
import lombok.Data;

@Data
public class DateFilterNode extends EventFilterNode<CDateRange> {

	/**
	 * @implNote implicitly single column, or startColumn
	 */
	private final Column column;
	@Nullable
	private final Column endColumn;

	public DateFilterNode(CDateRange range, Column column, @Nullable Column endColumn) {
		super(range);
		this.column = column;
		this.endColumn = endColumn;
	}

	@Override
	public boolean checkEvent(Bucket bucket, int event) {
		if (endColumn == null) {
			if (!bucket.has(event, column)) {
				return false;
			}

			return filterValue.intersects(bucket.getAsDateRange(event, column));
		}

		if (!bucket.has(event, column)) {
			return false;
		}

		if (!bucket.has(event, endColumn)) {
			return false;
		}

		final int start = bucket.getDate(event, column);
		final int end = bucket.getDate(event, endColumn);

		if (start > end) {
			return false;
		}

		return filterValue.getMinValue() <= start && filterValue.getMaxValue() >= end;
	}

	@Override
	public void collectRequiredTables(Set<Table> requiredTables) {
		requiredTables.add(column.getTable());
	}
}

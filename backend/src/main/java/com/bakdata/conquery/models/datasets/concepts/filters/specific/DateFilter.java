package com.bakdata.conquery.models.datasets.concepts.filters.specific;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

import com.bakdata.conquery.apiv1.frontend.FrontendFilterConfiguration;
import com.bakdata.conquery.apiv1.frontend.FrontendFilterType;
import com.bakdata.conquery.io.cps.CPSType;
import com.bakdata.conquery.models.common.Range;
import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.config.ConqueryConfig;
import com.bakdata.conquery.models.datasets.concepts.DaterangeSelectOrFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.EventFilter;
import com.bakdata.conquery.models.datasets.concepts.filters.Filter;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.models.query.filter.event.DateFilterNode;
import lombok.Getter;
import lombok.Setter;

/** Matches events whose configured date or interval intersects the requested range. */
@Getter
@Setter
@CPSType(id = "DATE_INTERSECT", base = Filter.class)
public class DateFilter extends EventFilter<Range<LocalDate>> implements DaterangeSelectOrFilter {

	@Nullable
	private ColumnId column;
	@Nullable
	private ColumnId startColumn;
	@Nullable
	private ColumnId endColumn;

	@Override
	public List<ColumnId> getRequiredColumns() {
		return isSingleColumnDaterange() ? List.of(column) : Arrays.asList(startColumn, endColumn);
	}

	@Override
	public void configureFrontend(FrontendFilterConfiguration.Top configuration, ConqueryConfig config) {
		configuration.setType(FrontendFilterType.Fields.DATE_RANGE);
	}

	@Override
	public DateFilterNode createFilterNode(Range<LocalDate> value) {
		final CDateRange range = CDateRange.of(value);
		return isSingleColumnDaterange()
			   ? new DateFilterNode(range, column.resolve(), null)
			   : new DateFilterNode(range, startColumn.resolve(), endColumn.resolve());
	}
}

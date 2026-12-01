package com.bakdata.conquery.sql.conversion.model.filter;

import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.SelectFilter;
import com.bakdata.conquery.models.datasets.concepts.select.connector.specific.MappableSingleColumnSelect;
import com.bakdata.conquery.sql.conversion.cqelement.concept.ConceptCteStep;
import com.bakdata.conquery.sql.conversion.cqelement.concept.FilterContext;
import com.bakdata.conquery.sql.conversion.model.select.ConnectorSqlSelects;
import com.bakdata.conquery.sql.conversion.model.select.ExtractingSqlSelect;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

abstract class AbstractSelectFilterConverter<F extends SelectFilter<T>, T> implements FilterConverter<F, T> {

	@Override
	public SqlFilters convertToSqlFilter(F filter, FilterContext<T> filterContext) {

		final ExtractingSqlSelect<String> rootSelect = new ExtractingSqlSelect<>(
				filterContext.getTables().getPredecessor(ConceptCteStep.PREPROCESSING),
				filter.getColumn().getColumn(),
				String.class
		);
		final Field<String> field = MappableSingleColumnSelect.getSubstringField(rootSelect.select(), filter.getSubstringRange());

		final WhereCondition condition = new MultiSelectCondition(
				field,
				getValues(filterContext),
				filterContext.getFunctionProvider()
		);

		return new SqlFilters(
				ConnectorSqlSelects.none(),
				WhereClauses.builder()
							.eventFilter(condition)
							.build()
		);
	}

	@Override
	public Condition convertForTableExport(F filter, FilterContext<T> filterContext) {
		final Column column = filter.getColumn().resolve();
		final String tableName = column.getTable().getName();
		final String columnName = column.getName();
		final Field<String> columnField = DSL.field(DSL.name(tableName, columnName), String.class);
		final Field<String> field = MappableSingleColumnSelect.getSubstringField(columnField, filter.getSubstringRange());
		return new MultiSelectCondition(field, getValues(filterContext), filterContext.getFunctionProvider()).condition();
	}

	protected abstract String[] getValues(FilterContext<T> filterContext);
}

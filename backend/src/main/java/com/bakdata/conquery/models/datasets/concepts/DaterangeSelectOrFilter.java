package com.bakdata.conquery.models.datasets.concepts;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.models.datasets.Table;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.util.validation.ResolvableId;
import com.bakdata.conquery.util.validation.SupportedColumnTypes;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.dropwizard.validation.ValidationMethod;

public interface DaterangeSelectOrFilter {

	//TODO consider dropping this and require single column to just be same in start and end?
	@ResolvableId
	@SupportedColumnTypes({MajorTypeId.DATE_RANGE,MajorTypeId.DATE})
	ColumnId getColumn();

	@ResolvableId
	@SupportedColumnTypes(MajorTypeId.DATE)
	ColumnId getStartColumn();

	@ResolvableId
	@SupportedColumnTypes(MajorTypeId.DATE)
	ColumnId getEndColumn();

	@JsonIgnore
	default boolean isSingleColumnDaterange() {
		return getColumn() != null;
	}

	@JsonIgnore
	default Table getTable() {
		if (getColumn() != null) {
			return getColumn().resolve().getTable();
		}
		// start and end column are of the same table, so it does not matter which one we choose
		return getStartColumn().resolve().getTable();
	}

	@JsonIgnore
	@ValidationMethod(message = "Single column date range (set via column) and two column date range (set via startColumn and endColumn) are exclusive.")
	default boolean isExclusiveDateRange() {
		if (getColumn() == null) {
			return getStartColumn() != null && getEndColumn() != null;
		}
		return getStartColumn() == null && getEndColumn() == null;
	}

	@JsonIgnore
	@ValidationMethod(message = "Start and end column must be part of the same table.")
	default boolean isOfSameTable() {
		if (getColumn() != null || getStartColumn() == null || getEndColumn() == null) {
			return true;
		}
		return getStartColumn().getTable().equals(getEndColumn().getTable());
	}

}

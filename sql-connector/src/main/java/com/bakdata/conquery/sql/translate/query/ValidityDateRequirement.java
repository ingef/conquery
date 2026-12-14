package com.bakdata.conquery.sql.translate.query;

import java.util.List;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;

/** The strongest use of a connector's validity dates within a translation step. */
public enum ValidityDateRequirement {
	PREDICATE_ONLY,
	EVENT,
	PACKED;

	public static ValidityDateRequirement forOutput(boolean includeValidityDate) {
		return includeValidityDate ? PACKED : PREDICATE_ONLY;
	}

	static ValidityDateRequirement forSelects(List<ResolvedSelect> selects) {
		ValidityDateRequirement requirement = PREDICATE_ONLY;
		for (final ResolvedSelect select : selects) {
			if (select instanceof BuiltInSelects.EventDateUnion
					|| select instanceof BuiltInSelects.EventDurationSum
					|| select instanceof BuiltInSelects.Quarter) {
				return PACKED;
			}
			if (select instanceof BuiltInSelects.Values values
					&& (values.operation() == BuiltInSelects.ValueOperation.FIRST
						|| values.operation() == BuiltInSelects.ValueOperation.LAST)) {
				requirement = EVENT;
			}
		}
		return requirement;
	}
}

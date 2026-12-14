package com.bakdata.conquery.sql.translate.conversion.select;

import static org.jooq.impl.DSL.*;

import java.util.Optional;

import com.bakdata.conquery.sql.model.range.SubstringRange;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import lombok.experimental.UtilityClass;
import org.jooq.Field;

/** SQL portion of the backend's mappable single-column select. */
@UtilityClass
public class SubstringSelect {

	public static Field<String> getSubstringSelect(ResolvedColumn column, Optional<SubstringRange> substringRange, String rootTable, String alias) {
		final Field<String> field = getSubstringField(column, substringRange, rootTable);
		return alias == null ? field : field.as(name(alias));
	}

	static Field<String> getSubstringField(ResolvedColumn column, Optional<SubstringRange> substringRange, String rootTable) {
		final Field<String> field = SchemaSql.field(rootTable, column, String.class);
		if (substringRange.isEmpty()) {
			return field;
		}
		final SubstringRange range = substringRange.get();
		final int start = 1 + range.startInclusive();
		return range.endExclusive().isEmpty()
				? substring(field, start)
				: substring(field, start, range.endExclusive().get() - range.startInclusive());
	}
}

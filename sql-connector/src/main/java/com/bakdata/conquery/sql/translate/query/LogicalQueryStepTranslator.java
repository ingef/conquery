package com.bakdata.conquery.sql.translate.query;

import java.util.List;

import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.sql.model.schema.EntitySchema;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.JoinMode;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import lombok.experimental.UtilityClass;

/** Composes compiled child steps for a logical conjunction or disjunction. */
@UtilityClass
public final class LogicalQueryStepTranslator {

	public static QueryStep translate(
			List<QueryStep> childSteps,
			JoinMode joinMode,
			DateAggregationAction dateAggregationAction,
			boolean createExists,
			EntitySchema entitySchema,
			TranslatorDialect translatorDialect,
			SqlNameGenerator nameGenerator
	) {
		final QueryStep joined = QueryStepComposer.joinSteps(
				childSteps,
				joinMode,
				dateAggregationAction,
				entitySchema,
				translatorDialect,
				nameGenerator
		);
		if (!createExists) {
			return joined;
		}
		// Single-child logical nodes share their child's CTE, but each requested result needs its own alias.
		final String alias = joined.getSelects().getFields().stream().anyMatch(field -> field.getName().equals(joined.getCteName()))
				? nameGenerator.joinedNodeName(joinMode) : joined.getCteName();
		return joined.addExistence(alias);
	}
}

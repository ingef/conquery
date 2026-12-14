package com.bakdata.conquery.sql.translate.query.concept;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import com.bakdata.conquery.sql.translate.ir.QueryStep;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;
import org.jooq.Field;

/** Groups select expressions by the concept-connector CTE phase that consumes them. */
@Value
@Builder
public class ConnectorSqlSelects {

	@Singular
	List<Field<?>> preprocessingSelects;

	/** Empty when the select is used only for event filtering during preprocessing. */
	@Singular
	List<Field<?>> aggregationSelects;

	/** Selects applied to the aggregated validity date. */
	@Singular
	List<Field<?>> eventDateSelects;

	/** Empty when the select is used only during aggregation. */
	@Singular
	List<Function<String, Field<?>>> finalSelects;

	@Singular("existenceAlias")
	Set<String> existenceAliases;

	/** An additional query-step predecessor required by these selects. */
	@Builder.Default
	Optional<QueryStep> additionalPredecessor = Optional.empty();

	public static ConnectorSqlSelects none() {
		return ConnectorSqlSelects.builder().build();
	}
}

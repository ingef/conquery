package com.bakdata.conquery.sql.translate.query.concept;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.bakdata.conquery.sql.translate.ir.QueryStep;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;
import org.jooq.Field;

/** Groups final concept selects and any auxiliary query step needed to calculate them. */
@Value
@Builder
public class ConceptSqlSelects {

	@Builder.Default
	Optional<QueryStep> additionalPredecessor = Optional.empty();

	@Singular
	List<Field<?>> eventDateSelects;

	@Singular
	List<Field<?>> finalSelects;

	@Singular("existenceAlias")
	Set<String> existenceAliases;
}

package com.bakdata.conquery.sql.translate.query;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.bakdata.conquery.models.query.DateAggregationAction;
import com.bakdata.conquery.sql.model.ResolvedQuery;
import com.bakdata.conquery.sql.model.node.AllEntitiesNode;
import com.bakdata.conquery.sql.model.node.AndNode;
import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.node.DateRestrictionNode;
import com.bakdata.conquery.sql.model.node.ExternalNode;
import com.bakdata.conquery.sql.model.node.NegationNode;
import com.bakdata.conquery.sql.model.node.OrNode;
import com.bakdata.conquery.sql.model.node.QueryNode;
import com.bakdata.conquery.sql.model.range.DateRange;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.JoinMode;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;

/** Compiles a resolved query graph to reusable query-step IR without rendering a final projection. */
public final class ResolvedQueryStepTranslator {

	public TranslatedQuerySteps translate(
			ResolvedQuery query,
			TranslatorDialect dialect,
			SqlNameGenerator names,
			Optional<QueryStep> stratificationTable
	) {
		return translate(query, dialect, names, stratificationTable, ValidityDateRequirement.forOutput(query.includeValidityDate()));
	}

	public TranslatedQuerySteps translate(
			ResolvedQuery query,
			TranslatorDialect dialect,
			SqlNameGenerator names,
			Optional<QueryStep> stratificationTable,
			ValidityDateRequirement requirement
	) {
		final Optional<DateAggregationAction> rootNegation = negationAction(query.root());
		final CompiledNode compiled = translateNode(
				query.root(), query, dialect, names, false, Optional.empty(), stratificationTable,
				rootNegation.isPresent() ? ValidityDateRequirement.PREDICATE_ONLY : requirement);
		final QueryStep root = compiled.step().isNegate()
				? QueryStepComposer.antiJoinWithAllEntities(compiled.step(), query.entitySchema(), rootNegation.orElse(DateAggregationAction.BLOCK), dialect)
				: compiled.step();
		return new TranslatedQuerySteps(ExistenceProjection.apply(query.root(), compiled, root, names), compiled.externalValues());
	}

	static Optional<DateAggregationAction> negationAction(QueryNode node) {
		return switch (node) {
			case NegationNode negation -> Optional.of(negation.dateAction());
			case DateRestrictionNode restriction -> negationAction(restriction.child());
			default -> Optional.empty();
		};
	}

	private static CompiledNode translateNode(
			QueryNode node,
			ResolvedQuery query,
			TranslatorDialect dialect,
			SqlNameGenerator names,
			boolean negate,
			Optional<DateRange> restriction,
			Optional<QueryStep> stratificationTable,
			ValidityDateRequirement requirement
	) {
		return switch (node) {
			case AllEntitiesNode all -> new CompiledNode(
					AllEntitiesQueryStepTranslator.translate(all, query.entitySchema(), dialect,
						names.reusableStepName("all_ids")).toBuilder().negate(negate).build(), Optional.empty());
			case ExternalNode external -> {
				final ExternalQuerySteps steps = ExternalQueryStepTranslator.translate(
						external, negate, restriction, dialect, names);
				yield new CompiledNode(steps.entities(), steps.values());
			}
			case DateRestrictionNode restricted -> translateNode(
					restricted.child(), query, dialect, names, negate, Optional.of(restricted.dateRange()),
					stratificationTable, requirement);
			case NegationNode negation -> translateNode(
					negation.child(), query, dialect, names, true, restriction, stratificationTable, requirement);
			case AndNode and -> translateLogical(and.children(), JoinMode.INNER, and.dateAction(), and.createExists(),
					query, dialect, names, negate, restriction, stratificationTable, requirement);
			case OrNode or -> translateLogical(or.children(), JoinMode.FULL_OUTER, or.dateAction(), or.createExists(),
					query, dialect, names, negate, restriction, stratificationTable, requirement);
			case ConceptNode concept -> new CompiledNode(
					ResolvedConceptTranslator.translate(concept, query.entitySchema(), dialect, names, negate, restriction,
							stratificationTable, requirement),
					Optional.empty());
		};
	}

	private static CompiledNode translateLogical(
			List<QueryNode> children,
			JoinMode mode,
			DateAggregationAction action,
			boolean createExists,
			ResolvedQuery query,
			TranslatorDialect dialect,
			SqlNameGenerator names,
			boolean negate,
			Optional<DateRange> restriction,
			Optional<QueryStep> stratificationTable,
			ValidityDateRequirement requirement
	) {
		// The composer joins negative operands together before using them in an anti-join (AND)
		// or inverting their intervals (OR). Check temporal dependencies within each group.
		final Predicate<QueryNode> negated = child -> negate || negationAction(child).isPresent();
		final Map<Boolean, List<QueryNode>> groups = children.stream().collect(Collectors.partitioningBy(negated));
		final ValidityDateRequirement positive = childRequirement(groups.get(false), action, requirement);
		final boolean invert = mode == JoinMode.FULL_OUTER && !groups.get(false).isEmpty();
		final ValidityDateRequirement negative = childRequirement(groups.get(true), action,
				invert ? requirement : ValidityDateRequirement.PREDICATE_ONLY);
		final List<CompiledNode> compiled = children.stream()
				.map(child -> translateNode(child, query, dialect, names, negate, restriction, stratificationTable,
						negated.test(child) ? negative : positive)).toList();
		final QueryStep step = LogicalQueryStepTranslator.translate(compiled.stream().map(CompiledNode::step).toList(),
				mode, action, createExists, query.entitySchema(), dialect, names);
		final Optional<QueryStep> external = compiled.stream().flatMap(value -> value.externalValues().stream())
				.reduce((first, second) -> second);
		return new CompiledNode(step, external, compiled);
	}

	private static ValidityDateRequirement childRequirement(
			List<QueryNode> children, DateAggregationAction action, ValidityDateRequirement requirement
	) {
		if (action == DateAggregationAction.BLOCK) {
			return ValidityDateRequirement.PREDICATE_ONLY;
		}
		// Intersections filter UNKNOWN overlaps. Merging nullable inputs can also discard rows
		// with no non-null range, even if the caller only reads IDs.
		if (children.size() > 1 && (action == DateAggregationAction.INTERSECT
				|| children.stream().anyMatch(ResolvedQueryStepTranslator::mayProduceEmptyDates))) {
			return ValidityDateRequirement.PACKED;
		}
		return requirement;
	}

	private static boolean mayProduceEmptyDates(QueryNode node) {
		return switch (node) {
			case ConceptNode concept -> concept.dateAction() == DateAggregationAction.BLOCK;
			case DateRestrictionNode restriction -> mayProduceEmptyDates(restriction.child());
			case NegationNode negation -> mayProduceEmptyDates(negation.child());
			default -> true;
		};
	}

	/** Retain the original operand order even when the SQL composer partitions children by negation. */
	record CompiledNode(QueryStep step, Optional<QueryStep> externalValues, List<CompiledNode> children) {
		CompiledNode(QueryStep step, Optional<QueryStep> externalValues) {
			this(step, externalValues, List.of());
		}
	}

	public record TranslatedQuerySteps(QueryStep step, Optional<QueryStep> externalValues) {
	}
}

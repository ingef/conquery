package com.bakdata.conquery.sql.translate.query;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.bakdata.conquery.sql.model.node.AndNode;
import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.node.DateRestrictionNode;
import com.bakdata.conquery.sql.model.node.NegationNode;
import com.bakdata.conquery.sql.model.node.OrNode;
import com.bakdata.conquery.sql.model.node.QueryNode;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.naming.SqlNameGenerator;
import com.bakdata.conquery.sql.translate.query.ResolvedQueryStepTranslator.CompiledNode;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * An existence result describes the original node, even when an enclosing join discarded its row.
 * Resolve only the missing results, after the ID and date plan has been built.
 */
final class ExistenceProjection {

	private final SqlNameGenerator names;
	private final Selects result;
	private final String resultName;
	private final Map<String, String> lookups = new HashMap<>();
	private final Map<String, Field<Integer>> replacements = new HashMap<>();
	private Table<?> from;

	private ExistenceProjection(QueryStep root, SqlNameGenerator names) {
		this.names = names;
		result = root.getQualifiedSelects();
		resultName = root.getCteName();
		from = DSL.table(DSL.name(resultName));
	}

	static QueryStep apply(QueryNode node, CompiledNode compiled, QueryStep root, SqlNameGenerator names) {
		if (root.getSelects().getExistenceAliases().isEmpty()) {
			return root;
		}
		final ExistenceProjection projection = new ExistenceProjection(root, names);
		projection.visit(node, compiled, true, !compiled.step().isNegate());
		if (projection.replacements.isEmpty()) {
			return root;
		}
		final Selects.SelectsBuilder selects = projection.result.toBuilder().clearFields();
		for (final Field<?> field : projection.result.getFields()) {
			final Field<Integer> replacement = projection.replacements.get(field.getName());
			selects.field(replacement == null ? field : replacement.as(field.getName()));
		}
		return QueryStep.builder()
				.cteName(names.reusableStepName("existence"))
				.selects(selects.build())
				.fromTable(projection.from)
				.predecessor(root)
				.build();
	}

	// visible means the projected marker still describes this node; required means every result row matched it.
	private Match visit(QueryNode node, CompiledNode compiled, boolean visible, boolean required) {
		return switch (node) {
			case DateRestrictionNode restriction -> visit(restriction.child(), compiled, visible, required);
			case NegationNode negation -> {
				final Match original = visit(negation.child(), compiled, visible, required && !compiled.step().isNegate());
				// The composer consumes one negation flag on a leaf, including for nested NOTs.
				final boolean direct = compiled.step().isNegate() && ResolvedQueryStepTranslator.negationAction(negation.child()).isEmpty();
				yield new Match(() -> original.condition().get().not(), direct);
			}
			case AndNode and -> logical(and.children(), compiled, true, and.createExists(), visible, required);
			case OrNode or -> logical(or.children(), compiled, false, or.createExists(), visible, required);
			default -> leaf(node, compiled.step(), visible, required);
		};
	}

	private Match logical(List<QueryNode> nodes, CompiledNode compiled, boolean and, boolean requested,
						  boolean visible, boolean required) {
		final List<CompiledNode> children = compiled.children();
		final long negatives = children.stream().filter(child -> child.step().isNegate()).count();
		final List<Match> matches = new ArrayList<>();
		for (int index = 0; index < children.size(); index++) {
			final CompiledNode child = children.get(index);
			final boolean negative = child.step().isNegate();
			// A failed conjunction hides partial matches. This also applies to the group on the right of an anti-join.
			final boolean mandatory = required && and && !negative;
			final boolean retained = visible && (and
					? required && (!negative || negatives == 1)
					: !negative || required);
			matches.add(visit(nodes.get(index), child, retained, mandatory));
		}

		final Supplier<Condition> predicate = () -> {
			final List<Condition> operands = matches.stream().map(match -> match.condition().get()).toList();
			return and ? DSL.and(operands) : DSL.or(operands);
		};
		// A group of negative siblings is anti-joined as a unit. Its row set need not equal
		// the Boolean expression, so compute the requested value from the original operands.
		final boolean matchesRows = negatives <= 1 && matches.stream().allMatch(Match::matchesRows);
		if (requested) {
			final String alias = compiled.step().getSelects().getFields().getLast().getName();
			if (!visible || !matchesRows) {
				replacements.put(alias, DSL.when(predicate.get(), DSL.inline(1)).otherwise(DSL.inline(0)));
			}
			else {
				return new Match(() -> present(alias), true);
			}
		}
		return new Match(predicate, matchesRows);
	}

	private Match leaf(QueryNode node, QueryStep source, boolean visible, boolean required) {
		final Selects selects = source.getSelects();
		if (!visible) {
			for (final String alias : selects.getExistenceAliases()) {
				replacements.put(alias, marker(lookup(source), alias));
			}
		}
		if (required) {
			return new Match(DSL::trueCondition, true);
		}
		if (node instanceof ConceptNode concept) {
			// A connector marker can be false even when its enclosing concept matched.
			for (int index = 0; index < concept.selects().size(); index++) {
				if (concept.selects().get(index) instanceof BuiltInSelects.Exists) {
					final String alias = selects.getFields().get(index).getName();
					return new Match(() -> present(alias), !source.isNegate());
				}
			}
		}
		return new Match(() -> marker(lookup(source), "matched").eq(DSL.inline(1)), !source.isNegate());
	}

	private Condition present(String alias) {
		final Field<Integer> value = replacements.get(alias);
		return (value == null ? marker(resultName, alias) : value)
				.eq(DSL.inline(1));
	}

	private static Field<Integer> marker(String table, String alias) {
		return DSL.coalesce(DSL.field(DSL.name(table, alias), Integer.class), DSL.inline(0));
	}

	private String lookup(QueryStep source) {
		return lookups.computeIfAbsent(source.getCteName(), ignored -> joinMembership(source));
	}

	/** One row per shared key, regardless of how many intervals or secondary IDs the source contains. */
	private String joinMembership(QueryStep source) {
		final String alias = names.reusableStepName("membership");
		final Selects input = source.getQualifiedSelects();
		final SqlIdColumns ids = result.getIds();
		final SqlIdColumns sourceIds = input.getIds();
		final boolean stratified = ids.isWithStratification() && sourceIds.isWithStratification();
		final boolean secondary = ids.getSecondaryId().isPresent() && sourceIds.getSecondaryId().isPresent();
		final SqlIdColumns keys = stratified || secondary ? sourceIds : new SqlIdColumns(sourceIds.getPrimaryColumn());
		final List<Field<?>> groupBy = new ArrayList<>(keys.toFields());
		final List<Condition> conditions = new ArrayList<>(ids.join(keys.qualify(alias)));
		if (input.getStratificationDate().isPresent() && result.getStratificationDate().isPresent()) {
			final ColumnDateRange bounds = input.getStratificationDate().orElseThrow();
			groupBy.addAll(bounds.toFields());
			conditions.add(result.getStratificationDate().orElseThrow().join(bounds.qualify(alias)));
		}
		final List<Field<?>> columns = new ArrayList<>(groupBy);
		columns.add(DSL.inline(1).as("matched"));
		input.getFields().stream().filter(input::isExistence).map(Selects::aggregateExistence).forEach(columns::add);
		final Table<?> membership = DSL.select(columns).from(QueryStep.toTableLike(source.getCteName()))
				.groupBy(groupBy).asTable(alias);
		from = from.leftJoin(membership).on(DSL.and(conditions));
		return alias;
	}

	private record Match(Supplier<Condition> condition, boolean matchesRows) {
	}
}

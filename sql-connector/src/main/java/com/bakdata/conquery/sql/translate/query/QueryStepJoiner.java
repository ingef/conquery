package com.bakdata.conquery.sql.translate.query;

import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.sql.translate.ir.JoinMode;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.ir.select.SqlSelect;
import lombok.experimental.UtilityClass;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.TableLike;
import org.jooq.TableOnConditionStep;
import org.jooq.impl.DSL;

/** Combines translate query-step IR without applying backend query semantics. */
@UtilityClass
public final class QueryStepJoiner {

	/**
	 * Join the CTE tables represented by the supplied steps on their IDs and, where present, stratification dates.
	 */
	public static TableLike<Record> join(List<QueryStep> querySteps, JoinMode joinMode) {
		if (querySteps.isEmpty()) {
			throw new IllegalArgumentException("Need at least one query step to construct a join");
		}

		Table<Record> joinedTable = table(name(querySteps.getFirst().getCteName()));
		for (int index = 1; index < querySteps.size(); index++) {
			final QueryStep rightStep = querySteps.get(index);
			final Selects rightSelects = rightStep.getQualifiedSelects();
			final List<Condition> joinConditions;
			final Optional<ColumnDateRange> leftDate;

			// A full outer join can retain a row even when the immediately preceding step has no match.
			if (joinMode == JoinMode.FULL_OUTER && index > 1) {
				final List<QueryStep> priorSteps = querySteps.subList(0, index);
				joinConditions = new ArrayList<>(joinOnAccumulatedIds(priorSteps, rightSelects.getIds()));
				leftDate = coalesceStratificationDates(priorSteps);
			}
			else {
				final Selects leftSelects = querySteps.get(index - 1).getQualifiedSelects();
				joinConditions = new ArrayList<>(leftSelects.getIds().join(rightSelects.getIds()));
				leftDate = leftSelects.getStratificationDate();
			}
			final Optional<ColumnDateRange> rightDate = rightSelects.getStratificationDate();
			if (leftDate.isPresent() && rightDate.isPresent()) {
				joinConditions.add(leftDate.get().join(rightDate.get()));
			}

			final Table<Record> rightTable = table(name(rightStep.getCteName()));
			joinedTable = join(joinedTable, rightTable, joinConditions, joinMode);
		}

		return joinedTable;
	}

	/** Merge the explicitly selected fields from the supplied query steps. */
	public static List<SqlSelect> mergeSelects(List<QueryStep> querySteps) {
		return querySteps.stream()
				.flatMap(queryStep -> queryStep.getQualifiedSelects().getSqlSelects().stream())
				.toList();
	}

	/** Coalesce the entity IDs selected by the supplied query steps. */
	public static SqlIdColumns coalesceIds(List<QueryStep> querySteps) {
		return SqlIdColumns.coalesceAll(qualifiedIds(querySteps)).withAlias();
	}

	private static List<SqlIdColumns> qualifiedIds(List<QueryStep> querySteps) {
		return querySteps.stream()
				.map(QueryStep::getQualifiedSelects)
				.map(Selects::getIds)
				.toList();
	}

	private static List<Condition> joinOnAccumulatedIds(List<QueryStep> priorSteps, SqlIdColumns rightIds) {
		final List<SqlIdColumns> priorIds = qualifiedIds(priorSteps);
		final SqlIdColumns leftIds = SqlIdColumns.coalesceAll(priorIds);
		final Optional<Field<String>> leftSecondary = leftIds.getSecondaryId();
		final Optional<Field<String>> rightSecondary = rightIds.getSecondaryId();
		if (leftSecondary.isEmpty() || rightSecondary.isEmpty() || priorIds.stream().allMatch(id -> id.getSecondaryId().isPresent())) {
			return leftIds.join(rightIds);
		}

		// Primary IDs alone can match when no prior step using a secondary ID contributed to this row.
		final Condition noRowWithSecondaryId = DSL.and(priorIds.stream()
				.filter(id -> id.getSecondaryId().isPresent())
				.map(id -> id.getPrimaryColumn().isNull())
				.toList());
		return List.of(
				leftIds.getPrimaryColumn().eq(rightIds.getPrimaryColumn()),
				leftSecondary.get().eq(rightSecondary.get()).or(noRowWithSecondaryId)
		);
	}

	static Optional<ColumnDateRange> coalesceStratificationDates(List<QueryStep> querySteps) {
		final List<ColumnDateRange> ranges = querySteps.stream()
				.map(QueryStep::getQualifiedSelects)
				.map(Selects::getStratificationDate)
				.flatMap(Optional::stream)
				.toList();
		if (ranges.isEmpty()) {
			return Optional.empty();
		}
		final ColumnDateRange first = ranges.getFirst();
		return Optional.of(ColumnDateRange.of(
				DSL.coalesce(first.getStart(), ranges.stream().skip(1).map(ColumnDateRange::getStart).toArray(Field<?>[]::new)),
				DSL.coalesce(first.getEnd(), ranges.stream().skip(1).map(ColumnDateRange::getEnd).toArray(Field<?>[]::new)),
				first.getAlias()
		));
	}

	private static TableOnConditionStep<Record> join(
			Table<?> left,
			Table<?> right,
			List<Condition> conditions,
			JoinMode joinMode
	) {
		Condition[] conditionArray = conditions.toArray(Condition[]::new);
		return switch (joinMode) {
			case INNER -> left.innerJoin(right).on(conditionArray);
			case FULL_OUTER -> left.fullOuterJoin(right).on(conditionArray);
			case LEFT -> left.leftJoin(right).on(conditionArray);
		};
	}

}

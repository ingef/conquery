package com.bakdata.conquery.sql.translate.ir;

import java.sql.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

/** Stratified ID-column representation used internally by the translate. */
final class StratificationSqlIdColumns extends SqlIdColumns {

	private final Field<String> resolution;
	private final Field<Integer> index;
	private final Field<Date> eventDate;

	StratificationSqlIdColumns(Field<String> primaryColumn, Field<String> resolution, Field<Integer> index, Field<Date> eventDate) {
		super(primaryColumn);
		this.resolution = resolution;
		this.index = index;
		this.eventDate = eventDate;
	}

	@Override
	public SqlIdColumns withAlias() {
		return new StratificationSqlIdColumns(
				getPrimaryColumn().as(SharedAliases.PRIMARY_COLUMN.getAlias()),
				resolution.as(SharedAliases.RESOLUTION.getAlias()),
				index.as(SharedAliases.INDEX.getAlias()),
				eventDate == null ? null : eventDate.as(SharedAliases.INDEX_SELECTOR.getAlias())
		);
	}

	@Override
	public SqlIdColumns qualify(String qualifier) {
		Field<Date> qualifiedEventDate = eventDate == null ? null : QualifyingUtil.qualify(eventDate, qualifier);
		return new StratificationSqlIdColumns(
				QualifyingUtil.qualify(getPrimaryColumn(), qualifier),
				QualifyingUtil.qualify(resolution, qualifier),
				QualifyingUtil.qualify(index, qualifier),
				qualifiedEventDate
		);
	}

	@Override
	public SqlIdColumns forFinalSelect(String completeResolution) {
		Field<Integer> finalIndex = DSL.when(
				resolution.eq(DSL.inline(completeResolution)),
				DSL.inline(null, Integer.class)
		)
				.otherwise(index)
				.as(SharedAliases.INDEX.getAlias());
		return new StratificationSqlIdColumns(getPrimaryColumn(), resolution, finalIndex, eventDate);
	}

	@Override
	public boolean isWithStratification() {
		return true;
	}

	@Override
	public List<Field<?>> toFields() {
		return Stream.<Field<?>>of(getPrimaryColumn(), resolution, index, eventDate)
				.filter(Objects::nonNull)
				.toList();
	}

	@Override
	public List<Condition> join(SqlIdColumns rightIds) {
		if (!(rightIds instanceof StratificationSqlIdColumns right)) {
			return super.join(rightIds);
		}
		if ((eventDate == null) != (right.eventDate == null)) {
			throw new IllegalArgumentException("Stratification columns must have matching structures");
		}

		Condition joinResolutionAndIndex = resolution.eq(right.resolution).and(index.eq(right.index));
		Condition joinEventDate = eventDate == null ? DSL.noCondition() : eventDate.eq(right.eventDate);
		return Stream.concat(super.join(rightIds).stream(), Stream.of(joinResolutionAndIndex, joinEventDate)).toList();
	}

	@Override
	SqlIdColumns coalesceUnaliased(List<SqlIdColumns> ids) {
		final List<StratificationSqlIdColumns> stratified = ids.stream().map(StratificationSqlIdColumns.class::cast).toList();
		if (stratified.stream().anyMatch(id -> (id.eventDate == null) != (eventDate == null))) {
			throw new IllegalArgumentException("Stratification columns must have matching structures");
		}

		final List<Field<String>> primaryColumns = ids.stream().map(SqlIdColumns::getPrimaryColumn).toList();
		final List<Field<String>> resolutions = stratified.stream().map(id -> id.resolution).toList();
		final List<Field<Integer>> indices = stratified.stream().map(id -> id.index).toList();
		final Field<Date> coalescedEventDate = eventDate == null
				? null
				: coalesceFields(stratified.stream().map(id -> id.eventDate).toList(), Date.class);

		return new StratificationSqlIdColumns(
				coalesceFields(primaryColumns, String.class),
				coalesceFields(resolutions, String.class),
				coalesceFields(indices, Integer.class),
				coalescedEventDate
		);
	}
}

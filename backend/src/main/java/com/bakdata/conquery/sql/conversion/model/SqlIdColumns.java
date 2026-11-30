package com.bakdata.conquery.sql.conversion.model;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import com.bakdata.conquery.models.forms.util.Resolution;
import com.bakdata.conquery.sql.conversion.SharedAliases;
import com.google.common.base.Preconditions;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.With;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;

@Data
@Builder(access = AccessLevel.PRIVATE)
@With(AccessLevel.PRIVATE)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SqlIdColumns implements Qualifiable<SqlIdColumns> {

	private final Field<String> primaryColumn;

	@Nullable
	private final Field<String> secondaryId;

	@Nullable
	@EqualsAndHashCode.Exclude
	@ToString.Exclude
	private final SqlIdColumns predecessor;

	@Nullable
	@Getter(AccessLevel.NONE)
	private final StratificationColumns stratification;

	public SqlIdColumns(Field<String> primaryColumn, Field<String> secondaryId) {
		this(primaryColumn, secondaryId, null, null);
	}

	public SqlIdColumns(Field<String> primaryColumn) {
		this(primaryColumn, null);
	}

	public SqlIdColumns withAlias() {
		final Field<String> aliasedPrimaryColumn = this.primaryColumn.as(SharedAliases.PRIMARY_COLUMN.getAlias());

		if (this.stratification != null) {
			return this.withPrimaryColumn(aliasedPrimaryColumn)
					.withSecondaryId(null)
					.withPredecessor(null)
					.withStratification(this.stratification.withAlias());
		}

		final Field<String> aliasedSecondaryId = getSecondaryId()
				.map(field -> field.as(SharedAliases.SECONDARY_ID.getAlias()))
				.orElse(null);
		return this.withPrimaryColumn(aliasedPrimaryColumn)
				.withSecondaryId(aliasedSecondaryId)
				.withPredecessor(this);
	}

	@Override
	public SqlIdColumns qualify(String qualifier) {
		final Field<String> qualifiedPrimaryColumn = QualifyingUtil.qualify(this.primaryColumn, qualifier);

		if (this.stratification != null) {
			return this.withPrimaryColumn(qualifiedPrimaryColumn)
					.withSecondaryId(null)
					.withPredecessor(null)
					.withStratification(this.stratification.qualify(qualifier));
		}

		final Field<String> qualifiedSecondaryId = getSecondaryId()
				.map(field -> QualifyingUtil.qualify(field, qualifier))
				.orElse(null);
		return this.withPrimaryColumn(qualifiedPrimaryColumn)
				.withSecondaryId(qualifiedSecondaryId)
				.withPredecessor(this);
	}

	public SqlIdColumns withAbsoluteStratification(Resolution resolution, Field<Integer> index) {
		final Field<String> resolutionField = DSL.inline(resolution.getName()).as(SharedAliases.RESOLUTION.getAlias());
		final StratificationColumns stratification = new StratificationColumns(resolutionField, index, Optional.empty());
		return this.withPredecessor(null).withStratification(stratification);
	}

	public SqlIdColumns withRelativeStratification(Resolution resolution, Field<Integer> index, Field<Date> eventDate) {
		final Field<String> resolutionField = DSL.inline(resolution.getName()).as(SharedAliases.RESOLUTION.getAlias());
		final StratificationColumns stratification = new StratificationColumns(resolutionField, index, Optional.of(eventDate));
		return this.withPredecessor(null).withStratification(stratification);
	}

	/**
	 * Replaces the integer value of the {@link Resolution#COMPLETE} with null values for stratified IDs.
	 */
	public SqlIdColumns forFinalSelect() {
		if (this.stratification == null) {
			return this;
		}

		return this.withSecondaryId(null)
				.withPredecessor(null)
				.withStratification(this.stratification.forFinalSelect());
	}

	public Optional<Field<String>> getSecondaryId() {
		return Optional.ofNullable(this.secondaryId);
	}

	public Optional<SqlIdColumns> getPredecessor() {
		return Optional.ofNullable(this.predecessor);
	}

	public boolean isWithStratification() {
		return this.stratification != null;
	}

	public List<Field<?>> toFields() {
		if (this.stratification != null) {
			final List<Field<?>> fields = new ArrayList<>();
			fields.add(this.primaryColumn);
			fields.addAll(this.stratification.toFields());
			return fields;
		}

		if (this.secondaryId == null) {
			return List.of(this.primaryColumn);
		}

		return List.of(this.primaryColumn, this.secondaryId);
	}

	public List<Condition> join(SqlIdColumns rightIds) {
		final List<Condition> conditions = new ArrayList<>();

		// always join on primary columns
		conditions.add(this.primaryColumn.eq(rightIds.getPrimaryColumn()));

		// join on secondary IDs if both are present
		conditions.add(getSecondaryId()
				.flatMap(leftSecondaryId -> rightIds.getSecondaryId().map(leftSecondaryId::eq))
				.orElse(DSL.noCondition()));

		if (this.stratification != null && rightIds.stratification != null) {
			conditions.addAll(this.stratification.join(rightIds.stratification));
		}

		return conditions;
	}

	/**
	 * Coalesces a complete list of ID columns without applying aliases, so the resulting expressions can be used in join conditions.
	 */
	public static SqlIdColumns coalesceAll(List<SqlIdColumns> ids) {
		Preconditions.checkArgument(!ids.isEmpty(), "Need at least 1 SqlIdColumns to coalesce");

		final boolean withStratification = ids.getFirst().isWithStratification();
		Preconditions.checkArgument(
				ids.stream().allMatch(id -> id.isWithStratification() == withStratification),
				"Cannot coalesce stratified and unstratified SqlIdColumns"
		);

		final List<Field<String>> primaryColumns = ids.stream().map(SqlIdColumns::getPrimaryColumn).toList();
		final Field<String> coalescedPrimaryColumn = coalesceFields(primaryColumns, String.class).coerce(String.class);

		if (withStratification) {
			final List<StratificationColumns> stratifications = ids.stream()
					.map(id -> id.stratification)
					.toList();
			return SqlIdColumns.builder()
					.primaryColumn(coalescedPrimaryColumn)
					.stratification(StratificationColumns.coalesceAll(stratifications))
					.build();
		}

		final List<Field<String>> secondaryIds = ids.stream()
				.flatMap(id -> id.getSecondaryId().stream())
				.toList();
		if (secondaryIds.isEmpty()) {
			return new SqlIdColumns(coalescedPrimaryColumn);
		}

		final Field<String> coalescedSecondaryId = coalesceFields(secondaryIds, String.class).coerce(String.class);
		return new SqlIdColumns(coalescedPrimaryColumn, coalescedSecondaryId);
	}

	private static <T> Field<T> coalesceFields(List<? extends Field<?>> fields, Class<T> type) {
		Field<T> out = fields.getFirst().coerce(type);

		for (int index = 1; index < fields.size(); index++) {
			out = DSL.coalesce(out, fields.get(index).coerce(type));
		}

		return out;
	}

	private record StratificationColumns(Field<String> resolution, Field<Integer> index, Optional<Field<Date>> eventDate) {

		private StratificationColumns qualify(String qualifier) {
			return new StratificationColumns(
					QualifyingUtil.qualify(this.resolution, qualifier),
					QualifyingUtil.qualify(this.index, qualifier),
					this.eventDate.map(field -> QualifyingUtil.qualify(field, qualifier))
			);
		}

		private StratificationColumns withAlias() {
			return new StratificationColumns(
					this.resolution.as(SharedAliases.RESOLUTION.getAlias()),
					this.index.as(SharedAliases.INDEX.getAlias()),
					this.eventDate.map(field -> field.as(SharedAliases.INDEX_SELECTOR.getAlias()))
			);
		}

		private StratificationColumns forFinalSelect() {
			final Field<Integer> withNulledCompleteIndex = DSL.when(
															this.resolution.eq(DSL.inline(Resolution.COMPLETE.getName())),
															DSL.inline(null, Integer.class)
												)
												.otherwise(this.index)
												.as(SharedAliases.INDEX.getAlias());

			return new StratificationColumns(this.resolution, withNulledCompleteIndex, this.eventDate);
		}

		private List<Field<?>> toFields() {
			final List<Field<?>> fields = new ArrayList<>();
			fields.add(this.resolution);
			fields.add(this.index);
			this.eventDate.ifPresent(fields::add);
			return fields;
		}

		private List<Condition> join(StratificationColumns right) {
			Preconditions.checkArgument(
					this.eventDate.isPresent() == right.eventDate.isPresent(),
					"Stratification columns must have matching structures"
			);

			final Condition resolutionAndIndex = this.resolution.eq(right.resolution).and(this.index.eq(right.index));
			final Condition eventDateCondition = this.eventDate
					.flatMap(leftEventDate -> right.eventDate.map(leftEventDate::eq))
					.orElse(DSL.noCondition());
			return List.of(resolutionAndIndex, eventDateCondition);
		}

		private static StratificationColumns coalesceAll(List<StratificationColumns> stratifications) {
			final boolean withEventDate = stratifications.getFirst().eventDate.isPresent();
			Preconditions.checkArgument(
					stratifications.stream().allMatch(stratification -> stratification.eventDate.isPresent() == withEventDate),
					"Stratification columns must have matching structures"
			);

			final List<Field<String>> resolutions = stratifications.stream().map(StratificationColumns::resolution).toList();
			final List<Field<Integer>> indices = stratifications.stream().map(StratificationColumns::index).toList();
			final List<Field<Date>> eventDates = stratifications.stream().flatMap(stratification -> stratification.eventDate.stream()).toList();

			final Field<String> coalescedResolution = coalesceFields(resolutions, String.class);
			final Field<Integer> coalescedIndex = coalesceFields(indices, Integer.class);
			final Optional<Field<Date>> coalescedEventDate = eventDates.isEmpty()
					? Optional.empty()
					: Optional.of(coalesceFields(eventDates, Date.class));
			return new StratificationColumns(coalescedResolution, coalescedIndex, coalescedEventDate);
		}
	}
}

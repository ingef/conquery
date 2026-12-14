package com.bakdata.conquery.sql.translate.ir;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;
import org.jooq.Field;
import org.jooq.impl.DSL;

/**
 * Fields selected by a translate step before dialect-specific rendering.
 *
 * <p>This type only describes and transforms translate state. Turning date ranges and select expressions into the
 * final SQL projection belongs to the translate layer that owns the dialect.</p>
 */
@Value
@Builder(toBuilder = true)
public class Selects {

	SqlIdColumns ids;
	@Builder.Default
	Optional<ColumnDateRange> validityDate = Optional.empty();
	@Builder.Default
	Optional<ColumnDateRange> stratificationDate = Optional.empty();
	@Singular
	List<Field<?>> fields;
	@Singular("existenceAlias")
	Set<String> existenceAliases;

	public boolean isExistence(Field<?> field) {
		return existenceAliases.contains(field.getName());
	}

	public static Field<Integer> existenceValue(Field<?> field) {
		return DSL.coalesce(field.coerce(Integer.class), DSL.inline(0));
	}

	public static Field<Integer> aggregateExistence(Field<?> field) {
		return DSL.max(existenceValue(field)).as(field.getName());
	}

	public Selects blockValidityDate() {
		return this.toBuilder()
				.validityDate(Optional.empty())
				.build();
	}

	public Selects qualify(String qualifier) {
		return toBuilder()
				.ids(ids.qualify(qualifier))
				.validityDate(validityDate.map(range -> range.qualify(qualifier)))
				.stratificationDate(stratificationDate.map(range -> range.qualify(qualifier)))
				.clearFields()
				.fields(QualifyingUtil.qualify(fields, qualifier))
				.build();
	}

	public List<Field<?>> all() {
		return Stream.of(
						this.ids.toFields().stream(),
						this.stratificationDate.stream().flatMap(range -> range.toFields().stream()),
						this.validityDate.stream().flatMap(range -> range.toFields().stream()),
						fields.stream()
				)
				.flatMap(Function.identity())
				.map(select -> (Field<?>) select)
				.distinct()
				.collect(Collectors.toList());
	}

	/**
	 * All fields that have not been explicitly selected (IDs, validity/stratification dates).
	 */
	public List<Field<?>> nonExplicitSelects() {
		return Stream.of(
						this.ids.toFields().stream(),
						this.stratificationDate.stream().flatMap(range -> range.toFields().stream()),
						this.validityDate.stream().flatMap(range -> range.toFields().stream())
				)
				.flatMap(Function.identity())
				.map(select -> (Field<?>) select)
				.distinct()
				.collect(Collectors.toList());
	}

	/**
	 * All explicitly selected and converted fields.
	 */
	public List<Field<?>> explicitSelects() {
		return fields.stream()
				.distinct()
				.collect(Collectors.toList());
	}

}

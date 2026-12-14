package com.bakdata.conquery.sql.translate.rendering;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.ProjectionMode;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SharedAliases;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import lombok.experimental.UtilityClass;
import org.jooq.Field;

/** Renders a select projection from translate IR into database-specific physical fields. */
@UtilityClass
public final class SelectProjectionRenderer {

	/**
	 * Render the final projection fields.
	 *
	 * @param selects translate projection state
	 * @param dialect database-specific translate capabilities
	 * @param projectionMode final physical representation required for the projection
	 */
	public static List<Field<?>> renderFinal(
			Selects selects,
			TranslatorDialect dialect,
			ProjectionMode projectionMode
	) {
		if (projectionMode == ProjectionMode.INTERMEDIATE) {
			throw new IllegalArgumentException("An intermediate projection cannot be rendered as final output");
		}

		Optional<Field<?>> validityDateRendered = selects.getValidityDate()
				.map(dateRange -> renderValidityDate(dateRange, dialect, projectionMode)
						.as(SharedAliases.DATES_COLUMN.getAlias()));

		Optional<Field<?>> stratificationDateRendered = selects.getStratificationDate()
				.map(dateRange -> dialect.renderDateRange(dateRange.getStart(), dateRange.getEnd())
						.as(SharedAliases.STRATIFICATION_BOUNDS.getAlias()));

		return Stream.of(
						selects.getIds().toFields().stream(),
						stratificationDateRendered.stream(),
						validityDateRendered.stream(),
						selects.getFields().stream()
								.<Field<?>>map(field -> selects.isExistence(field) ? Selects.existenceValue(field).as(field.getName()) : field)
				)
				.flatMap(Function.identity())
				.map(select -> (Field<?>) select)
				.distinct()
				.collect(Collectors.toList());
	}

	private static Field<?> renderValidityDate(
			ColumnDateRange dateRange,
			TranslatorDialect dialect,
			ProjectionMode projectionMode
	) {
		return switch (projectionMode) {
			case AGGREGATED -> dialect.aggregateDateRanges(dateRange.getStart(), dateRange.getEnd());
			case INDIVIDUAL -> dialect.renderDateRange(dateRange.getStart(), dateRange.getEnd());
			case INTERMEDIATE -> throw new IllegalArgumentException("An intermediate projection cannot be rendered as final output");
		};
	}
}

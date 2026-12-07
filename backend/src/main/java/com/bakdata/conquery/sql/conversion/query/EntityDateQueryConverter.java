package com.bakdata.conquery.sql.conversion.query;

import java.util.List;
import java.util.Optional;

import com.bakdata.conquery.models.forms.managed.EntityDateQuery;
import com.bakdata.conquery.sql.conversion.NodeConverter;
import com.bakdata.conquery.sql.conversion.SharedAliases;
import com.bakdata.conquery.sql.conversion.cqelement.ConversionContext;
import com.bakdata.conquery.sql.conversion.dialect.DateRangeFunctions;
import com.bakdata.conquery.sql.conversion.forms.FormCteStep;
import com.bakdata.conquery.sql.conversion.forms.FormType;
import com.bakdata.conquery.sql.conversion.forms.StratificationTableFactory;
import com.bakdata.conquery.sql.conversion.model.ColumnDateRange;
import com.bakdata.conquery.sql.conversion.model.QueryStep;
import com.bakdata.conquery.sql.conversion.model.Selects;
import com.google.common.base.Preconditions;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class EntityDateQueryConverter implements NodeConverter<EntityDateQuery> {

	private final FormConversionHelper formHelper;

	@Override
	public Class<? extends EntityDateQuery> getConversionClass() {
		return EntityDateQuery.class;
	}

	@Override
	public ConversionContext convert(EntityDateQuery entityDateQuery, ConversionContext context) {

		QueryStep prerequisite = formHelper.convertPrerequisite(entityDateQuery.getQuery(), context);
		QueryStep withOverwrittenValidityDateBounds = overwriteBounds(prerequisite, entityDateQuery, context);
		StratificationTableFactory tableFactory = new StratificationTableFactory(withOverwrittenValidityDateBounds, context);
		QueryStep stratificationTable = tableFactory.createAbsoluteStratificationTable(entityDateQuery.getResolutionsAndAlignments(), context);

		return formHelper.convertForm(
				FormType.ENTITY_DATE,
				stratificationTable,
				entityDateQuery.getFeatures(),
				entityDateQuery.getResultInfos(),
				context
		);
	}

	/**
	 * Computes the intersection of the entity date and the entity date query's daterange.
	 */
	private static QueryStep overwriteBounds(QueryStep prerequisite, EntityDateQuery entityDateQuery, ConversionContext context) {

		final Selects prerequisiteSelects = prerequisite.getQualifiedSelects();
		Preconditions.checkArgument(
				prerequisiteSelects.getValidityDate().isPresent(),
				"Expecting the prerequisite step's Selects to contain a validity date"
		);

		final ColumnDateRange entityDate = prerequisiteSelects.getValidityDate().get();
		final ColumnDateRange withOverwrittenBounds;
		if (entityDateQuery.getDateRange() == null) {
			withOverwrittenBounds = entityDate;
		}
		else {
			final DateRangeFunctions dateRangeFunctions = context.getDialectBundle().getDateRangeFunctions();
			final ColumnDateRange formDateRange = dateRangeFunctions.forCDateRange(entityDateQuery.getDateRange());
			withOverwrittenBounds = dateRangeFunctions.intersection(formDateRange, entityDate)
													.as(SharedAliases.STRATIFICATION_BOUNDS.getAlias());
		}

		Selects selects = Selects.builder()
								 .ids(prerequisiteSelects.getIds())
								 .stratificationDate(Optional.of(withOverwrittenBounds))
								 .build();

		return QueryStep.builder()
						.cteName(FormCteStep.OVERWRITE_BOUNDS.getSuffix())
						.selects(selects)
						.fromTable(QueryStep.toTableLike(prerequisite.getCteName()))
						.predecessors(List.of(prerequisite))
						.build();
	}

}

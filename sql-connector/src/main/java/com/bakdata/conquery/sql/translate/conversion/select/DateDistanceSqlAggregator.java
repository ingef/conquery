package com.bakdata.conquery.sql.translate.conversion.select;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import lombok.experimental.UtilityClass;
import org.jooq.Field;
import org.jooq.impl.DSL;

@UtilityClass
public class DateDistanceSqlAggregator {

	static ConnectorSqlSelects connectorSelect(BuiltInSelects.DateDistance select, SelectConversionContext context) {
		final Field<Date> endDate = endDate(select.endDate(), context.stratificationDate(), context.dialect());
		return connectorSelect(select.column(), select.unit(), endDate, context);
	}

	public static Field<Date> endDate(LocalDate fallback, Optional<ColumnDateRange> stratificationDate,
							   TranslatorDialect dialect) {
		return stratificationDate
				.map(dialect::toDualColumn)
				.map(ColumnDateRange::getEnd)
				.map(end -> dialect.addDays(end, DSL.inline(-1)))
				.orElseGet(() -> DSL.inline(Date.valueOf(fallback)));
	}

	/** Supports a resolved per-row end date, as used by stratified forms. */
	public static ConnectorSqlSelects connectorSelect(ResolvedColumn column, ChronoUnit unit, Field<Date> endDate, SelectConversionContext context) {
		final Field<Date> startDate = SchemaSql.field(context.tables().getRootTable(), column, Date.class);
		return selects(context.dialect().dateDistance(unit, startDate, endDate), context);
	}

	private static ConnectorSqlSelects selects(Field<Integer> dateDistanceCalculation, SelectConversionContext context) {
		final String alias = context.alias();
		final Field<Integer> dateDistanceSelect = dateDistanceCalculation.as(alias);
		final Field<Integer> qualifiedDateDistance = QualifyingUtil.qualify(dateDistanceSelect, context.tables().getPredecessor(ConceptCteStep.AGGREGATION_SELECT));
		final Field<Integer> minDateDistance = DSL.min(qualifiedDateDistance).as(alias);
		return ConnectorSqlSelects.builder()
				.preprocessingSelect(dateDistanceSelect)
				.aggregationSelect(minDateDistance)
				.finalSelect(source -> QualifyingUtil.qualify(minDateDistance, source))
				.build();
	}
}

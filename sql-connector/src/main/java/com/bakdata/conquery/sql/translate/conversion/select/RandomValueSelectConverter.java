package com.bakdata.conquery.sql.translate.conversion.select;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SchemaSql;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import org.jooq.Field;

final class RandomValueSelectConverter {

	static ConnectorSqlSelects connectorSelect(BuiltInSelects.Values select, SelectConversionContext selectContext) {

		final SqlTables tables = selectContext.tables();

		final String rootTableName = tables.getRootTable();
		final Field<?> rootSelect = SchemaSql.field(rootTableName, select.column(), Object.class);

		final String alias = selectContext.alias();
		final Field<?> qualifiedRootSelect = QualifyingUtil.qualify(rootSelect, tables.getPredecessor(ConceptCteStep.AGGREGATION_SELECT));
		final Field<?> firstAggregation = selectContext.dialect().random(qualifiedRootSelect).as(alias);

		return ConnectorSqlSelects.builder()
								  .preprocessingSelect(rootSelect)
								  .aggregationSelect(firstAggregation)
								  .finalSelect(source -> QualifyingUtil.qualify(firstAggregation, source))
								  .build();
	}
}

package com.bakdata.conquery.sql.translate.dialect.clickhouse;

import static org.jooq.impl.DSL.field;

import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.translate.conversion.select.SelectConversionContext;
import com.bakdata.conquery.sql.translate.conversion.select.SubstringSelect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.SqlTables;
import com.bakdata.conquery.sql.translate.query.concept.ConceptCteStep;
import com.bakdata.conquery.sql.translate.query.concept.ConnectorSqlSelects;
import lombok.experimental.UtilityClass;
import org.jooq.Field;

@UtilityClass
public class ClickhouseDistinctSelectConverter {

	public static ConnectorSqlSelects connectorSelect(BuiltInSelects.Values distinctSelect, SelectConversionContext selectContext) {

		final String alias = selectContext.alias();

		final SqlTables tables = selectContext.tables();
		final Field<String> preprocessingSelect =
				SubstringSelect.getSubstringSelect(distinctSelect.column(), distinctSelect.substring(), tables.getRootTable(), alias);

		final String preprocessingTable = tables.cteName(ConceptCteStep.PREPROCESSING);
		final Field<String> qualified = QualifyingUtil.qualify(preprocessingSelect, preprocessingTable);

		final Field<Object> grouped = field("arrayFilter(x -> x <> '' and x is not null, groupUniqArray({0}))", Object.class, qualified).as(alias);

		return ConnectorSqlSelects.builder()
								  .preprocessingSelect(preprocessingSelect)
								  .aggregationSelect(grouped)
								  .finalSelect(source -> QualifyingUtil.qualify(grouped, source))
								  .build();
	}

}

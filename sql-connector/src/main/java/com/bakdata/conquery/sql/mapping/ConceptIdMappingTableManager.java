package com.bakdata.conquery.sql.mapping;

import java.util.List;

import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.exception.DataAccessException;

/** Creates and populates the physical lookup table used to resolve concept element IDs. */
@RequiredArgsConstructor
public final class ConceptIdMappingTableManager {

	private final SqlFunctionProvider functionProvider;

	public void recreate(DSLContext dslContext, ConceptIdMappingTable mapping) {
		delete(dslContext, mapping.tableName());
		create(dslContext, mapping);
	}

	public void create(DSLContext dslContext, ConceptIdMappingTable mapping) {
		final List<Field<?>> fields = mapping.tableFields();
		dslContext.createTable(mapping.tableName()).columns(fields).execute();
		functionProvider.insertMappings(dslContext, mapping.table(), fields, mapping.rows());
		functionProvider.createIndexes(dslContext, mapping);
	}

	public void delete(DSLContext dslContext, Name tableName) {
		try {
			dslContext.dropTable(tableName).execute();
		}
		catch (DataAccessException ignored) {
			// Some supported databases do not provide a portable DROP TABLE IF EXISTS variant.
		}
	}
}

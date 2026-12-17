package com.bakdata.conquery.sql.conversion.dialect;

import java.time.LocalDate;
import java.util.function.Function;

import com.bakdata.conquery.models.config.Dialect;
import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.execution.ResultSetProcessor;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import org.jooq.Field;
import org.jooq.SQLDialect;

/**
 * Aggregate used when wiring database-specific services for a backend namespace.
 *
 * <p>The translate and SQL-function capabilities are exposed as separate services. Runtime wiring may retain the
 * bundle when it needs to construct translate and execution services for the same database.</p>
 *
 * <p>This interface is an application composition boundary, not a translate dependency.</p>
 */
public interface DialectBundle {

	TranslatorDialect getTranslatorDialect();

	SqlFunctionProvider getFunctionProvider();

	ResultSetProcessor getResultSetProcessor(Function<String, LocalDate> dateParser);

	Dialect getDialect();

	String getConnectionTestString();

	SQLDialect getJooqDialect();

	boolean isTypeCompatible(Field<?> field, MajorTypeId type);
}

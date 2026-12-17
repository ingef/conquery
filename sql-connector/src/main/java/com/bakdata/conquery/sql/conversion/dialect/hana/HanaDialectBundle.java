package com.bakdata.conquery.sql.conversion.dialect.hana;

import java.time.LocalDate;
import java.util.function.Function;

import com.bakdata.conquery.models.config.Dialect;
import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.sql.execution.DefaultResultSetProcessor;
import com.bakdata.conquery.sql.execution.HanaSqlCDateSetParser;
import com.bakdata.conquery.sql.execution.ResultSetProcessor;
import com.bakdata.conquery.sql.execution.SqlCDateSetParser;
import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.dialect.hana.HanaTranslatorDialect;
import org.jooq.Field;
import org.jooq.SQLDialect;

public class HanaDialectBundle implements DialectBundle {

	private final SqlFunctionProvider functionProvider;
	private final TranslatorDialect translatorDialect;
	private final SqlCDateSetParser dateSetParser;

	public HanaDialectBundle() {
		this.functionProvider = new HanaSqlFunctionProvider();
		this.translatorDialect = new HanaTranslatorDialect();
		this.dateSetParser = new HanaSqlCDateSetParser();
	}

	@Override
	public ResultSetProcessor getResultSetProcessor(Function<String, LocalDate> dateParser) {
		return new DefaultResultSetProcessor(dateParser, dateSetParser);
	}

	@Override
	public Dialect getDialect() {
		return Dialect.HANA;
	}

	@Override
	public String getConnectionTestString() {
		return "SELECT 1 FROM DUMMY";
	}

	@Override
	public SQLDialect getJooqDialect() {
		return SQLDialect.DEFAULT;
	}

	@Override
	public boolean isTypeCompatible(Field<?> field, MajorTypeId type) {
		return switch (type) {
			case STRING -> field.getDataType().isString();
			case INTEGER -> field.getDataType().isInteger();
			case BOOLEAN -> field.getDataType().isBoolean();
			case REAL -> field.getDataType().isNumeric();
			case DECIMAL -> field.getDataType().isDecimal();
			case MONEY -> field.getDataType().isDecimal();
			case DATE -> field.getDataType().isDate();
			case DATE_RANGE -> false; // HANA does not support single-column DateRange
		};
	}

	@Override
	public SqlFunctionProvider getFunctionProvider() {
		return this.functionProvider;
	}

	@Override
	public TranslatorDialect getTranslatorDialect() {
		return translatorDialect;
	}

}

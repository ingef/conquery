package com.bakdata.conquery.sql.conversion.dialect;

import org.jooq.Condition;
import org.jooq.Field;

/**
 * Dialect operations for matching and extracting strings.
 */
public interface StringFunctions {

	/**
	 * Returns the dialect's pattern for matching zero or more characters.
	 */
	String getAnyCharRegex();

	Condition likeRegex(Field<String> field, String pattern);

	Field<String> substring(Field<String> string, int start, int end);
}

package com.bakdata.conquery.sql.conversion.dialect;

import java.sql.Date;
import java.time.temporal.ChronoUnit;

import org.jooq.Field;

/**
 * Dialect operations for shifting dates, measuring distances, and extracting calendar parts.
 */
public interface DateArithmeticFunctions {

	/**
	 * Calculates the date distance in the given {@link ChronoUnit} between an exclusive end date and an inclusive start date.
	 */
	Field<Integer> dateDistance(ChronoUnit datePart, Field<Date> startDate, Field<Date> endDate);

	Field<Date> addDays(Field<Date> dateColumn, Field<Integer> amountOfDays);

	/**
	 * @return The numerical year and quarter of the given date column as "yyyy-Qx" string expression with x being the quarter.
	 */
	Field<String> yearQuarter(Field<Date> dateField);

	/**
	 * @return The calendar year of the given date column.
	 */
	Field<Integer> year(Field<Date> dateField);
}

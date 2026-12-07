package com.bakdata.conquery.sql.conversion.dialect;

import static org.jooq.impl.DSL.*;

import java.sql.Date;
import java.util.List;
import java.util.stream.Collectors;

import com.bakdata.conquery.sql.execution.ResultSetProcessor;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.TableOnConditionStep;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * Composite provider for callers that use several kinds of SQL functions.
 */
public interface SqlFunctionProvider extends DateRangeFunctions, DateArithmeticFunctions, StringFunctions {

	String SQL_UNIT_SEPARATOR = " || '%s' || ".formatted(ResultSetProcessor.UNIT_SEPARATOR);

	/**
	 * Create database specific representation of the input list, such that it can be read by the respective {@link ResultSetProcessor}.
	 */
	default Field<?> asArrayRepr(List<String> value) {
		return field(value.stream()
				.map(DSL::inline)
				.map(Field::toString)
				.collect(Collectors.joining(SQL_UNIT_SEPARATOR)), Object.class
		);
	}

	Field<String> castToString(Field<?> field);

	Field<Integer> castToInteger(Field<?> field);

	/**
	 * @return A dummy table that enables selection of static values.
	 */
	default Table<? extends Record> getNoOpTable() {
		return noTable();
	}

	<T> Field<T> anyValue(Field<T> field);

	/**
	 * Return a random aggregated value from the input column.
	 */
	<T> Field<T> random(Field<T> column);

	default Field<String> stringAggregation(Field<String> stringField, Field<String> delimiter, List<Field<?>> orderByFields) {
		return field(
				"{0}({1}, {2} {3})",
				String.class,
				keyword("string_agg"),
				stringField,
				delimiter,
				orderBy(orderByFields)
		);
	}

	/**
	 * Render an array for Conquery processing.
	 */
	default Field<?> arrayOut(List<Field<String>> fields) {
		String concatenated =
				fields.stream()
						// if a field is null, the whole concatenation would be null - but we just want to skip this field in this case,
						// thus concat an empty string
						.map(Field::toString)
						.collect(Collectors.joining(SQL_UNIT_SEPARATOR));
		return field(concatenated, String.class);
	}

	default <T> Field<T> least(List<Field<T>> fields) {
		if (fields.isEmpty()) {
			return null;
		}
		Field<T>[] fieldArray = fields.toArray(Field[]::new);
		// signature only accepts arrays/varargs
		return function("least", fieldArray[0].getType(), fieldArray);
	}

	default <T> Field<T> greatest(List<Field<T>> fields) {
		if (fields.isEmpty()) {
			return null;
		}
		Field<T>[] fieldArray = fields.toArray(Field[]::new);
		// signature only accepts arrays/varargs
		return function("greatest", fieldArray[0].getType(), fieldArray);
	}

	default Condition in(Field<String> column, String[] values) {
		return column.in(values);
	}

	default TableOnConditionStep<Record> innerJoin(Table<?> leftPart, Table<?> rightPart, List<Condition> joinConditions) {
		return leftPart.innerJoin(rightPart).on(joinConditions.toArray(Condition[]::new));
	}

	default TableOnConditionStep<Record> fullOuterJoin(Table<?> leftPart, Table<?> rightPart, List<Condition> joinConditions) {
		return leftPart.fullOuterJoin(rightPart).on(joinConditions.toArray(Condition[]::new));
	}

	default TableOnConditionStep<Record> leftJoin(Table<?> leftPart, Table<?> rightPart, List<Condition> joinConditions) {
		return leftPart.leftJoin(rightPart).on(joinConditions.toArray(Condition[]::new));
	}

	/**
	 * Or-Aggregation of the input field.
	 */
	default Condition orAgg(Field<Boolean> field) {
		return condition(max(field.cast(Integer.class)).gt(0));
	}

	/**
	 * Only necessary to help with Clickhouse because Jooq does not translate nullability constraints into casts.
	 */
	default Field<String> externalId(String id) {
		return inline(id, SQLDataType.VARCHAR);
	}

	/**
	 * Any condition that is acceptable for the specific database on a join.
	 * (e.g. Hana does not like `true`)
	 */
	default Condition unconditionalJoinCondition(){
		return noCondition();
	}

	default Field<Boolean> isNull(Field<?> field){
		return field.isNull();
	}

	default Field<Integer> dateToInteger(Field<Date> field) {
		return castToInteger(field);
	}
}

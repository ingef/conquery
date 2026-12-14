package com.bakdata.conquery.sql.translate.query.aggregation;

import static org.jooq.impl.DSL.*;

import java.sql.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.bakdata.conquery.sql.translate.dialect.TranslatorDialect;
import com.bakdata.conquery.sql.translate.ir.QualifyingUtil;
import com.bakdata.conquery.sql.translate.ir.QueryStep;
import com.bakdata.conquery.sql.translate.ir.Selects;
import com.bakdata.conquery.sql.translate.ir.SqlIdColumns;
import com.bakdata.conquery.sql.translate.ir.select.ColumnDateRange;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.TableLike;
import org.jooq.TableOnConditionStep;

/**
 * Concept for date range inversion taken from <a href="https://explainextended.com/2009/11/09/inverting-date-ranges/">Inverting date ranges</a>.
 */
class InvertCte extends DateAggregationCte {

	public static final String ROWS_LEFT_TABLE_NAME = "rows_left";
	public static final String ROWS_RIGHT_TABLE_NAME = "rows_right";

	@Override
	protected QueryStep.QueryStepBuilder convertStep(DateAggregationContext context, String predecessor) {

		QueryStep rowNumberStep = context.getStep(DateAggregationCteStep.ROW_NUMBER);

		SqlIdColumns ids = context.getIds();
		SqlIdColumns leftIds = ids.qualify(ROWS_LEFT_TABLE_NAME);
		SqlIdColumns rightIds = ids.qualify(ROWS_RIGHT_TABLE_NAME);
		SqlIdColumns coalescedIds = SqlIdColumns.coalesceAll(List.of(leftIds, rightIds)).withAlias();

		Selects invertSelects = getInvertSelects(rowNumberStep, coalescedIds, context);
		TableOnConditionStep<Record> fromTable = selfJoinWithShiftedRows(leftIds, rightIds, rowNumberStep);

		return QueryStep.builder()
						.selects(invertSelects)
						.fromTable(fromTable);
	}

	private Selects getInvertSelects(QueryStep rowNumberStep, SqlIdColumns coalescedIds, DateAggregationContext context) {

		TranslatorDialect dialect = context.getTranslatorDialect();
		ColumnDateRange validityDate = rowNumberStep.getSelects().getValidityDate().get();

		Field<Date> rangeStart = coalesce(
				QualifyingUtil.qualify(validityDate.getEnd(), ROWS_LEFT_TABLE_NAME),
				dialect.minimumDate()
		).as(DateAggregationCte.RANGE_START);

		Field<Date> rangeEnd = coalesce(
				QualifyingUtil.qualify(validityDate.getStart(), ROWS_RIGHT_TABLE_NAME),
				dialect.maximumDate()
		).as(DateAggregationCte.RANGE_END);

		return Selects.builder()
					  .ids(coalescedIds)
					  .validityDate(Optional.of(ColumnDateRange.of(rangeStart, rangeEnd)))
					  .fields(context.getCarryThroughSelects().stream()
							  .<Field<?>>map(InvertCte::carryThrough)
							  .toList())
					  .build();
	}

	private static <T> Field<T> carryThrough(Field<T> field) {
		// Either side of the shifted full join may be absent at an interval boundary.
		return coalesce(QualifyingUtil.qualify(field, ROWS_LEFT_TABLE_NAME),
				QualifyingUtil.qualify(field, ROWS_RIGHT_TABLE_NAME)).as(field.getName());
	}

	private TableOnConditionStep<Record> selfJoinWithShiftedRows(SqlIdColumns leftIds, SqlIdColumns rightIds, QueryStep rowNumberStep) {

		Field<Integer> leftRowNumber = field(name(ROWS_LEFT_TABLE_NAME, RowNumberCte.ROW_NUMBER_FIELD_NAME), Integer.class)
				.plus(1);
		Field<Integer> rightRowNumber = field(name(ROWS_RIGHT_TABLE_NAME, RowNumberCte.ROW_NUMBER_FIELD_NAME), Integer.class);

		Condition[] joinConditions = Stream.concat(
												   Stream.of(leftRowNumber.eq(rightRowNumber)),
												   leftIds.join(rightIds).stream()
										   )
										   .toArray(Condition[]::new);

		TableLike<Record> rowNumberTable = QueryStep.toTableLike(rowNumberStep.getCteName());
		return rowNumberTable.asTable(ROWS_LEFT_TABLE_NAME)
							 .fullJoin(rowNumberTable.asTable(ROWS_RIGHT_TABLE_NAME))
							 .on(joinConditions);
	}

	@Override
	public DateAggregationCteStep getCteStep() {
		return DateAggregationCteStep.INVERT;
	}

}

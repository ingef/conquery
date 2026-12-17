package com.bakdata.conquery.sql.conversion.dialect.clickhouse;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

import com.bakdata.conquery.models.common.CDate;
import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.sql.execution.DefaultResultSetProcessor;

public class ClickhouseResultSetProcessor extends DefaultResultSetProcessor {

	public static final String DATE_SEPARATOR = ",";

	public ClickhouseResultSetProcessor(Function<String, LocalDate> dateParser) {
		super(dateParser, null);
	}

	@Override
	public List<Integer> getDateRange(ResultSet resultSet, int columnIndex) throws SQLException {
		String daterange = resultSet.getString(columnIndex);

		if (daterange == null) {
			return Collections.emptyList();
		}

		String[] dates = daterange.split(DATE_SEPARATOR);
		if (dates.length != 2) {
			throw new IllegalArgumentException("Dateranges must have a start and end.");
		}

		final int startDate = CDate.ofLocalDate(Date.valueOf(dates[0]).toLocalDate());
		final int endDate = CDate.ofLocalDate(Date.valueOf(dates[1]).toLocalDate());
		return List.of(
				startDate == ClickhouseFunctionProvider.MIN_DATE_VALUE ? CDateRange.NEGATIVE_INFINITY : startDate,
				endDate == ClickhouseFunctionProvider.MAX_DATE_VALUE ? CDateRange.POSITIVE_INFINITY : endDate
		);
	}

	public List<List<Integer>> toEpochDayRangeList(List<Object[]> raw) {
		List<List<Integer>> out = new ArrayList<>();

		for (Object[] rawTuple : raw) {

			if (rawTuple[0] == null) {
				assert rawTuple[1] == null;
				continue;
			}

			int begin = (Integer) rawTuple[0];
			int end = (Integer) rawTuple[1];

			if (begin == ClickhouseFunctionProvider.MIN_DATE_VALUE) {
				begin = CDateRange.NEGATIVE_INFINITY;
			}
			if (end == ClickhouseFunctionProvider.MAX_DATE_VALUE) {
				end = CDateRange.POSITIVE_INFINITY;
			}
			else {
				end--;
			}

			out.add(List.of(begin, end));
		}

		return out;
	}

	private <T> List<T> sort(List<T> list, Comparator<T> sort) {
		if (list == null) {
			return null;
		}
		list.sort(sort);

		return list;
	}

	private <T> List<T> getList(ResultSet resultSet, int columnIndex) throws SQLException {
		Array sqlArray = resultSet.getArray(columnIndex);

		if (sqlArray == null) {
			return null;
		}

		Object[] array = (Object[]) sqlArray.getArray();

		List<T> out = new ArrayList<>();

		for (Object obj : array) {
			if (obj == null) {
				continue;
			}

			out.add((T) obj);
		}

		if (out.isEmpty()) {
			return null;
		}

		return out;
	}

	@Override
	public List<List<Integer>> getDateRangeList(ResultSet resultSet, int columnIndex) throws SQLException {
		List<Object[]> raw = getList(resultSet, columnIndex);

		return sort(this.toEpochDayRangeList(raw), Comparator.comparing(List::getFirst));
	}


	@Override
	public List<BigDecimal> getMoneyList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), BigDecimal::compareTo);
	}

	@Override
	public List<Integer> getIntegerList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), Integer::compareTo);
	}

	@Override
	public List<Double> getDoubleList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), Double::compareTo);
	}

	@Override
	public List<Boolean> getBooleanList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), Boolean::compareTo);
	}

	@Override
	public List<Number> getDateList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), Comparator.comparing(Number::floatValue));
	}

	@Override
	public List<String> getStringList(ResultSet resultSet, int columnIndex) throws SQLException {
		return sort(getList(resultSet, columnIndex), String::compareTo);
	}
}

package com.bakdata.conquery.sql.model;

import static com.bakdata.conquery.sql.model.ValidationTestSupport.assertInvalid;
import static com.bakdata.conquery.sql.model.ValidationTestSupport.assertValid;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.model.operation.BuiltInConditions;
import com.bakdata.conquery.sql.model.operation.BuiltInFilters;
import com.bakdata.conquery.sql.model.operation.BuiltInSelects;
import com.bakdata.conquery.sql.model.operation.ResolvedCondition;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.operation.aggregation.CountAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.CountQuartersAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.DurationSumAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.FlagsAggregation;
import com.bakdata.conquery.sql.model.operation.aggregation.SumAggregation;
import com.bakdata.conquery.sql.model.range.NumberRange;
import com.bakdata.conquery.sql.model.range.SubstringRange;
import com.bakdata.conquery.sql.model.schema.DateColumns;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import org.junit.jupiter.api.Test;

class BuiltInOperationsTest {

	private static final SqlTable EVENTS = SqlTable.of("events", "analytics", "events");
	private static final SqlTable OTHER_EVENTS = SqlTable.of("other-events", "analytics", "other_events");
	private static final ResolvedColumn CODE = column("code", MajorTypeId.STRING);
	private static final ResolvedColumn AMOUNT = column("amount", MajorTypeId.DECIMAL);
	private static final ResolvedColumn START = column("start_date", MajorTypeId.DATE);
	private static final ResolvedColumn END = column("end_date", MajorTypeId.DATE);
	private static final ResolvedColumn FLAG_A = column("flag_a", MajorTypeId.BOOLEAN);
	private static final ResolvedColumn FLAG_B = column("flag_b", MajorTypeId.BOOLEAN);

	@Test
	void shouldRepresentStandardFiltersWithResolvedInputs() {
		ResolvedFilter values = new BuiltInFilters.StringValues(
				"values", CODE, Set.of("A", "B"), Optional.of(SubstringRange.between(0, 3))
		);
		ResolvedFilter number = new BuiltInFilters.NumericColumnRange("number", AMOUNT, NumberRange.closed(1, 10));
		ResolvedFilter aggregation = new BuiltInFilters.AggregationRange(
				"aggregation",
				new SumAggregation(AMOUNT, Optional.empty(), List.of()),
				NumberRange.atLeast(BigDecimal.TEN)
		);
		ResolvedFilter distance = new BuiltInFilters.DateDistanceRange(
				"distance", START, ChronoUnit.YEARS, LocalDate.of(2026, 8, 27), NumberRange.atMost(65)
		);
		ResolvedFilter flags = new BuiltInFilters.Flags(
				"flags", Map.of("A", FLAG_A, "B", FLAG_B), Set.of("A")
		);

		assertValid(values);
		assertValid(number);
		assertValid(aggregation);
		assertValid(distance);
		assertValid(flags);
		assertInstanceOf(BuiltInFilters.StringValues.class, values);
		assertInstanceOf(BuiltInFilters.NumericColumnRange.class, number);
		assertInstanceOf(BuiltInFilters.AggregationRange.class, aggregation);
		assertInstanceOf(BuiltInFilters.DateDistanceRange.class, distance);
		assertInstanceOf(BuiltInFilters.Flags.class, flags);
	}

	@Test
	void shouldRepresentStandardSelectsWithResolvedInputs() {
		List<ResolvedSelect> selects = List.of(
				new BuiltInSelects.Aggregation("count", new CountAggregation(CODE, List.of(CODE))),
				new BuiltInSelects.Aggregation("quarters", new CountQuartersAggregation(new DateColumns.Pair(START, END))),
				new BuiltInSelects.Aggregation(
						"duration", new DurationSumAggregation(new DateColumns.Pair(START, END), List.of(CODE))
				),
				new BuiltInSelects.Aggregation("flags", new FlagsAggregation(Map.of("A", FLAG_A, "B", FLAG_B))),
				new BuiltInSelects.Values(
						"values", CODE, BuiltInSelects.ValueOperation.DISTINCT, Optional.of(SubstringRange.between(0, 3))
				),
				new BuiltInSelects.DateUnion("date-union", new DateColumns.Pair(START, END)),
				new BuiltInSelects.DateDistance("date-distance", START, ChronoUnit.DAYS, LocalDate.of(2026, 8, 27)),
				new BuiltInSelects.ConceptValues("concept-values", List.of(CODE), false),
				new BuiltInSelects.EventDateUnion("event-date-union"),
				new BuiltInSelects.EventDurationSum("event-duration-sum"),
				new BuiltInSelects.Exists("exists")
		);

		selects.forEach(ValidationTestSupport::assertValid);
		assertEquals(11, selects.size());
	}

	@Test
	void shouldRepresentDeclarativeConditions() {
		ResolvedCondition condition = new BuiltInConditions.AllOf(List.of(
				new BuiltInConditions.StringValues(CODE, Set.of("A")),
				new BuiltInConditions.Presence(AMOUNT, true),
				new BuiltInConditions.Prefixes(CODE, List.of("AB", "CD")),
				new BuiltInConditions.Not(new BuiltInConditions.PrefixRange(CODE, "10", "20"))
		));

		assertValid(condition);
		assertEquals(4, assertInstanceOf(BuiltInConditions.AllOf.class, condition).conditions().size());
	}

	@Test
	void shouldDefensivelyCopyOperationCollections() {
		List<ResolvedColumn> distinctBy = new ArrayList<>(List.of(CODE));
		final CountAggregation count = new CountAggregation(AMOUNT, distinctBy);
		distinctBy.clear();

		Map<String, ResolvedColumn> flagColumns = new LinkedHashMap<>();
		flagColumns.put("A", FLAG_A);
		flagColumns.put("B", FLAG_B);
		final FlagsAggregation flags = new FlagsAggregation(flagColumns);
		flagColumns.clear();

		assertEquals(List.of(CODE), count.distinctBy());
		assertEquals(List.of("A", "B"), new ArrayList<>(flags.columns().keySet()));
		assertThrows(UnsupportedOperationException.class, () -> flags.columns().clear());
	}

	@Test
	void shouldRejectColumnsFromDifferentTablesInOneOperation() {
		ResolvedColumn otherColumn = new ResolvedColumn(
				"other.code", OTHER_EVENTS, "code", MajorTypeId.STRING, true
		);

		assertInvalid(new CountAggregation(CODE, List.of(otherColumn)));
		assertInvalid(new DateColumns.Pair(START, new ResolvedColumn(
						"other.end", OTHER_EVENTS, "end_date", MajorTypeId.DATE, true
		)));
	}

	@Test
	void shouldRejectInvalidColumnTypes() {
		assertInvalid(new SumAggregation(CODE, Optional.empty(), List.of()));
		assertInvalid(new BuiltInFilters.DateDistanceRange(
						"distance", CODE, ChronoUnit.DAYS, LocalDate.of(2026, 8, 27), NumberRange.unbounded()
		));
		assertInvalid(new BuiltInSelects.Values(
						"values", AMOUNT, BuiltInSelects.ValueOperation.FIRST, Optional.of(SubstringRange.from(1))
		));
	}

	@Test
	void shouldRejectBlankOperationNames() {
		assertInvalid(new BuiltInSelects.Exists(" "));
		assertInvalid(new BuiltInFilters.StringValues(" ", CODE, Set.of("A")));
	}

	@Test
	void shouldRejectUnknownSelectedFlags() {
		assertInvalid(new BuiltInFilters.Flags("flags", Map.of("A", FLAG_A), Set.of("missing")));
	}

	@Test
	void shouldRejectInvalidRanges() {
		assertInvalid(NumberRange.closed(2, 1));
		assertInvalid(SubstringRange.between(3, 2));
		assertInvalid(new BuiltInConditions.PrefixRange(CODE, "100", "20"));
	}

	private static ResolvedColumn column(String name, MajorTypeId type) {
		return new ResolvedColumn("events." + name, EVENTS, name, type, true);
	}
}

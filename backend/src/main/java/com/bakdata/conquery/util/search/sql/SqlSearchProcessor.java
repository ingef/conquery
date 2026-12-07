package com.bakdata.conquery.util.search.sql;

import static org.jooq.impl.DSL.*;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import jakarta.validation.constraints.NotNull;
import javax.annotation.CheckForNull;

import com.bakdata.conquery.apiv1.FilterTemplate;
import com.bakdata.conquery.apiv1.LabelMap;
import com.bakdata.conquery.apiv1.frontend.FrontendValue;
import com.bakdata.conquery.io.storage.NamespaceStorage;
import com.bakdata.conquery.models.config.search.sql.SqlSearchConfig;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.concepts.Searchable;
import com.bakdata.conquery.models.datasets.concepts.filters.specific.SelectFilter;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.models.index.FrontendValueIndex;
import com.bakdata.conquery.models.index.FrontendValueIndexKey;
import com.bakdata.conquery.models.index.IndexCreationException;
import com.bakdata.conquery.models.jobs.Job;
import com.bakdata.conquery.models.jobs.UpdateFilterSearchJob;
import com.bakdata.conquery.models.worker.Namespace;
import com.bakdata.conquery.resources.api.ConceptsProcessor;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.util.progressreporter.ProgressReporter;
import com.bakdata.conquery.util.search.Search;
import com.bakdata.conquery.util.search.SearchProcessor;
import com.google.common.collect.BiMap;
import lombok.extern.slf4j.Slf4j;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.InsertValuesStepN;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.RowN;
import org.jooq.Table;

/**
 * Dataset-scoped filter-value search backed by the SQL database used by the local namespace.
 *
 * <p>The rebuild flow is:</p>
 * <ol>
 *     <li>{@link UpdateFilterSearchJob} drops and recreates the dataset table through {@link #clearSearch()}.</li>
 *     <li>Manager-resident label maps and filter templates are parsed and inserted.</li>
 *     <li>The local namespace collects distinct column values and registers them in batches.</li>
 *     <li>A queued finalization job flushes the remaining partial batches after column collection.</li>
 * </ol>
 *
 * <p>Queries restrict rows to the {@link Searchable} handles referenced by a filter, select the highest-priority
 * source for duplicate values, and only then apply ordering and pagination.</p>
 */
@Slf4j
public class SqlSearchProcessor implements SearchProcessor {

	private static final String EMPTY_SEARCH_HANDLE = "empty";
	private static final String SHARED_COLUMN_PREFIX = "shared_column_";

	private static final Field<String> SOURCE_HANDLE = field(name("source_handle"), String.class);
	private static final Field<Integer> SOURCE_PRIORITY = field(name("source_priority"), Integer.class);
	private static final Field<String> VALUE = field(name("value"), String.class);
	private static final Field<String> LABEL = field(name("label"), String.class);
	private static final Field<String> OPTION_VALUE = field(name("option_value"), String.class);
	private static final Field<String> NORMALIZED_VALUE = field(name("normalized_value"), String.class);
	private static final Field<String> NORMALIZED_LABEL = field(name("normalized_label"), String.class);
	private static final Field<String> SEARCH_TEXT = field(name("search_text"), String.class);
	private static final List<Field<?>> TABLE_FIELDS = List.of(
			SOURCE_HANDLE,
			SOURCE_PRIORITY,
			VALUE,
			LABEL,
			OPTION_VALUE,
			NORMALIZED_VALUE,
			NORMALIZED_LABEL,
			SEARCH_TEXT
	);

	private final SqlSearchConfig config;
	private final DSLContext dslContext;
	private final SqlFunctionProvider functionProvider;
	private final Name tableName;
	private final Table<Record> searchTable;
	private final Map<String, SqlSearchIndexer> indexers = new ConcurrentHashMap<>();
	private final AtomicReference<RuntimeException> indexingFailure = new AtomicReference<>();

	public SqlSearchProcessor(
			SqlSearchConfig config,
			DSLContext dslContext,
			SqlFunctionProvider functionProvider,
			String tableName
	) {
		this.config = config;
		this.dslContext = dslContext;
		this.functionProvider = functionProvider;
		this.tableName = name(tableName);
		this.searchTable = table(this.tableName);
	}

	@Override
	public void clearSearch() {
		log.info("Recreating SQL search table {}", tableName);
		indexers.clear();
		indexingFailure.set(null);
		functionProvider.recreateSqlSearchTable(dslContext, tableName);
	}

	@Override
	public Job createUpdateFilterSearchJob(NamespaceStorage storage, Consumer<Set<Column>> columnsConsumer) {
		// The local collector logs individual column failures. Verify its observable result here so a partial rebuild
		// still fails the enclosing update job and can be retried as a whole.
		return new UpdateFilterSearchJob(storage, this, columns -> {
			columnsConsumer.accept(columns);

			final RuntimeException failure = indexingFailure.get();
			if (failure != null) {
				throw new IllegalStateException("Failed to populate SQL search table " + tableName, failure);
			}

			final Set<String> missingColumns = columns.stream()
					.map(this::buildNameForSearchable)
					.filter(handle -> !indexers.containsKey(handle))
					.collect(Collectors.toSet());
			if (!missingColumns.isEmpty()) {
				throw new IllegalStateException("Failed to collect SQL search values for " + missingColumns);
			}
		});
	}

	@Override
	public void registerValues(Searchable searchable, Collection<String> values) {
		getIndexerFor(searchable).registerValuesRaw(values);
	}

	@Override
	public void finalizeSearch(Searchable searchable) {
		final SqlSearchIndexer indexer = indexers.get(buildNameForSearchable(searchable));
		if (indexer == null) {
			log.debug("Skipping finalization of {}, because it has no SQL search indexer", searchable);
			return;
		}
		indexer.finalizeSearch();
	}

	@Override
	public void indexManagerResidingSearches(
			Set<Searchable> managerSearchables,
			AtomicBoolean cancelledState,
			ProgressReporter progressReporter
	) throws InterruptedException {
		indexEmptyLabel();

		progressReporter.setMax(managerSearchables.size());
		progressReporter.start();
		for (Searchable searchable : managerSearchables) {
			if (cancelledState.get()) {
				throw new InterruptedException("SQL search update was cancelled");
			}
			if (searchable instanceof Column) {
				throw new IllegalStateException("Columns should have been grouped out previously");
			}

			final SqlSearchIndexer indexer = getIndexerFor(searchable);
			switch (searchable) {
				case FilterTemplate template -> indexFilterTemplate(indexer, template);
				case LabelMap labelMap -> indexLabelMap(indexer, labelMap);
				default -> throw new IllegalArgumentException("Unsupported searchable type: " + searchable.getClass());
			}
			indexer.finalizeSearch();
			progressReporter.report(1);
		}
	}

	@Override
	public ConceptsProcessor.ExactFilterValueResult findExact(SelectFilter<?> filter, List<String> searchTerms) {
		if (searchTerms == null || searchTerms.isEmpty()) {
			return new ConceptsProcessor.ExactFilterValueResult(List.of(), searchTerms == null ? List.of() : searchTerms);
		}

		final Map<String, String> unresolved = searchTerms.stream()
				.filter(term -> term != null && !term.isBlank())
				.collect(Collectors.toMap(SqlSearchProcessor::normalize, term -> term, (left, right) -> left, LinkedHashMap::new));
		if (unresolved.isEmpty()) {
			return new ConceptsProcessor.ExactFilterValueResult(List.of(), searchTerms);
		}

		// Fetch candidates in source-priority order. Removing normalized terms while iterating preserves the first
		// (highest-priority) match for each requested value or label.
		final Set<String> handles = getSearchHandles(filter, false);
		final Condition sourceCondition = SOURCE_HANDLE.in(handles);
		final Condition valueCondition = NORMALIZED_VALUE.in(unresolved.keySet()).or(NORMALIZED_LABEL.in(unresolved.keySet()));
		final List<org.jooq.Record3<String, String, String>> candidates = dslContext
				.select(VALUE, LABEL, OPTION_VALUE)
				.from(searchTable)
				.where(sourceCondition.and(valueCondition))
				.orderBy(SOURCE_PRIORITY.asc(), VALUE.asc(), LABEL.asc())
				.fetch();

		final List<FrontendValue> resolved = new ArrayList<>();
		for (org.jooq.Record3<String, String, String> candidate : candidates) {
			final String value = candidate.value1();
			final String label = candidate.value2();
			final boolean matchedValue = unresolved.remove(normalize(value)) != null;
			final boolean matchedLabel = unresolved.remove(normalize(label)) != null;
			if (matchedValue || matchedLabel) {
				resolved.add(new FrontendValue(value, label, candidate.value3()));
			}
			if (unresolved.isEmpty()) {
				break;
			}
		}

		return new ConceptsProcessor.ExactFilterValueResult(resolved, unresolved.values());
	}

	@Override
	public ConceptsProcessor.AutoCompleteResult query(
			SelectFilter<?> filter,
			@CheckForNull String maybeText,
			int itemsPerPage,
			int pageNumber
	) {
		final boolean emptyQuery = maybeText == null || maybeText.isBlank();
		final String normalizedQuery = emptyQuery ? "" : normalize(maybeText.trim());
		final Set<String> handles = getSearchHandles(filter, emptyQuery);
		Condition condition = SOURCE_HANDLE.in(handles);
		final Field<Double> score;
		if (emptyQuery) {
			score = inline(0.0);
		}
		else {
			condition = condition.and(functionProvider.sqlSearchMatches(SEARCH_TEXT, normalizedQuery, config.getHanaFuzzyThreshold()));
			score = functionProvider.sqlSearchScore(NORMALIZED_VALUE, NORMALIZED_LABEL, SEARCH_TEXT, normalizedQuery);
		}

		// A value can originate from a label map, template, and raw column simultaneously. Rank these rows in SQL so
		// totals and pagination operate on the deduplicated result set instead of the physical table rows.
		final Field<Integer> sourceRank = rowNumber()
				.over(partitionBy(VALUE).orderBy(SOURCE_PRIORITY.asc(), LABEL.asc()))
				.as("source_rank");
		final Table<?> ranked = dslContext
				.select(VALUE, LABEL, OPTION_VALUE, SOURCE_PRIORITY, score.as("search_score"), sourceRank)
				.from(searchTable)
				.where(condition)
				.asTable("ranked_search");

		final Field<String> rankedValue = ranked.field(VALUE.getName(), String.class);
		final Field<String> rankedLabel = ranked.field(LABEL.getName(), String.class);
		final Field<String> rankedOptionValue = ranked.field(OPTION_VALUE.getName(), String.class);
		final Field<Integer> rankedPriority = ranked.field(SOURCE_PRIORITY.getName(), Integer.class);
		final Field<Double> rankedScore = ranked.field("search_score", Double.class);
		final Field<Integer> rankedSourceRank = ranked.field("source_rank", Integer.class);
		final Condition bestSource = rankedSourceRank.eq(1);

		final Long total = dslContext.selectCount().from(ranked).where(bestSource).fetchOne(0, Long.class);
		final int offset = Math.multiplyExact(itemsPerPage, pageNumber);
		final org.jooq.SelectLimitStep<org.jooq.Record3<String, String, String>> orderedQuery;
		if (emptyQuery) {
			orderedQuery = dslContext.select(rankedValue, rankedLabel, rankedOptionValue)
					.from(ranked)
					.where(bestSource)
					.orderBy(rankedPriority.asc(), rankedValue.asc());
		}
		else {
			orderedQuery = dslContext.select(rankedValue, rankedLabel, rankedOptionValue)
					.from(ranked)
					.where(bestSource)
					.orderBy(rankedScore.desc(), rankedPriority.asc(), rankedValue.asc());
		}

		final List<FrontendValue> values = orderedQuery
				.limit(itemsPerPage)
				.offset(offset)
				.fetch(record -> new FrontendValue(record.value1(), record.value2(), record.value3()));
		return new ConceptsProcessor.AutoCompleteResult(values, total == null ? 0 : total);
	}

	@Override
	public Job createFinalizeFilterSearchJob(Namespace namespace, @NotNull Set<ColumnId> columns) {
		return new FinalizeSqlSearchJob(columns, this);
	}

	private void indexEmptyLabel() {
		final SqlSearchIndexer indexer = indexers.computeIfAbsent(
				EMPTY_SEARCH_HANDLE,
				handle -> new SqlSearchIndexer(handle, 0)
		);
		indexer.addItem(new FrontendValue("", config.getEmptyLabel()), List.of(""));
		indexer.finalizeSearch();
	}

	private void indexLabelMap(SqlSearchIndexer indexer, LabelMap labelMap) {
		final BiMap<String, String> labels = labelMap.getDelegate();
		labels.forEach((value, label) -> {
			final FrontendValue frontendValue = new FrontendValue(value, label);
			indexer.addItem(frontendValue, SearchProcessor.extractKeywords(frontendValue));
		});
	}

	private void indexFilterTemplate(SqlSearchIndexer indexer, FilterTemplate template) {
		final URI resolvedUri = template.getResolvedUri();
		try {
			final FrontendValueIndex ignored = template.getIndexService().createUncachedIndex(new FrontendValueIndexKey(
					resolvedUri,
					template.getColumnValue(),
					template.getValue(),
					template.getOptionValue(),
					() -> indexer
			));
		}
		catch (IndexCreationException e) {
			throw new RuntimeException("Failed to index filter template " + template.getId(), e);
		}
	}

	private Set<String> getSearchHandles(SelectFilter<?> filter, boolean includeEmpty) {
		final Set<String> handles = filter.getSearchReferences().stream()
				.map(this::buildNameForSearchable)
				.collect(Collectors.toCollection(LinkedHashSet::new));
		if (includeEmpty) {
			handles.add(EMPTY_SEARCH_HANDLE);
		}
		return handles;
	}

	private SqlSearchIndexer getIndexerFor(Searchable searchable) {
		final String handle = buildNameForSearchable(searchable);
		final int priority = getSourcePriority(searchable);
		return indexers.computeIfAbsent(handle, ignored -> new SqlSearchIndexer(handle, priority));
	}

	private String buildNameForSearchable(Searchable searchable) {
		if (!(searchable instanceof Column column)) {
			return searchable.getSearchHandle();
		}

		final String group = config.getColumnGroup(column);
		if (group == null) {
			return column.getSearchHandle();
		}
		return SHARED_COLUMN_PREFIX + group;
	}

	private static int getSourcePriority(Searchable searchable) {
		return switch (searchable) {
			case LabelMap ignored -> 1;
			case FilterTemplate ignored -> 2;
			case Column ignored -> 3;
			default -> Integer.MAX_VALUE;
		};
	}

	private static String normalize(String value) {
		return value.toLowerCase(Locale.ROOT);
	}

	private final class SqlSearchIndexer extends Search<FrontendValue> {

		private final String sourceHandle;
		private final int sourcePriority;
		private final Set<String> seenValues = ConcurrentHashMap.newKeySet();
		private final List<SearchRow> pendingRows = new ArrayList<>();

		private SqlSearchIndexer(String sourceHandle, int sourcePriority) {
			this.sourceHandle = sourceHandle;
			this.sourcePriority = sourcePriority;
		}

		@Override
		public synchronized void finalizeSearch() {
			flush();
			seenValues.clear();
		}

		@Override
		public long calculateSize() {
			final Long count = dslContext.selectCount()
					.from(searchTable)
					.where(SOURCE_HANDLE.eq(sourceHandle))
					.fetchOne(0, Long.class);
			return count == null ? 0 : count;
		}

		@Override
		public List<FrontendValue> findExact(String searchTerm, int maxValue) {
			throw new UnsupportedOperationException("Use SqlSearchProcessor.findExact instead");
		}

		@Override
		public synchronized void addItem(FrontendValue frontendValue, List<String> keywords) {
			// Each source contributes a value only once. Buffering keeps inserts bounded without retaining the complete
			// dataset in memory; finalizeSearch flushes the last non-full batch.
			if (!seenValues.add(frontendValue.getValue())) {
				return;
			}

			pendingRows.add(toSearchRow(frontendValue));
			if (pendingRows.size() >= config.getBatchSize()) {
				flush();
			}
		}

		private void registerValuesRaw(Collection<String> values) {
			for (String value : values) {
				if (value == null || value.isBlank()) {
					continue;
				}
				addItem(new FrontendValue(value, value), Collections.emptyList());
			}
		}

		private SearchRow toSearchRow(FrontendValue frontendValue) {
			final String normalizedValue = normalize(frontendValue.getValue());
			final String normalizedLabel = normalize(frontendValue.getLabel());
			final String normalizedOptionValue = frontendValue.getOptionValue() == null ? "" : normalize(frontendValue.getOptionValue());
			final String searchText = String.join(" ", normalizedValue, normalizedLabel, normalizedOptionValue).trim();
			return new SearchRow(
					sourceHandle,
					sourcePriority,
					frontendValue.getValue(),
					frontendValue.getLabel(),
					frontendValue.getOptionValue(),
					normalizedValue,
					normalizedLabel,
					searchText
			);
		}

		private void flush() {
			if (pendingRows.isEmpty()) {
				return;
			}

			final List<InsertValuesStepN<?>> inserts = new ArrayList<>(pendingRows.size());
			for (SearchRow pendingRow : pendingRows) {
				final RowN row = row((Object[]) new Object[]{
						pendingRow.sourceHandle(),
						pendingRow.sourcePriority(),
						pendingRow.value(),
						pendingRow.label(),
						pendingRow.optionValue(),
						pendingRow.normalizedValue(),
						pendingRow.normalizedLabel(),
						pendingRow.searchText()
				});
				inserts.add(dslContext.insertInto(searchTable).columns(TABLE_FIELDS).values(row));
			}
			try {
				dslContext.batch(inserts).execute();
				pendingRows.clear();
			}
			catch (RuntimeException e) {
				indexingFailure.compareAndSet(null, e);
				throw e;
			}
		}
	}

	private record SearchRow(
			String sourceHandle,
			int sourcePriority,
			String value,
			String label,
			String optionValue,
			String normalizedValue,
			String normalizedLabel,
			String searchText
	) {
	}

	private static final class FinalizeSqlSearchJob extends Job {

		private final Set<ColumnId> columns;
		private final SqlSearchProcessor searchProcessor;

		private FinalizeSqlSearchJob(Set<ColumnId> columns, SqlSearchProcessor searchProcessor) {
			this.columns = columns;
			this.searchProcessor = searchProcessor;
		}

		@Override
		public void execute() {
			getProgressReporter().setMax(columns.size());
			for (ColumnId column : columns) {
				searchProcessor.finalizeSearch(column.resolve());
				getProgressReporter().report(1);
			}
		}

		@Override
		public String getLabel() {
			return "Finalize SQL filter search on %d columns".formatted(columns.size());
		}
	}
}

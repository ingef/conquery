package com.bakdata.conquery.models.messages.namespaces.specific;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.bakdata.conquery.io.cps.CPSType;
import com.bakdata.conquery.models.common.daterange.CDateRange;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.datasets.Table;
import com.bakdata.conquery.models.datasets.concepts.Concept;
import com.bakdata.conquery.models.datasets.concepts.ConceptElement;
import com.bakdata.conquery.models.datasets.concepts.Connector;
import com.bakdata.conquery.models.datasets.concepts.MatchingStats;
import com.bakdata.conquery.models.datasets.concepts.tree.TreeConcept;
import com.bakdata.conquery.models.events.Bucket;
import com.bakdata.conquery.models.events.CBlock;
import com.bakdata.conquery.models.identifiable.ids.specific.CBlockId;
import com.bakdata.conquery.models.identifiable.ids.specific.ConceptElementId;
import com.bakdata.conquery.models.identifiable.ids.specific.ConceptId;
import com.bakdata.conquery.models.jobs.Job;
import com.bakdata.conquery.models.messages.namespaces.NamespacedMessage;
import com.bakdata.conquery.models.messages.namespaces.WorkerMessage;
import com.bakdata.conquery.models.worker.Worker;
import com.bakdata.conquery.util.progressreporter.ProgressReporter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.google.common.base.Functions;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.mina.core.future.WriteFuture;
import org.jetbrains.annotations.Nullable;

/**
 * For each {@link com.bakdata.conquery.models.query.queryplan.specific.ConceptNode} calculate the number of matching events and the span of date-ranges.
 */
@CPSType(id = "UPDATE_MATCHING_STATS", base = NamespacedMessage.class)
@Slf4j
@RequiredArgsConstructor(onConstructor_ = {@JsonCreator})
@EqualsAndHashCode(callSuper = false)
public class UpdateMatchingStatsMessage extends WorkerMessage {

	@Getter
	private final Collection<ConceptId> concepts;

	@Nullable
	private static CDateRange spannedValidityDates(Bucket bucket, int event, Iterable<Column> dateColumns) {
		int maxDate = CDateRange.NEGATIVE_INFINITY;
		int minDate = CDateRange.POSITIVE_INFINITY;

		for (Column c : dateColumns) {

			if (!bucket.has(event, c)) {
				continue;
			}

			final CDateRange time = bucket.getAsDateRange(event, c);

			if (time.hasUpperBound()) {
				maxDate = Math.max(time.getMaxValue(), maxDate);
			}

			if (time.hasLowerBound()) {
				minDate = Math.min(time.getMinValue(), minDate);
			}
		}

		final CDateRange span;

		if (minDate == CDateRange.POSITIVE_INFINITY && maxDate == CDateRange.NEGATIVE_INFINITY) {
			span = null;
		}
		else if (minDate == CDateRange.POSITIVE_INFINITY) {
			span = CDateRange.atMost(maxDate);
		}
		else if (maxDate == CDateRange.NEGATIVE_INFINITY) {
			span = CDateRange.atLeast(minDate);
		}
		else {
			span = CDateRange.of(minDate, maxDate);
		}
		return span;
	}


	@Override
	public void react(Worker worker) throws Exception {
		worker.getJobManager().addSlowJob(new UpdateMatchingStatsJob(worker, concepts));
	}

	@RequiredArgsConstructor
	private static class UpdateMatchingStatsJob extends Job {
		private final Worker worker;
		private final Collection<ConceptId> concepts;

		@Override
		public void execute() throws Exception {
			try(Stream<CBlock> allCBlocks = worker.getStorage().getAllCBlocks()) {
				if (allCBlocks.findAny().isEmpty()) {
					log.debug("Worker {} is empty, skipping.", worker);
					return;
				}
			}

			final ProgressReporter progressReporter = getProgressReporter();
			progressReporter.setMax(concepts.size());

			log.info("BEGIN update Matching stats for {} Concepts", concepts.size());

			final Map<? extends ConceptId, CompletableFuture<Void>>
					subJobs =
					concepts.stream()
							.collect(Collectors.toMap(Functions.identity(),
													  conceptId -> CompletableFuture.runAsync(() -> {

														  Map<ConceptElementId<?>, MatchingStats.Entry> matchingStats = calculateConceptMatches(conceptId, worker);

														  final WriteFuture writeFuture = worker.send(new UpdateElementMatchingStats(worker.getInfo().getId(), matchingStats));

														  progressReporter.report(1);
													  }, worker.getJobsExecutorService())
							));


			log.debug("All jobs submitted. Waiting for completion.");


			final CompletableFuture<Void> all = CompletableFuture.allOf(subJobs.values().toArray(CompletableFuture[]::new));

			do {
				try {
					all.get(1, TimeUnit.MINUTES);
				}
				catch (TimeoutException exception) {
					// Count unfinished matching stats jobs.
					if (log.isDebugEnabled()) {
						final long unfinished = subJobs.values().stream().filter(Predicate.not(CompletableFuture::isDone)).count();
						log.debug("{} still waiting for {} tasks", worker.getInfo().getDataset(), unfinished);
					}

					// When trace, also log the unfinished jobs.
					if (log.isTraceEnabled()) {
						subJobs.forEach((concept, future) -> {
							if (future.isDone()) {
								return;
							}

							log.trace("Still waiting for `{}`", concept);

						});
					}
				}
			} while (!all.isDone());

			log.debug("DONE collecting matching stats for {}", worker.getInfo().getDataset());

		}

		@Override
		public String getLabel() {
			return String.format("Calculate Matching Stats for %s", worker.getInfo().getDataset());
		}

		private static Map<ConceptElementId<?>, MatchingStats.Entry> calculateConceptMatches(ConceptId conceptId, Worker worker) {

			Concept<?> concept = conceptId.resolve();

			final Map<ConceptElementId<?>, MatchingStats.Accumulator> matchingStats = new HashMap<>(concept.countElements());

			log.debug("BEGIN calculating for `{}`", conceptId);

			try (Stream<CBlockId> allCBlocks = worker.getStorage().getAllCBlockIds()) {

				for (CBlockId cBlockId : allCBlocks.toList()) {

					if (!cBlockId.getConnector().getConcept().equals(conceptId)) {
						continue;
					}

					try {
						CBlock cBlock = cBlockId.resolve();
						final Bucket bucket = cBlock.getBucket().resolve();
						final Table table = bucket.getTable().resolve();
						final List<Column> dateColumns = Arrays.stream(table.getColumns()).filter(t -> t.getType().isDateCompatible()).toList();

						for (String entity : bucket.entities()) {
							final long hashedEntity = MatchingStats.Accumulator.hashEntity(entity);

							final int entityEnd = bucket.getEntityEnd(entity);

							for (int event = bucket.getEntityStart(entity); event < entityEnd; event++) {

								final int[] localIds = cBlock.getPathToMostSpecificChild(event);
								final CDateRange span = spannedValidityDates(bucket, event, dateColumns);

								if (!(concept instanceof TreeConcept) || localIds == null) {
									final MatchingStats.Accumulator accumulator = matchingStats.computeIfAbsent(conceptId, (ignored) -> new MatchingStats.Accumulator());
									accumulator
											 .addEvents(hashedEntity, 1, span);
									continue;
								}

								if (Connector.isNotContained(localIds)) {
									continue;
								}

								ConceptElement<?> element = ((TreeConcept) concept).getElementByLocalIdPath(localIds);

								while (element != null) {
									final MatchingStats.Accumulator accumulator = matchingStats.computeIfAbsent(element.getId(), (ignored) -> new MatchingStats.Accumulator());
									accumulator
											 .addEvents(hashedEntity, 1, span);
									element = element.getParent();
								}
							}
						}

					}
					catch (Exception e) {
						log.error("Failed to collect the matching stats for {}", cBlockId, e);
					}
				}
			}

			log.trace("DONE calculating for `{}`", conceptId);

			Map<ConceptElementId<?>, MatchingStats.Entry> entries = new HashMap<>(matchingStats.size());
			matchingStats.forEach((element, accumulator) -> entries.put(element, accumulator.toEntry()));
			return entries;
		}

	}
}

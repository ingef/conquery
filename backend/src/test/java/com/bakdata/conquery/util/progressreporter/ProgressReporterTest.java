package com.bakdata.conquery.util.progressreporter;

import static com.bakdata.conquery.util.progressreporter.ProgressReporterUtil.MAX_PROGRESS;
import static com.bakdata.conquery.util.progressreporter.ProgressReporterUtil.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.bakdata.conquery.io.jackson.Jackson;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;

@Slf4j
public class ProgressReporterTest {
	private static List<Integer> hourMarkerPositions(String estimate) {
		final List<Integer> positions = new ArrayList<>();
		for (int index = estimate.indexOf('h'); index >= 0; index = estimate.indexOf('h', index + 1)) {
			positions.add(index);
		}
		return positions;
	}

	@Test
	public void alignmentTest() {
		final long maxProgress = 100;
		final long waitedMillis = 2_000;
		final String initialEstimate = ProgressReporterUtil.buildProgressReportString(false, 1, maxProgress, 0, waitedMillis);
		final List<Integer> initialHourPositions = hourMarkerPositions(initialEstimate);
		assertThat(initialHourPositions).hasSize(2);

		for (int tick = 1; tick <= 10; tick++) {
			final long elapsedMillis = tick * 100L;
			final String estimate = ProgressReporterUtil.buildProgressReportString(false, 1 + tick, maxProgress, elapsedMillis, waitedMillis);
			assertThat(estimate).isNotEqualTo(initialEstimate);
			assertThat(hourMarkerPositions(estimate)).isEqualTo(initialHourPositions);
		}
	}

	@Test
	public void basicTest() throws InterruptedException {

		ProgressReporter pr = ProgressReporter.createStarted();
		pr.setMax(100);
		assertThat(pr.getEstimate()).contains(UNKNOWN);
		Thread.sleep(100);

		pr.report(1);

		log.info(pr.getEstimate());
		pr.report(99);
		assertThat(pr.isDone()).isFalse();
		pr.done();

		assertThat(pr.isDone()).isTrue();
		assertThat(pr.getEstimate()).isEqualTo(MAX_PROGRESS);
	}

	@Test
	public void serialisationTest() throws JsonProcessingException, InterruptedException {
		ProgressReporterImpl pr = (ProgressReporterImpl)ProgressReporter.createStarted();
		pr.setMax(100);
		assertThat(pr.getEstimate()).contains(UNKNOWN);
		Thread.sleep(100);
		pr.report(1);
		log.info(pr.getEstimate());

		JsonNode json = Jackson.MAPPER.valueToTree(pr);
		log.info(json.asText());
		ImmutableProgressReporter deserialized = (ImmutableProgressReporter) Jackson.MAPPER.treeToValue(json, ProgressReporter.class);

		log.info(deserialized.getEstimate());
		Thread.sleep(100);
		log.info(deserialized.getEstimate());
	}
}

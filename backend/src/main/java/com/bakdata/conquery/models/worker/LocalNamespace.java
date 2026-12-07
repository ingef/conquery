package com.bakdata.conquery.models.worker;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.bakdata.conquery.io.storage.NamespaceStorage;
import com.bakdata.conquery.mode.local.SqlEntityResolver;
import com.bakdata.conquery.mode.local.SqlStorageHandler;
import com.bakdata.conquery.mode.local.UpdateMatchingStatsSqlJob;
import com.bakdata.conquery.models.config.DatabaseConnectionConfig;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.identifiable.ids.specific.ColumnId;
import com.bakdata.conquery.models.jobs.JobManager;
import com.bakdata.conquery.models.query.ExecutionManager;
import com.bakdata.conquery.sql.conquery.SqlMatchingStats;
import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.execution.SqlExecutionService;
import com.bakdata.conquery.util.search.SearchProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;

@Getter
@Slf4j
public class LocalNamespace extends Namespace {

	private final DialectBundle dialect;
	private final DSLContext dslContext;
	private final SqlStorageHandler storageHandler;
	private final SqlMatchingStats matchingStats;

	public LocalNamespace(
			DialectBundle dialect,
			ObjectMapper preprocessMapper,
			NamespaceStorage storage,
			ExecutionManager executionManager,
			DSLContext dslContext,
			SqlExecutionService sqlExecutionService,
			SqlStorageHandler storageHandler,
			JobManager jobManager,
			SearchProcessor filterSearch,
			SqlEntityResolver sqlEntityResolver,
			DatabaseConnectionConfig databaseConfig,
			boolean reuseExistingConceptIdTables
	) {
		super(preprocessMapper, storage, executionManager, jobManager, filterSearch, sqlEntityResolver);

		this.dslContext = dslContext;
		this.storageHandler = storageHandler;
		this.dialect = dialect;
		this.matchingStats = new SqlMatchingStats(
				sqlExecutionService,
				dialect.getFunctionProvider(),
				databaseConfig.getPrimaryColumn(),
				databaseConfig.getMatchingStatsWorkers(),
				databaseConfig.getMatchingStatsRetries(),
				reuseExistingConceptIdTables
		);
	}


	@Override
	void updateMatchingStats() {
		getJobManager().addSlowJob(
				new UpdateMatchingStatsSqlJob(getStorage().getAllConcepts().toList(), getDataset(), getStorage(), getMatchingStats())
		);
	}

	@Override
	void registerColumnValuesInSearch(Set<Column> columns) {
		for (Column column : columns) {
			try {
				final Stream<String> stringStream = storageHandler.lookupColumnValues(getStorage(), column);
				getFilterSearch().registerValues(column, stringStream.collect(Collectors.toSet()));
			} catch (Exception e) {
				log.error("Problem collecting column values for {}", column, e);
			}
		}

		final Set<ColumnId> columnIds = columns.stream().map(Column::getId).collect(Collectors.toSet());
		getJobManager().addSlowJob(getFilterSearch().createFinalizeFilterSearchJob(this, columnIds));
	}
}

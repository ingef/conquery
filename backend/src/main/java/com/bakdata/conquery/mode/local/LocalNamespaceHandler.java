package com.bakdata.conquery.mode.local;

import java.time.Clock;

import com.bakdata.conquery.io.storage.MetaStorage;
import com.bakdata.conquery.io.storage.NamespaceStorage;
import com.bakdata.conquery.mode.NamespaceHandler;
import com.bakdata.conquery.mode.NamespaceSetupData;
import com.bakdata.conquery.mode.cluster.InternalMapperFactory;
import com.bakdata.conquery.models.config.ConqueryConfig;
import com.bakdata.conquery.models.identifiable.ids.specific.DatasetId;
import com.bakdata.conquery.models.query.ExecutionManager;
import com.bakdata.conquery.models.worker.DatasetRegistry;
import com.bakdata.conquery.models.worker.LocalNamespace;
import com.bakdata.conquery.sql.conquery.SqlExecutionManager;
import com.bakdata.conquery.sql.conversion.NodeConversions;
import com.bakdata.conquery.sql.conversion.SqlConverter;
import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.execution.ResultSetProcessor;
import com.bakdata.conquery.sql.execution.SqlExecutionService;
import io.dropwizard.core.setup.Environment;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;

@RequiredArgsConstructor
@Slf4j
public class LocalNamespaceHandler implements NamespaceHandler<LocalNamespace> {

	private final ConqueryConfig config;
	private final InternalMapperFactory internalMapperFactory;
	private final ConnectionManager connectionManager;
	private final Clock clock;

	@Override
	public LocalNamespace createNamespace(
			NamespaceStorage namespaceStorage,
			MetaStorage metaStorage,
			DatasetRegistry<LocalNamespace> datasetRegistry,
			Environment environment) {

		final ManagedConnection connection = connectionManager.getConnection(namespaceStorage.getDataset());
		try {
			final DSLContext dslContext = connection.connect();
			final DialectBundle dialectBundle = connection.getConnection().getDialect().getDialectBundle();
			final NamespaceSetupData namespaceData = NamespaceHandler.createNamespaceSetup(
					namespaceStorage,
					config,
					internalMapperFactory,
					datasetRegistry,
					config.getSearch().createSearchProcessor(
							environment,
							namespaceStorage.getDataset().getId(),
							dslContext,
							dialectBundle.getFunctionProvider()
					)
			);

			final ResultSetProcessor resultSetProcessor = dialectBundle.getResultSetProcessor(config);
			final SqlExecutionService sqlExecutionService = new SqlExecutionService(dslContext, resultSetProcessor);

			final NodeConversions nodeConversions = new NodeConversions(config.getIdColumns(), dialectBundle, dslContext, sqlExecutionService, clock, connection.getConnection().getPrimaryColumn());
			final SqlConverter sqlConverter = new SqlConverter(nodeConversions, config);
			final ExecutionManager executionManager = new SqlExecutionManager(sqlConverter, sqlExecutionService, metaStorage, datasetRegistry, config);
			final SqlStorageHandler sqlStorageHandler = new SqlStorageHandler(sqlExecutionService);
			final SqlEntityResolver sqlEntityResolver = new SqlEntityResolver(config.getIdColumns(), dslContext, dialectBundle, sqlExecutionService);

			return new LocalNamespace(
					dialectBundle,
					namespaceData.preprocessMapper(),
					namespaceStorage,
					executionManager,
					dslContext,
					sqlExecutionService,
					sqlStorageHandler,
					namespaceData.jobManager(),
					namespaceData.filterSearch(),
					sqlEntityResolver,
					connection.getConnection(),
					config.getSqlConnectorConfig().isReuseExistingConceptIdTables()
			);
		} catch (Exception e) {
			log.error("Failed to load namespaceStorage for {}", namespaceStorage.getPathName(), e);
			throw e;
		}
	}

	@Override
	public void removeNamespace(DatasetId id, LocalNamespace namespace) {
		// nothing to do
	}

}

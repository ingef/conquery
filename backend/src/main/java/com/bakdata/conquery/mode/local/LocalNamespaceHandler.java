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
import com.bakdata.conquery.sql.conversion.ResolvedFormAdapter;
import com.bakdata.conquery.sql.conversion.ResolvedFormMapper;
import com.bakdata.conquery.sql.conversion.ResolvedQueryAdapter;
import com.bakdata.conquery.sql.conversion.ResolvedQueryMapper;
import com.bakdata.conquery.sql.conversion.ResolvedQuerySourceMapper;
import com.bakdata.conquery.sql.conversion.ResolvedTableExportAdapter;
import com.bakdata.conquery.sql.conversion.ResolvedTableExportMapper;
import com.bakdata.conquery.sql.conversion.SqlConverter;
import com.bakdata.conquery.sql.conversion.dialect.DialectBundle;
import com.bakdata.conquery.sql.execution.ResultSetProcessor;
import com.bakdata.conquery.sql.execution.SqlExecutionService;
import com.bakdata.conquery.sql.translate.DefaultSqlTranslator;
import com.bakdata.conquery.sql.translate.FormSqlTranslator;
import com.bakdata.conquery.sql.translate.TableExportSqlTranslator;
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

		NamespaceSetupData namespaceData = NamespaceHandler.createNamespaceSetup(namespaceStorage, config, internalMapperFactory, datasetRegistry, environment);

		ManagedConnection connection = connectionManager.getConnection(namespaceStorage.getDataset());
		try {
			DSLContext dslContext = connection.connect();
			DialectBundle dialectBundle = connection.getConnection().getDialect().getDialectBundle();

			final ResultSetProcessor resultSetProcessor = dialectBundle.getResultSetProcessor(
					value -> config.getLocale().getDateReader().parseToLocalDate(value)
			);
			SqlExecutionService sqlExecutionService = new SqlExecutionService(dslContext, resultSetProcessor);

			ResolvedQueryMapper resolvedQueryMapper = new ResolvedQueryMapper(
					config.getIdColumns(), dialectBundle.getFunctionProvider(), clock,
					connection.getConnection().getPrimaryColumn());
			ResolvedQueryAdapter resolvedQueryAdapter = new ResolvedQueryAdapter(
					environment.getValidator(), new DefaultSqlTranslator(dslContext), resolvedQueryMapper);
			ResolvedQuerySourceMapper sourceMapper = new ResolvedQuerySourceMapper(
					resolvedQueryMapper,
					new ResolvedFormMapper(resolvedQueryMapper),
					new ResolvedTableExportMapper(clock, connection.getConnection().getPrimaryColumn()),
					environment.getValidator());
			ResolvedTableExportAdapter tableExportAdapter = new ResolvedTableExportAdapter(
					sourceMapper,
					new TableExportSqlTranslator(dslContext));
			ResolvedFormAdapter formAdapter = new ResolvedFormAdapter(
					sourceMapper, new FormSqlTranslator(dslContext));
			SqlConverter sqlConverter = new SqlConverter(
					resolvedQueryAdapter, tableExportAdapter, formAdapter, dialectBundle.getTranslatorDialect());
			ExecutionManager executionManager = new SqlExecutionManager(sqlConverter, sqlExecutionService, metaStorage, datasetRegistry, config);
			SqlStorageHandler sqlStorageHandler = new SqlStorageHandler(sqlExecutionService);
			SqlEntityResolver sqlEntityResolver = new SqlEntityResolver(config.getIdColumns(), dslContext, dialectBundle, sqlExecutionService);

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

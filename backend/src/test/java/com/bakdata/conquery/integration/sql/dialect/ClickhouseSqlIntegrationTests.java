package com.bakdata.conquery.integration.sql.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import com.bakdata.conquery.TestTags;
import com.bakdata.conquery.integration.ConqueryIntegrationTests;
import com.bakdata.conquery.integration.IntegrationTests;
import com.bakdata.conquery.integration.json.SqlTestDataImporter;
import com.bakdata.conquery.integration.json.TestDataImporter;
import com.bakdata.conquery.integration.sql.CsvTableImporter;
import com.bakdata.conquery.mode.local.ManagedConnection;
import com.bakdata.conquery.models.config.ConqueryConfig;
import com.bakdata.conquery.models.config.DatabaseConnectionConfig;
import com.bakdata.conquery.models.config.Dialect;
import com.bakdata.conquery.models.datasets.MajorTypeId;
import com.bakdata.conquery.sql.conversion.dialect.clickhouse.ClickhouseDialectBundle;
import com.bakdata.conquery.sql.conversion.dialect.clickhouse.ClickhouseResultSetProcessor;
import com.bakdata.conquery.sql.model.operation.BuiltInConditions;
import com.bakdata.conquery.sql.model.operation.ResolvedCondition;
import com.bakdata.conquery.sql.model.schema.ResolvedColumn;
import com.bakdata.conquery.sql.model.schema.SqlTable;
import com.bakdata.conquery.sql.translate.conversion.condition.ResolvedConditionConverter;
import com.bakdata.conquery.sql.translate.dialect.clickhouse.ClickhouseTranslatorDialect;
import com.google.common.base.Strings;
import lombok.Getter;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.InsertValuesStepN;
import org.jooq.Record;
import org.jooq.RowN;
import org.jooq.Table;
import org.jooq.conf.ParamType;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.testcontainers.clickhouse.ClickHouseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.utility.DockerImageName;

@Slf4j
public class ClickhouseSqlIntegrationTests extends IntegrationTests {

	// 26.9 answers with ZSTD-compressed responses, which clickhouse-jdbc 0.9.8 cannot read
	private final static DockerImageName IMAGE_TAG = DockerImageName.parse("clickhouse/clickhouse-server:26.8");
	private static boolean useLocal = true;
	private static DSLContext dslContext;
	private static ManagedConnection managedConnection;

	static {
		final String raw = System.getenv("USE_LOCAL_CH_DB");
		if (!Strings.isNullOrEmpty(raw)) {
			useLocal = Boolean.parseBoolean(raw);
		}
	}

	public ClickhouseSqlIntegrationTests() {
		super(ConqueryIntegrationTests.DEFAULT_SQL_TEST_ROOT, "com.bakdata.conquery.integration");
	}


	@SneakyThrows
	@AfterAll
	public static void tearDownClass() {

	}

	@BeforeAll
	static void before() throws Exception {
		TestContextProvider provider = useLocal
									   ? new ClickhouseTestContainerContextProvider()
									   : new RemoteClickhouseContextProvider();

		log.info("Running Clickhouse tests with {}.", provider.getClass().getSimpleName());

		managedConnection = new ManagedConnection("test", provider.getSqlConnectorConfig(), provider.getDatabaseConfig(), null);
		managedConnection.start();

		dslContext = managedConnection.connect();
	}

	@AfterAll
	static void after() throws Exception {
		managedConnection.stop();
	}

	@Test
	@Tag(TestTags.INTEGRATION_SQL_BACKEND)
	void shouldReadConceptValueArraysThroughJdbc() {
		final Field<String> value = DSL.field(DSL.name("value"), String.class);
		final ClickhouseTranslatorDialect dialect = new ClickhouseTranslatorDialect();
		final ClickhouseResultSetProcessor reader = new ClickhouseResultSetProcessor(new ConqueryConfig());
		final Table<?> distinct = dslContext.selectDistinct(value)
				.from(DSL.table("(select arrayJoin(CAST(['20', '3', '20', NULL] AS Array(Nullable(String)))) as value)"))
				.asTable("concept_values");
		final String sql = dslContext.select(dialect.aggregateConceptValues(value, false), dialect.aggregateConceptValues(value, true))
				.from(distinct).getSQL(ParamType.INLINED);

		dslContext.connection(connection -> {
			try (final Statement statement = connection.createStatement();
				 final ResultSet result = statement.executeQuery(sql)) {
				assertTrue(result.next());
				assertEquals(List.of("20", "3"), reader.getStringList(result, 1));
				assertEquals(List.of(3, 20), reader.getIntegerList(result, 2));
			}
			try (final Statement statement = connection.createStatement();
				 final ResultSet result = statement.executeQuery(dslContext
						 .select(dialect.aggregateConceptValues(DSL.field("CAST(NULL AS Nullable(String))", String.class), false),
								 DSL.field("NULL"))
						 .getSQL(ParamType.INLINED))) {
				assertTrue(result.next());
				assertNull(reader.getStringList(result, 1));
				assertNull(reader.getStringList(result, 2));
				assertTrue(result.wasNull());
			}
		});
	}

	@Test
	@Tag(TestTags.INTEGRATION_SQL_BACKEND)
	void shouldMatchNullAndNonmatchingValuesUnderNegatedStringEquality() {
		final Table<?> events = DSL.table("(select number as id, arrayElement(CAST([NULL, 'A', 'B'] AS Array(Nullable(String))), number + 1) as value from numbers(3))")
				.as("events");
		final Field<Long> id = DSL.field(DSL.name("events", "id"), Long.class);
		final ResolvedColumn value = new ResolvedColumn("value", SqlTable.of("events", "events"), "value", MajorTypeId.STRING, true);
		final ResolvedCondition equality = new BuiltInConditions.StringValues(value, Set.of("A"));
		final ResolvedCondition singleton = new BuiltInConditions.AllOf(List.of(equality));
		final ResolvedCondition negated = new BuiltInConditions.Not(singleton);
		final ResolvedCondition multiple = new BuiltInConditions.AllOf(List.of(equality, equality));
		final ResolvedConditionConverter converter = new ResolvedConditionConverter();
		final ClickhouseTranslatorDialect dialect = new ClickhouseTranslatorDialect();

		assertEquals(List.of(0L, 2L), dslContext.select(id).from(events)
				.where(converter.convert(negated, dialect)).orderBy(id).fetch(id));
		assertEquals(List.of(1L), dslContext.select(id).from(events)
				.where(converter.convert(new BuiltInConditions.Not(negated), dialect)).orderBy(id).fetch(id));
		assertEquals(List.of(2L), dslContext.select(id).from(events)
				.where(converter.convert(new BuiltInConditions.Not(multiple), dialect)).orderBy(id).fetch(id));
	}

	@TestFactory
	@Tag(TestTags.INTEGRATION_SQL_BACKEND)
	public Stream<DynamicNode> sqlBackendTests() {

		DatabaseConnectionConfig databaseConfig = managedConnection.getConnection();
		TestDialectBundle testHanaDialect = new TestClickhouseDialectBundle();
		TestDataImporter testDataImporter = new SqlTestDataImporter(new CsvTableImporter(dslContext, testHanaDialect, databaseConfig));


		return Stream.concat(
				super.sqlProgrammaticTests(databaseConfig, managedConnection.getConfig(), testDataImporter),
				super.sqlQueryTests(databaseConfig, managedConnection.getConfig(), testDataImporter).stream()
		);
	}

	public static class TestClickhouseDialectBundle extends ClickhouseDialectBundle implements TestDialectBundle {

		public TestFunctionProvider getTestFunctionProvider() {
			return new ClickhouseTestFunctionProvider();
		}

	}

	private static class ClickhouseTestFunctionProvider implements TestFunctionProvider {

		@Override
		public void insertValuesIntoTable(Table<Record> table, List<Field<?>> columns, List<RowN> content, Statement statement, DSLContext dslContext) {

			List<InsertValuesStepN> statements = new ArrayList<>();
			for (RowN rowN : content) {
				InsertValuesStepN<Record> values = dslContext.insertInto(table, columns)
															 .values(rowN);
				statements.add(values);
			}

			dslContext.batch(statements)
					  .execute();
		}

		@Override
		public String createDropTableStatement(Table<Record> table, DSLContext dslContext) {
			return dslContext.dropTable(table)
							 .getSQL(ParamType.INLINED);
		}

	}

	@Getter
	private static class ClickhouseTestContainerContextProvider implements TestContextProvider {

		private final DatabaseConnectionConfig databaseConfig;
		private final TestSqlConnectorConfig sqlConnectorConfig;

		@Container
		private final ClickHouseContainer container;

		public ClickhouseTestContainerContextProvider() {
			this.container = new ClickHouseContainer(IMAGE_TAG);
			this.container.start();

			this.databaseConfig = DatabaseConnectionConfig.builder()
														  .dialect(Dialect.CLICKHOUSE)
														  .jdbcConnectionUrl(container.getJdbcUrl())
														  .databaseUsername(container.getUsername())
														  .databasePassword(container.getPassword())
														  .build();
			this.sqlConnectorConfig = new TestSqlConnectorConfig(databaseConfig);
		}
	}

	@Getter
	private static class RemoteClickhouseContextProvider implements TestContextProvider {

		private final static String PORT = Objects.requireNonNullElse(System.getenv("CONQUERY_SQL_CH_PORT"), "8123");
		private final static String HOST = Objects.requireNonNullElse(System.getenv("CONQUERY_SQL_CH_HOST"), "localhost");
		private final static String CONNECTION_URL = "jdbc:clickhouse://%s:%s/".formatted(HOST, PORT);
		private final static String USERNAME = Objects.requireNonNullElse(System.getenv("CONQUERY_SQL_CH_USER"), "default");
		private final static String PASSWORD = System.getenv("CONQUERY_SQL_CH_PASSWORD");

		private final DatabaseConnectionConfig databaseConfig;
		private final TestSqlConnectorConfig sqlConnectorConfig;

		public RemoteClickhouseContextProvider() {
			this.databaseConfig = DatabaseConnectionConfig.builder()
														  .dialect(Dialect.CLICKHOUSE)
														  .jdbcConnectionUrl(CONNECTION_URL)
														  .databaseUsername(USERNAME)
														  .databasePassword(PASSWORD)
														  .build();
			this.sqlConnectorConfig = new TestSqlConnectorConfig(databaseConfig);
		}

	}

}

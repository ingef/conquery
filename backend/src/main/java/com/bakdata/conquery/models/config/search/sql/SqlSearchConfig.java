package com.bakdata.conquery.models.config.search.sql;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Map;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.bakdata.conquery.io.cps.CPSType;
import com.bakdata.conquery.models.config.search.SearchConfig;
import com.bakdata.conquery.models.datasets.Column;
import com.bakdata.conquery.models.identifiable.ids.specific.DatasetId;
import com.bakdata.conquery.sql.conversion.dialect.SqlFunctionProvider;
import com.bakdata.conquery.util.search.SearchProcessor;
import com.bakdata.conquery.util.search.sql.SqlSearchProcessor;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.dropwizard.core.setup.Environment;
import lombok.Data;
import org.jooq.DSLContext;

@CPSType(id = "SQL", base = SearchConfig.class)
@Data
public class SqlSearchConfig implements SearchConfig {

	@NotBlank
	@Size(max = 40)
	@Pattern(regexp = "[A-Za-z][A-Za-z0-9_]*")
	private String tablePrefix = "conquery_search";

	@Min(1)
	private int batchSize = 500;

	@NotNull
	private String emptyLabel = "No Value";

	@DecimalMin("0.0")
	@DecimalMax("1.0")
	private double hanaFuzzyThreshold = 0.7;

	private boolean sharedDocumentsOnSecondaryId;

	@NotNull
	private Map<@NotBlank String, Map<@NotBlank String, @NotBlank String>> sharedColumnDocuments = Collections.emptyMap();

	@Override
	public SearchProcessor createSearchProcessor(Environment environment, DatasetId id) {
		throw new IllegalStateException("SQL search is only available in local mode with a configured SQL connector");
	}

	@Override
	public SearchProcessor createSearchProcessor(
			Environment environment,
			DatasetId id,
			DSLContext dslContext,
			SqlFunctionProvider functionProvider
	) {
		if (!functionProvider.supportsSqlSearch()) {
			throw new IllegalArgumentException("SQL search is not supported by the configured SQL dialect");
		}

		return new SqlSearchProcessor(this, dslContext, functionProvider, getTableName(id));
	}

	@JsonIgnore
	public String getColumnGroup(Column column) {
		final String tableName = column.getTable().getName();
		final String columnName = column.getName();
		String groupName = sharedColumnDocuments.getOrDefault(tableName, Collections.emptyMap()).get(columnName);
		if (groupName != null) {
			return groupName;
		}

		if (sharedDocumentsOnSecondaryId && column.getSecondaryId() != null) {
			groupName = column.getSecondaryId().getName();
		}
		return groupName;
	}

	/**
	 * Derives a stable, SQL-safe table name for this dataset.
	 *
	 * <p>The hash keeps datasets in separate physical tables without exposing potentially invalid or overly long
	 * dataset identifiers in SQL object names. It deliberately contains no rebuild/version component because the
	 * table is dropped and recreated in place.</p>
	 */
	@JsonIgnore
	public String getTableName(DatasetId id) {
		try {
			final MessageDigest digest = MessageDigest.getInstance("SHA-256");
			final byte[] hash = digest.digest(id.getName().getBytes(StandardCharsets.UTF_8));
			return "%s_%s".formatted(tablePrefix, HexFormat.of().formatHex(hash, 0, 10));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}
}

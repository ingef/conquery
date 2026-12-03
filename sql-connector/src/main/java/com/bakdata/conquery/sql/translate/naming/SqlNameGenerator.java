package com.bakdata.conquery.sql.translate.naming;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import com.bakdata.conquery.sql.model.node.ConceptNode;
import com.bakdata.conquery.sql.model.operation.ResolvedFilter;
import com.bakdata.conquery.sql.model.operation.ResolvedSelect;
import com.bakdata.conquery.sql.model.schema.ResolvedConnector;
import com.bakdata.conquery.sql.translate.ir.CteStep;
import com.bakdata.conquery.sql.translate.ir.JoinMode;
import lombok.RequiredArgsConstructor;

/**
 * Stateful generator for unique, length-constrained SQL aliases and CTE names.
 *
 * <p>The same instance must be reused throughout a conversion context tree. Naming operations accept resolved SQL
 * model types so their stable technical identifiers remain part of the translate contract. Instances are not
 * thread-safe.</p>
 */
@RequiredArgsConstructor
public class SqlNameGenerator {

	private static final Pattern WHITESPACE = Pattern.compile("\\s+");

	private final Map<String, Integer> operationCountMap = new HashMap<>();
	private final int nameMaxLength;

	private int conceptCount;
	private int andCount;
	private int orCount;
	private int reusableStepCount;
	private int intermediateColumnCount;

	/** Creates a unique, length-constrained name for a reusable query-source step. */
	public String reusableStepName(String baseName) {
		String suffix = "-source-%d".formatted(++reusableStepCount);
		int baseLength = Math.max(0, nameMaxLength - suffix.length());
		String truncatedBase = baseName.length() > baseLength
				? baseName.substring(baseName.length() - baseLength)
				: baseName;
		return truncatedBase + suffix;
	}

	/** Names a column used within a query without exceeding the dialect's identifier limit. */
	public String intermediateColumnName(String operationAlias, String role) {
		final String candidate = "%s-%s".formatted(operationAlias, role);
		if (candidate.length() <= nameMaxLength) {
			return candidate;
		}

		// Distinct operation aliases can share a suffix after truncation.
		return ensureValidLength("%s-%d".formatted(candidate, ++intermediateColumnCount));
	}

	public String cteStepName(CteStep cteStep, String nodeLabel) {
		return ensureValidLength(cteStep.cteName(nodeLabel));
	}

	public String selectName(ResolvedSelect select) {
		return operationName(select.name());
	}

	public String filterName(ResolvedFilter filter) {
		return operationName(filter.name());
	}

	private String operationName(String operationName) {
		int operationCount = operationCountMap.merge(operationName, 1, Integer::sum);
		String normalizedName = lowerAndReplaceWhitespace(operationName);
		return ensureValidLength("%s-%d".formatted(normalizedName, operationCount));
	}

	public String conceptName(ConceptNode concept) {
		return conceptName(concept.logicalId());
	}

	private String conceptName(String conceptLabel) {
		String normalizedLabel = lowerAndReplaceWhitespace(conceptLabel);
		return ensureValidLength("concept_%s-%d".formatted(normalizedLabel, ++conceptCount));
	}

	public String conceptConnectorName(ConceptNode concept, ResolvedConnector connector) {
		return conceptConnectorName(concept.logicalId(), connector.logicalId());
	}

	/** TODO Remove this legacy-backend bridge once backend converters consume resolved query nodes. */
	public String legacyConceptConnectorName(String conceptName, String connectorName) {
		return conceptConnectorName(conceptName, connectorName);
	}

	private String conceptConnectorName(String conceptLabel, String connectorName) {
		String normalizedConceptLabel = lowerAndReplaceWhitespace(conceptLabel);
		String normalizedConnectorName = lowerAndReplaceWhitespace(connectorName);
		return ensureValidLength("concept_%s_%s-%d".formatted(normalizedConceptLabel, normalizedConnectorName, conceptCount));
	}

	public String joinedNodeName(JoinMode logicalOperation) {
		return switch (logicalOperation) {
			case INNER -> "AND-%d".formatted(++andCount);
			case FULL_OUTER -> "OR-%d".formatted(++orCount);
			case LEFT -> throw new UnsupportedOperationException("Creating CTE names for LEFT joins is not supported");
		};
	}

	private String ensureValidLength(String input) {
		if (input.length() > nameMaxLength) {
			int removeIndex = input.length() - nameMaxLength;
			return input.substring(removeIndex);
		}
		return input;
	}

	private static String lowerAndReplaceWhitespace(String name) {
		return WHITESPACE.matcher(name.toLowerCase())
				.replaceAll("_");
	}
}

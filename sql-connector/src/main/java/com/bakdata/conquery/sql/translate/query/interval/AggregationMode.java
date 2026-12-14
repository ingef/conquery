package com.bakdata.conquery.sql.translate.query.interval;

import com.bakdata.conquery.sql.translate.ir.Selects;

/**
 * Determines if the date that is getting interval-packed is stored as validity date of {@link Selects} or as two explicit fields.
 */
enum AggregationMode {
	VALIDITY_DATE,
	ARBITRARY_SELECT
}

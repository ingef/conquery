package com.bakdata.conquery.sql.validation;

import java.util.Set;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import lombok.NonNull;
import lombok.experimental.UtilityClass;

/** Validates the complete resolved query graph before SQL compilation starts. */
@UtilityClass
public final class ResolvedQueryValidation {

	public static <T> void validate(@NonNull T query, @NonNull Validator validator) {
		final Set<ConstraintViolation<T>> violations = validator.validate(query);
		if (!violations.isEmpty()) {
			throw new ConstraintViolationException(violations);
		}
	}
}

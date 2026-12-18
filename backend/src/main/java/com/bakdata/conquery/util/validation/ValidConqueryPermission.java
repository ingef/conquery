package com.bakdata.conquery.util.validation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Validate Shiro permissions
 */
@NotBlank
@Pattern(regexp=ValidConqueryPermission.PERMISSION_PATTERN, message="Provide a valid shiro permission string with 3 parts at most, following this pattern: " + ValidConqueryPermission.PERMISSION_PATTERN)
@Target({ElementType.TYPE_USE, ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = {}) // No custom validator needed if only using built-ins
public @interface ValidConqueryPermission {
	// The order of {} is intentionally reversed because otherwise it gets picked up by `ElTermResolver`
	String PERMISSION_PATTERN = "^[\\w,*-]+(?::[\\w,*@$}{-]+){0,2}$";
	String message() default "Invalid permission";
	Class<?>[] groups() default {};
	Class<? extends Payload>[] payload() default {};
}

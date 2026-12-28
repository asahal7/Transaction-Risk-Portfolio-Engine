package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.model.Asset;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Applies the asset name rules in {@link Asset} to a request field. */
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidAssetName.Validator.class)
@interface ValidAssetName {

    String message() default "must be 1 to " + Asset.MAX_NAME_LENGTH
            + " characters, not blank, with no control characters";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidAssetName, String> {
        @Override
        public boolean isValid(String name, ConstraintValidatorContext context) {
            return Asset.isValidName(name);
        }
    }
}

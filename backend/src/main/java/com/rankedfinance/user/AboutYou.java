package com.rankedfinance.user;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * A person's About you (spec, About you): what decides the household's comparison group when they
 * are its reference person, and the income its ratio rows use. Only its owner changes it; everyone
 * in their household can see it (spec, About you is shared inside the household). Each field is
 * null when not given.
 *
 * @param birthYear 1900 to this year
 * @param sex {@code male} or {@code female}; null is "prefer not to say"
 * @param livingSituation {@code alone}, {@code partner}, {@code parents}, or {@code other} (with
 *     roommates)
 * @param grossIncomeYearly yearly income before taxes and payroll deductions, 0 or more, as a
 *     decimal string in JSON (ADR 0017)
 */
public record AboutYou(
        Integer birthYear,
        String sex,
        String livingSituation,
        // @JsonFormat makes Jackson (the JSON library) write the number as a string, and @Schema
        // tells the OpenAPI spec so the generated TypeScript type is a string too.
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string", example = "85000.00")
                BigDecimal grossIncomeYearly) {

    /** Nothing filled in yet. */
    public static final AboutYou EMPTY = new AboutYou(null, null, null, null);
}

package com.rankedfinance.households;

import java.math.BigDecimal;
import java.util.List;

/**
 * The household's yearly income before tax (spec 5C-2, Debt-to-income with income before tax): the
 * sum of whatever its admins and members have entered. Guests own no money in it, so theirs never
 * counts and they are never named.
 *
 * @param total the sum; null when nobody has entered one (a 0 entered counts as entered)
 * @param includedNames who entered theirs, oldest membership first ("Based on Alex's income")
 * @param missingNames who hasn't ("Sam hasn't added theirs")
 */
public record GrossIncome(
        BigDecimal total, List<String> includedNames, List<String> missingNames) {}

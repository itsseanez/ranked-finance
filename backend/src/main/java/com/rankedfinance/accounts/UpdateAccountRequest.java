package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * Every field is optional; a null one leaves the account's value unchanged. A linked account takes
 * only name, kind, apr, and hidden (its other fields come from the bank); kind is for linked
 * accounts only. linkedLoanId is for a property only; null leaves it unchanged.
 */
public record UpdateAccountRequest(
        String name,
        String institutionName,
        String mask,
        String kind,
        String apr,
        String minimumPayment,
        String updateReminder,
        Boolean hidden,
        UUID linkedLoanId) {}

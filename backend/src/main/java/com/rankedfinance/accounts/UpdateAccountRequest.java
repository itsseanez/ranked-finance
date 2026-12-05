package com.rankedfinance.accounts;

/** Every field is optional; a null one leaves the account's value unchanged. */
public record UpdateAccountRequest(
        String name,
        String institutionName,
        String mask,
        String apr,
        String minimumPayment,
        String updateReminder,
        Boolean hidden) {}

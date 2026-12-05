package com.rankedfinance.sync;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record StoredTransaction(
        UUID id,
        String providerTransactionId,
        LocalDate date,
        BigDecimal amount,
        boolean pending) {}

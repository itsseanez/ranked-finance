package com.rankedfinance.sync;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A saved row's id, and its date before this save: null for a new row. A provider can move a row to
 * another date, and then both months changed.
 */
public record UpsertedTransaction(UUID id, LocalDate previousDateOrNull) {}

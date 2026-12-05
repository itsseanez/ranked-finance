package com.rankedfinance.sync;

import com.rankedfinance.accounts.AccountResponse;
import java.util.List;

/** A new connection with the accounts it brought in and the ones left out (another currency). */
public record LinkedConnectionResponse(
        ConnectionResponse connection,
        List<AccountResponse> accounts,
        List<SkippedAccount> skipped) {}

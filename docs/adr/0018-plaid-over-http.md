# 0018. Call Plaid over HTTP with `RestClient`, not the Plaid Java SDK

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Plaid publishes a Java SDK (plaid-java 48.0.0). Two things make it a poor fit. It types every money field as `Double` (transaction amounts, both balances, APR percentages), which breaks our rule that money is `BigDecimal` and loses exactness before we can round. It also depends on `org.json:json:20140107`, which is under the JSON License ("shall be used for Good, not Evil"). The FSF and Debian treat that license as non-free, so it conflicts with our AGPL license (ADR 0002). We call about 12 endpoints. Options: the SDK with a workaround, a fork, or our own thin client.

## Decision
Call Plaid's JSON API with Spring's `RestClient` and our own records (`sync/plaid/PlaidJson`). The client uses its own Jackson mapper with `USE_BIG_DECIMAL_FOR_FLOATS`, so every money field is a `BigDecimal`. Credentials go in `PLAID-CLIENT-ID` and `PLAID-SECRET` headers. Values are rounded and converted once, at this boundary, in `sync/plaid`. The `Plaid-Version` header is pinned to `2020-09-14`, the version the spike and the SDK use.

## Consequences
No non-free dependency and no `double` for money. We track Plaid's API changes ourselves: a new field means adding it to a record, and a removed one shows up as a null. Pinning `Plaid-Version` keeps Plaid from changing response shapes under us. We write and test the error handling (`PlaidApiException`, `PlaidUnavailableException`) that the SDK would have given us, and `error_message` is never copied into our exceptions or logs.

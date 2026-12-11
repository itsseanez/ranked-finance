package com.rankedfinance.sync.plaid;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Plaid's request and response bodies, with only the fields we use. Field names are snake_case on
 * the wire; the client's mapper converts them. Every money field is a {@code BigDecimal} so Plaid's
 * long decimals are read exactly (ADR 0018). Unknown fields are ignored.
 */
final class PlaidJson {

    private PlaidJson() {}

    // --- link ---

    record LinkUser(String clientUserId) {}

    record LinkTransactions(Integer daysRequested) {}

    /** Update mode with {@code accountSelectionEnabled} lets the user pick more accounts. */
    record LinkUpdate(Boolean accountSelectionEnabled) {}

    record LinkTokenCreateRequest(
            String clientName,
            String language,
            List<String> countryCodes,
            LinkUser user,
            List<String> products,
            List<String> requiredIfSupportedProducts,
            List<String> additionalConsentedProducts,
            LinkTransactions transactions,
            String webhook,
            String redirectUri,
            String accessToken,
            LinkUpdate update) {}

    record LinkTokenCreateResponse(String linkToken, String expiration, String requestId) {}

    record PublicTokenExchangeRequest(String publicToken) {}

    record PublicTokenExchangeResponse(String accessToken, String itemId, String requestId) {}

    // --- item and institution ---

    record AccessTokenRequest(String accessToken) {}

    record ItemError(String errorType, String errorCode) {}

    record Item(
            String itemId, String institutionId, ItemError error, List<String> billedProducts) {}

    /** ISO 8601 timestamps; null when the update never happened. */
    record TransactionsStatus(String lastSuccessfulUpdate, String lastFailedUpdate) {}

    record ItemStatus(TransactionsStatus transactions) {}

    record ItemGetResponse(Item item, ItemStatus status, String requestId) {}

    record InstitutionsGetByIdRequest(
            String institutionId, List<String> countryCodes, InstitutionOptions options) {}

    /** {@code includeOptionalMetadata} asks Plaid for the logo as well as the name. */
    record InstitutionOptions(boolean includeOptionalMetadata) {}

    /** {@code logo} is a base64 PNG, or null: Plaid has one for some institutions only. */
    record Institution(String institutionId, String name, String logo) {}

    record InstitutionsGetByIdResponse(Institution institution, String requestId) {}

    record ItemRemoveResponse(String requestId) {}

    // --- accounts ---

    record Balances(
            BigDecimal current,
            BigDecimal available,
            BigDecimal limit,
            String isoCurrencyCode,
            String unofficialCurrencyCode) {}

    record Account(
            String accountId,
            String name,
            String officialName,
            String mask,
            String type,
            String subtype,
            String holderCategory,
            Balances balances) {}

    record AccountsGetResponse(List<Account> accounts, Item item, String requestId) {}

    // --- liabilities ---

    record Apr(
            String aprType,
            BigDecimal aprPercentage,
            BigDecimal balanceSubjectToApr,
            BigDecimal interestChargeAmount) {}

    record InterestRate(BigDecimal percentage, String type) {}

    record CreditLiability(
            String accountId,
            List<Apr> aprs,
            BigDecimal minimumPaymentAmount,
            BigDecimal lastStatementBalance,
            BigDecimal lastPaymentAmount) {}

    record StudentLiability(
            String accountId, BigDecimal interestRatePercentage, BigDecimal minimumPaymentAmount) {}

    record MortgageLiability(
            String accountId, InterestRate interestRate, BigDecimal nextMonthlyPayment) {}

    record LoanLiability(
            String accountId, InterestRate interestRate, BigDecimal nextPaymentAmount) {}

    record LineOfCreditLiability(
            String accountId,
            List<Apr> aprs,
            InterestRate interestRate,
            BigDecimal minimumPaymentAmount) {}

    /** Any array can be missing from the response, not just empty. */
    record Liabilities(
            List<CreditLiability> credit,
            List<StudentLiability> student,
            List<MortgageLiability> mortgage,
            List<LoanLiability> loan,
            List<LineOfCreditLiability> lineOfCredit) {}

    record LiabilitiesResponse(Liabilities liabilities) {}

    // --- transactions ---

    record PersonalFinanceCategory(String primary, String detailed) {}

    record Transaction(
            String transactionId,
            String accountId,
            BigDecimal amount,
            String isoCurrencyCode,
            String unofficialCurrencyCode,
            LocalDate date,
            LocalDate authorizedDate,
            boolean pending,
            String pendingTransactionId,
            String name,
            String merchantName,
            PersonalFinanceCategory personalFinanceCategory,
            String logoUrl,
            List<Counterparty> counterparties) {}

    record Counterparty(String name, String logoUrl) {}

    record RemovedTransaction(String transactionId, String accountId) {}

    record TransactionsSyncRequest(String accessToken, String cursor, int count) {}

    record TransactionsSyncResponse(
            List<Transaction> added,
            List<Transaction> modified,
            List<RemovedTransaction> removed,
            boolean hasMore,
            String nextCursor,
            String transactionsUpdateStatus) {}

    // --- webhook keys ---

    record WebhookVerificationKeyGetRequest(String keyId) {}

    /** A JWK (JSON Web Key). {@code expiredAt} is null while the key is active. */
    record WebhookKey(
            String alg,
            String crv,
            String kty,
            String use,
            String x,
            String y,
            String kid,
            Long createdAt,
            Long expiredAt) {}

    record WebhookVerificationKeyGetResponse(WebhookKey key, String requestId) {}

    // --- errors ---

    record PlaidError(String errorType, String errorCode, String errorMessage, String requestId) {}
}

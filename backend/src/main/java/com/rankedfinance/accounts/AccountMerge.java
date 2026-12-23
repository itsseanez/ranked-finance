package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Folds a freshly linked account into the manual account it duplicates, so the manual account keeps
 * its id, name, hidden flag, and history. Touches transactions through SQL only, so accounts needs
 * no type from sync.
 */
@Service
public class AccountMerge {

    private record LinkedFields(
            UUID connectionId,
            String providerAccountId,
            String mask,
            String rawType,
            String rawSubtype,
            String institution,
            BigDecimal apr,
            BigDecimal minimumPayment,
            BigDecimal lastStatementBalance,
            BigDecimal lastPaymentAmount,
            BigDecimal lastStatementInterest,
            String debtType,
            String taxTreatment,
            UUID ownerUserId) {}

    private final JdbcClient jdbcClient;

    private final HouseholdWriteLock writeLock;
    private final ApplicationEventPublisher events;

    public AccountMerge(
            JdbcClient jdbcClient, HouseholdWriteLock writeLock, ApplicationEventPublisher events) {
        this.jdbcClient = jdbcClient;
        this.writeLock = writeLock;
        this.events = events;
    }

    // @Transactional wraps the four steps in one BEGIN/COMMIT: any failure rolls all of them back.
    @Transactional
    public void mergeLinkedIntoManual(UUID householdId, UUID linkedId, UUID manualId) {
        if (linkedId.equals(manualId)) {
            throw new ApiException(ErrorCode.CONFLICT, "An account can't be merged into itself.");
        }
        // Moves the household's transactions, so it takes the household's write lock first, like a
        // sync.
        writeLock.lock(householdId);
        // Lock both rows of this household so the checks below still hold while we merge.
        List<String> sources =
                jdbcClient
                        .sql(
                                "select source from accounts where household_id = :householdId "
                                        + "and id in (:linkedId, :manualId) order by id for update")
                        .param("householdId", householdId)
                        .param("linkedId", linkedId)
                        .param("manualId", manualId)
                        .query(String.class)
                        .list();
        if (sources.size() != 2) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Account not found.");
        }
        String linkedSource = sourceOf(householdId, linkedId);
        String manualSource = sourceOf(householdId, manualId);
        if (!"provider".equals(linkedSource) || !"manual".equals(manualSource)) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only a linked account can merge into a manual one.");
        }
        if (!currencyOf(householdId, linkedId).equals(currencyOf(householdId, manualId))) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only accounts in the same currency can be merged.");
        }
        // 1. Transactions follow the manual account.
        jdbcClient
                .sql(
                        "update transactions set account_id = :manualId "
                                + "where account_id = :linkedId and household_id = :householdId")
                .param("manualId", manualId)
                .param("linkedId", linkedId)
                .param("householdId", householdId)
                .update();

        // 2. Snapshots move over; on the same date the linked balance wins, except that a derived
        // or filled linked row never replaces a real one. (A real row is neither derived nor
        // filled.) A linked derived row does replace a manual filled one: it comes from the
        // transactions, while the filled row only repeats an older balance.
        jdbcClient
                .sql(
                        """
                        insert into balance_snapshots (account_id, user_id, household_id, date,
                                                       balance, derived, filled)
                        select :manualId, (select user_id from accounts where id = :manualId),
                               household_id, date, balance, derived, filled
                        from balance_snapshots
                        where account_id = :linkedId and household_id = :householdId
                        on conflict (account_id, date) do update
                            set balance = excluded.balance, derived = excluded.derived,
                                filled = excluded.filled
                            where balance_snapshots.derived or balance_snapshots.filled
                               or not (excluded.derived or excluded.filled)
                        """)
                .param("manualId", manualId)
                .param("linkedId", linkedId)
                .param("householdId", householdId)
                .update();

        // The linked row must go before its (connection_id, provider_account_id) can be copied
        // onto the manual row, because that pair is unique. Its snapshots are already copied.
        // 3. Copy the card and connection fields. The bank's debt type replaces the typed one when
        // it is specific (not "other"); the
        // switches the owner set (pays_in_full, emergency_fund, monthly_contribution) stay, except
        // that pays_in_full clears when the bank says it isn't a card.
        // 4. Delete the linked row.
        var linked =
                jdbcClient
                        .sql(
                                """
                                select connection_id, provider_account_id, mask, raw_type, raw_subtype,
                                       institution_name, apr, minimum_payment, last_statement_balance,
                                       last_payment_amount, last_statement_interest, debt_type,
                                       tax_treatment, owner_user_id
                                from accounts where id = :linkedId and household_id = :householdId
                                """)
                        .param("linkedId", linkedId)
                        .param("householdId", householdId)
                        .query(
                                (rs, rowNum) ->
                                        new LinkedFields(
                                                rs.getObject("connection_id", UUID.class),
                                                rs.getString("provider_account_id"),
                                                rs.getString("mask"),
                                                rs.getString("raw_type"),
                                                rs.getString("raw_subtype"),
                                                rs.getString("institution_name"),
                                                rs.getBigDecimal("apr"),
                                                rs.getBigDecimal("minimum_payment"),
                                                rs.getBigDecimal("last_statement_balance"),
                                                rs.getBigDecimal("last_payment_amount"),
                                                rs.getBigDecimal("last_statement_interest"),
                                                rs.getString("debt_type"),
                                                rs.getString("tax_treatment"),
                                                rs.getObject("owner_user_id", UUID.class)))
                        .single();
        // Other linked accounts asked "same as this one?" too (a manual account with no last 4
        // matches every account of its kind at the bank). It's linked now, so those questions are
        // answered: the accounts count on their own.
        jdbcClient
                .sql(
                        "update accounts set possible_duplicate_of = null "
                                + "where possible_duplicate_of = :manualId and household_id = :householdId")
                .param("manualId", manualId)
                .param("householdId", householdId)
                .update();
        jdbcClient
                .sql("delete from accounts where id = :linkedId and household_id = :householdId")
                .param("linkedId", linkedId)
                .param("householdId", householdId)
                .update();
        int updated =
                jdbcClient
                        .sql(
                                """
                        update accounts
                        set connection_id = :connectionId, provider_account_id = :providerAccountId,
                            mask = :mask, raw_type = :rawType, raw_subtype = :rawSubtype,
                            institution_name = :institution,
                            apr = coalesce(:apr, apr),
                            minimum_payment = coalesce(:minimumPayment, minimum_payment),
                            last_statement_balance = :lastStatementBalance,
                            last_payment_amount = :lastPaymentAmount,
                            last_statement_interest = :lastStatementInterest,
                            debt_type = coalesce(:bankDebtType, debt_type, :debtType),
                            pays_in_full = pays_in_full and coalesce(:bankDebtType, debt_type) = 'card',
                            tax_treatment = coalesce(tax_treatment, :bankTaxTreatment),
                            source = 'provider', possible_duplicate_of = null,
                            owner_user_id = :linkedOwner
                        where id = :manualId and household_id = :householdId
                        """)
                        .param("connectionId", linked.connectionId())
                        .param("providerAccountId", linked.providerAccountId())
                        .param("mask", linked.mask())
                        .param("rawType", linked.rawType())
                        .param("rawSubtype", linked.rawSubtype())
                        .param("institution", linked.institution())
                        .param("apr", linked.apr())
                        .param("minimumPayment", linked.minimumPayment())
                        .param("lastStatementBalance", linked.lastStatementBalance())
                        .param("lastPaymentAmount", linked.lastPaymentAmount())
                        .param("lastStatementInterest", linked.lastStatementInterest())
                        // The bank's type replaces the typed one only when it is specific: "other"
                        // is what an unrecognized subtype maps to, and must not undo the owner's
                        // "mortgage" or "student".
                        .param(
                                "bankDebtType",
                                "other".equals(linked.debtType()) ? null : linked.debtType())
                        .param("debtType", linked.debtType())
                        // What the owner chose stays; otherwise the bank's answer (Roth) carries
                        // over.
                        .param("bankTaxTreatment", linked.taxTreatment())
                        // The bank feed stays its linker's: the merged account takes the linked
                        // account's owner, so someone else can't take it over and hide it.
                        .param("linkedOwner", linked.ownerUserId())
                        .param("manualId", manualId)
                        .param("householdId", householdId)
                        .update();
        if (updated != 1) {
            throw new IllegalStateException("Merge target vanished; rolling back.");
        }
        // Like emitting an event in Node, but listeners marked BEFORE_COMMIT run just before this
        // transaction commits: networth rebuilds the merged account's history there.
        events.publishEvent(new AccountsMerged(householdId, manualId));
    }

    private String currencyOf(UUID householdId, UUID id) {
        return jdbcClient
                .sql("select currency from accounts where id = :id and household_id = :householdId")
                .param("id", id)
                .param("householdId", householdId)
                .query(String.class)
                .single();
    }

    private String sourceOf(UUID householdId, UUID id) {
        return jdbcClient
                .sql("select source from accounts where id = :id and household_id = :householdId")
                .param("id", id)
                .param("householdId", householdId)
                .query(String.class)
                .single();
    }
}

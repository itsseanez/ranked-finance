package com.rankedfinance.accounts;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Every method takes the user id first and scopes its SQL to it. */
@Repository
public class AccountRepository {

    // "left join lateral" runs the subquery once per account row, so it can see a.id: here it
    // picks each account's newest snapshot (null columns when there is none). Like a
    // per-item .find() in JS, but done in SQL. The balance is the newest row of any kind (a filled
    // day repeats the last real balance); "as of" and the count read real rows only, so a day the
    // fill carried forward never looks like an update.
    private static final String SELECT =
            """
            select a.id, a.source, a.name, a.institution_name, a.mask, a.kind, a.currency, a.apr,
                   a.minimum_payment, a.update_reminder, a.hidden, a.closed_on,
                   a.connection_id, c.status as connection_status, a.provider_account_id,
                   a.kind_confirmed, a.kind_set_by_owner, a.closed_by_provider,
                   a.possible_duplicate_of, dup.name as possible_duplicate_name,
                   a.address, a.valuation_source, a.value_low, a.value_high, a.valued_on,
                   a.linked_loan_id, a.debt_type, a.pays_in_full, a.emergency_fund,
                   a.primary_residence,
                   a.monthly_contribution, a.last_statement_balance, a.last_payment_amount,
                   a.last_statement_interest, a.tax_treatment,
                   latest.balance, recent.balance_as_of, recent.snapshot_count
            from accounts a
            left join connections c on c.id = a.connection_id
            left join accounts dup on dup.id = a.possible_duplicate_of and dup.user_id = :userId
            left join lateral (
                select s.balance from balance_snapshots s
                where s.account_id = a.id
                order by s.date desc
                limit 1
            ) latest on true
            -- The two newest real rows, read newest first by index (account_id, date): the newer
            -- one is "as of", and the count is capped at 2 (delete needed only 0, 1, or more
            -- until Dec 22, 2026; nothing reads it now). Without the "order by", Postgres sequentially scanned the whole table.
            -- An aggregate with no "group by" always returns one row, so no rows gives null and 0.
            cross join lateral (
                select max(r.date) as balance_as_of, count(*) as snapshot_count
                from (
                    select s.date from balance_snapshots s
                    where s.account_id = a.id and s.user_id = :userId
                      and not s.derived and not s.filled
                    order by s.date desc
                    limit 2
                ) r
            ) recent
            where a.user_id = :userId
            """;

    // JdbcClient hands each result row to a RowMapper, like a .map(row => ...) callback in JS.
    private static final RowMapper<Account> ROW_MAPPER =
            (rs, rowNum) -> {
                Date balanceAsOf = rs.getDate("balance_as_of");
                Date closedOn = rs.getDate("closed_on");
                Date valuedOn = rs.getDate("valued_on");
                return new Account(
                        rs.getObject("id", UUID.class),
                        fromDb(AccountSource.class, rs.getString("source")),
                        rs.getString("name"),
                        rs.getString("institution_name"),
                        rs.getString("mask"),
                        fromDb(AccountKind.class, rs.getString("kind")),
                        rs.getString("currency"),
                        rs.getBigDecimal("apr"),
                        rs.getBigDecimal("minimum_payment"),
                        fromDb(UpdateReminder.class, rs.getString("update_reminder")),
                        rs.getBoolean("hidden"),
                        closedOn == null ? null : closedOn.toLocalDate(),
                        rs.getBigDecimal("balance"),
                        balanceAsOf == null ? null : balanceAsOf.toLocalDate(),
                        rs.getInt("snapshot_count"),
                        rs.getObject("connection_id", UUID.class),
                        rs.getString("connection_status"),
                        rs.getString("provider_account_id"),
                        rs.getBoolean("kind_confirmed"),
                        rs.getBoolean("kind_set_by_owner"),
                        rs.getBoolean("closed_by_provider"),
                        rs.getObject("possible_duplicate_of", UUID.class),
                        rs.getString("possible_duplicate_name"),
                        rs.getString("address"),
                        rs.getString("valuation_source") == null
                                ? null
                                : fromDb(ValuationSource.class, rs.getString("valuation_source")),
                        rs.getBigDecimal("value_low"),
                        rs.getBigDecimal("value_high"),
                        valuedOn == null ? null : valuedOn.toLocalDate(),
                        rs.getObject("linked_loan_id", UUID.class),
                        rs.getString("debt_type") == null
                                ? null
                                : fromDb(DebtType.class, rs.getString("debt_type")),
                        rs.getBoolean("pays_in_full"),
                        rs.getBoolean("emergency_fund"),
                        rs.getBoolean("primary_residence"),
                        rs.getBigDecimal("monthly_contribution"),
                        rs.getBigDecimal("last_statement_balance"),
                        rs.getBigDecimal("last_payment_amount"),
                        rs.getBigDecimal("last_statement_interest"),
                        rs.getString("tax_treatment"));
            };

    private static final String UPSERT_SNAPSHOT =
            """
            insert into balance_snapshots (account_id, user_id, date, balance)
            select a.id, a.user_id, :date, :balance
            from accounts a
            where a.id = :accountId and a.user_id = :userId
            on conflict (account_id, date) do update
                set balance = excluded.balance, derived = false, filled = false
            """;

    private static final int BATCH_SIZE = 1_000;

    // The four facts follow the account's kind, so a kind change never breaks a check: a debt
    // keeps (or gets) a type, and the cash-only, card-only, and investing-only facts clear when
    // the account stops being that. In one UPDATE the old row's values are what each expression
    // reads, so the new kind comes in as :kind (null means unchanged).
    private static final String FACTS_FOLLOW_KIND =
            """
            debt_type = case when coalesce(cast(:kind as text), kind) = 'debt'
                             then coalesce(debt_type, :mappedDebtType) end,
            pays_in_full = pays_in_full and coalesce(cast(:kind as text), kind) = 'debt',
            emergency_fund = emergency_fund and coalesce(cast(:kind as text), kind) = 'cash',
            primary_residence = primary_residence
                and coalesce(cast(:kind as text), kind) = 'property',
            monthly_contribution = case
                when coalesce(cast(:kind as text), kind) in ('investment', 'retirement', 'hsa')
                then monthly_contribution end,
            tax_treatment = case when coalesce(cast(:kind as text), kind) = 'retirement'
                                 then tax_treatment end
            """;

    private final JdbcClient jdbcClient;
    // JdbcClient has no batch API; NamedParameterJdbcTemplate.batchUpdate sends many statements in
    // one round trip.
    private final NamedParameterJdbcTemplate batchJdbc;

    public AccountRepository(JdbcClient jdbcClient, NamedParameterJdbcTemplate batchJdbc) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
    }

    // Enums are stored as their lowercase names; these two helpers are the only conversion.
    private static String toDb(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> E fromDb(Class<E> type, String value) {
        return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    public List<Account> findAll(UUID userId) {
        return jdbcClient
                .sql(SELECT + " order by a.created_at, a.id")
                .param("userId", userId)
                .query(ROW_MAPPER)
                .list();
    }

    public Optional<Account> findById(UUID userId, UUID id) {
        return jdbcClient
                .sql(SELECT + " and a.id = :id")
                .param("userId", userId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    /**
     * An open property other than {@code exceptId} (may be null) that links this loan. Old data may
     * link one loan to several properties, so this takes the oldest instead of requiring one.
     */
    public Optional<Account> findPropertyLinkedTo(UUID userId, UUID loanId, UUID exceptId) {
        return jdbcClient
                .sql(
                        SELECT
                                + """
                                 and a.linked_loan_id = :loanId and a.closed_on is null
                                 and a.id is distinct from cast(:exceptId as uuid)
                                 order by a.created_at, a.id limit 1
                                """)
                .param("userId", userId)
                .param("loanId", loanId)
                .param("exceptId", exceptId)
                .query(ROW_MAPPER)
                .optional();
    }

    public UUID insertManual(UUID userId, NewManualAccount account) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into accounts (id, user_id, source, name, institution_name, mask,
                                              kind, currency, apr, minimum_payment, update_reminder,
                                              debt_type)
                        values (:id, :userId, 'manual', :name, :institutionName, :mask,
                                :kind, :currency, :apr, :minimumPayment, :updateReminder,
                                :debtType)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("name", account.name())
                .param("institutionName", account.institutionName())
                .param("mask", account.mask())
                .param("kind", toDb(account.kind()))
                .param("currency", account.currency())
                .param("apr", account.apr())
                .param("minimumPayment", account.minimumPayment())
                .param("updateReminder", toDb(account.updateReminder()))
                .param("debtType", account.debtType() == null ? null : toDb(account.debtType()))
                .update();
        return id;
    }

    /** A home, car, or other asset: always a manual account, with its valuation columns. */
    public UUID insertAsset(UUID userId, NewAsset asset) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into accounts (id, user_id, source, name, kind, currency,
                                              update_reminder, address, valuation_source,
                                              value_low, value_high, valued_on, linked_loan_id)
                        values (:id, :userId, 'manual', :name, :kind, :currency,
                                :updateReminder, :address, :valuationSource,
                                :valueLow, :valueHigh, :valuedOn, :linkedLoanId)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("name", asset.name())
                .param("kind", toDb(asset.kind()))
                .param("currency", asset.currency())
                .param("updateReminder", toDb(asset.updateReminder()))
                .param("address", asset.address())
                .param(
                        "valuationSource",
                        asset.valuationSource() == null ? null : toDb(asset.valuationSource()))
                .param("valueLow", asset.valueLow())
                .param("valueHigh", asset.valueHigh())
                .param("valuedOn", asset.valuedOn())
                .param("linkedLoanId", asset.linkedLoanId())
                .update();
        if (asset.linkedLoanId() != null) {
            makeMortgage(userId, asset.linkedLoanId());
        }
        return id;
    }

    /** Records where a property's value came from, with the estimate's range (null for manual). */
    public void setValuation(
            UUID userId,
            UUID id,
            ValuationSource source,
            BigDecimal low,
            BigDecimal high,
            LocalDate valuedOn,
            UpdateReminder reminder) {
        jdbcClient
                .sql(
                        """
                        update accounts
                        set valuation_source = :source, value_low = :low, value_high = :high,
                            valued_on = :valuedOn, update_reminder = :reminder
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("source", toDb(source))
                .param("low", low)
                .param("high", high)
                .param("valuedOn", valuedOn)
                .param("reminder", toDb(reminder))
                .update();
    }

    /** Where a property's value comes from now; null for other kinds or an unknown id. */
    public ValuationSource valuationSource(UUID userId, UUID id) {
        return jdbcClient
                .sql("select valuation_source from accounts where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .query(String.class)
                .optional()
                .map(v -> fromDb(ValuationSource.class, v))
                .orElse(null);
    }

    public void setValuationAttempt(UUID userId, UUID id, LocalDate date) {
        jdbcClient
                .sql(
                        """
                        update accounts set valuation_attempted_on = :date
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("date", date)
                .update();
    }

    public void setLinkedLoan(UUID userId, UUID id, UUID loanId) {
        jdbcClient
                .sql(
                        "update accounts set linked_loan_id = :loanId where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("loanId", loanId)
                .update();
        if (loanId != null) {
            makeMortgage(userId, loanId);
        }
    }

    // A loan linked to a home is a mortgage (docs/design.md). It is no longer a card, so
    // "paid in full each month" goes with the old type. Runs in the caller's transaction.
    private void makeMortgage(UUID userId, UUID loanId) {
        jdbcClient
                .sql(
                        """
                        update accounts set debt_type = 'mortgage', pays_in_full = false
                        where id = :loanId and user_id = :userId and kind = 'debt'
                        """)
                .param("loanId", loanId)
                .param("userId", userId)
                .update();
    }

    /**
     * Open estimated homes last valued on or before the cutoff and not already tried today, so a
     * failing lookup is retried at most once a day.
     */
    public List<UUID> staleEstimateIds(UUID userId, LocalDate cutoff, LocalDate today) {
        return jdbcClient
                .sql(
                        """
                        select id from accounts
                        where user_id = :userId and valuation_source = 'estimate'
                          and closed_on is null and valued_on <= :cutoff
                          and (valuation_attempted_on is null or valuation_attempted_on < :today)
                        order by valued_on, id
                        """)
                .param("userId", userId)
                .param("cutoff", cutoff)
                .param("today", today)
                .query(UUID.class)
                .list();
    }

    /**
     * One snapshot per account per day: a second write on the same date replaces the balance. This
     * is a real row, so it also replaces a filled or derived row on that day.
     */
    public void upsertSnapshot(UUID userId, UUID accountId, LocalDate date, BigDecimal balance) {
        jdbcClient
                .sql(UPSERT_SNAPSHOT)
                .param("accountId", accountId)
                .param("userId", userId)
                .param("date", date)
                .param("balance", balance)
                .update();
    }

    /**
     * Writes many days of one account's balances in batches, with the same rules as {@link
     * #upsertSnapshot}: one row per day, and nothing when the account isn't the user's.
     */
    public void insertSnapshots(UUID userId, UUID accountId, Map<LocalDate, BigDecimal> balances) {
        List<SqlParameterSource> rows =
                balances.entrySet().stream()
                        .map(
                                e ->
                                        (SqlParameterSource)
                                                new MapSqlParameterSource()
                                                        .addValue("accountId", accountId)
                                                        .addValue("userId", userId)
                                                        .addValue("date", e.getKey())
                                                        .addValue("balance", e.getValue()))
                        .toList();
        for (int from = 0; from < rows.size(); from += BATCH_SIZE) {
            batchJdbc.batchUpdate(
                    UPSERT_SNAPSHOT,
                    rows.subList(from, Math.min(rows.size(), from + BATCH_SIZE))
                            .toArray(SqlParameterSource[]::new));
        }
    }

    public void update(
            UUID userId,
            UUID id,
            String name,
            String institutionName,
            String mask,
            BigDecimal apr,
            BigDecimal minimumPayment,
            UpdateReminder reminder,
            boolean hidden) {
        jdbcClient
                .sql(
                        """
                        update accounts
                        set name = :name, institution_name = :institutionName, mask = :mask, apr = :apr,
                            minimum_payment = :minimumPayment, update_reminder = :reminder,
                            hidden = :hidden
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("name", name)
                .param("institutionName", institutionName)
                .param("mask", mask)
                .param("apr", apr)
                .param("minimumPayment", minimumPayment)
                .param("reminder", toDb(reminder))
                .param("hidden", hidden)
                .update();
    }

    public void setClosedOn(UUID userId, UUID id, LocalDate closedOnOrNull) {
        jdbcClient
                .sql(
                        "update accounts set closed_on = :closedOn where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("closedOn", closedOnOrNull)
                .update();
    }

    public Optional<Account> findByProviderAccount(
            UUID userId, UUID connectionId, String providerAccountId) {
        return jdbcClient
                .sql(
                        SELECT
                                + " and a.connection_id = :connectionId"
                                + " and a.provider_account_id = :providerAccountId")
                .param("userId", userId)
                .param("connectionId", connectionId)
                .param("providerAccountId", providerAccountId)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<Account> findByConnection(UUID userId, UUID connectionId) {
        return jdbcClient
                .sql(SELECT + " and a.connection_id = :connectionId order by a.created_at, a.id")
                .param("userId", userId)
                .param("connectionId", connectionId)
                .query(ROW_MAPPER)
                .list();
    }

    public UUID insertLinked(UUID userId, NewLinkedAccount account) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into accounts (id, user_id, connection_id, source, name, institution_name,
                                              mask, kind, kind_confirmed, currency, apr, minimum_payment,
                                              provider_account_id, raw_type, raw_subtype,
                                              possible_duplicate_of, last_statement_balance,
                                              last_payment_amount, last_statement_interest,
                                              debt_type, tax_treatment)
                        values (:id, :userId, :connectionId, 'provider', :name, :institutionName,
                                :mask, :kind, :kindConfirmed, :currency, :apr, :minimumPayment,
                                :providerAccountId, :rawType, :rawSubtype,
                                :possibleDuplicateOf, :lastStatementBalance,
                                :lastPaymentAmount, :lastStatementInterest, :debtType,
                                :taxTreatment)
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("connectionId", account.connectionId())
                .param("name", account.name())
                .param("institutionName", account.institutionName())
                .param("mask", account.mask())
                .param("kind", toDb(account.kind()))
                .param("kindConfirmed", account.kindConfirmed())
                .param("currency", account.currency())
                .param("apr", account.apr())
                .param("minimumPayment", account.minimumPayment())
                .param("providerAccountId", account.providerAccountId())
                .param("rawType", account.rawType())
                .param("rawSubtype", account.rawSubtype())
                .param("possibleDuplicateOf", account.possibleDuplicateOf())
                .param("lastStatementBalance", account.lastStatementBalance())
                .param("lastPaymentAmount", account.lastPaymentAmount())
                .param("lastStatementInterest", account.lastStatementInterest())
                .param(
                        "debtType",
                        account.kind() == AccountKind.DEBT
                                ? toDb(
                                        DebtType.fromProvider(
                                                account.rawType(), account.rawSubtype()))
                                : null)
                .param(
                        "taxTreatment",
                        account.kind() == AccountKind.RETIREMENT
                                ? TaxTreatment.fromSubtype(account.rawSubtype())
                                : null)
                .update();
        return id;
    }

    // coalesce(:x, column) keeps the current value when the update carries null for that field.
    public void updateLinked(UUID userId, UUID id, LinkedAccountUpdate u) {
        jdbcClient
                .sql(
                        """
                        update accounts
                        set mask = :mask, raw_type = :rawType, raw_subtype = :rawSubtype,
                            kind = coalesce(:kind, kind),
                            kind_confirmed = coalesce(:kindConfirmed, kind_confirmed),
                            apr = coalesce(:apr, apr),
                            minimum_payment = coalesce(:minimumPayment, minimum_payment),
                            last_statement_balance = coalesce(:lastStatementBalance, last_statement_balance),
                            last_payment_amount = coalesce(:lastPaymentAmount, last_payment_amount),
                            last_statement_interest = coalesce(:lastStatementInterest, last_statement_interest),
                        """
                                + FACTS_FOLLOW_KIND
                                + " where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("mask", u.mask())
                .param("rawType", u.rawType())
                .param("rawSubtype", u.rawSubtype())
                .param("kind", u.kindOrNull() == null ? null : toDb(u.kindOrNull()))
                .param("kindConfirmed", u.kindConfirmedOrNull())
                .param("apr", u.aprOrNull())
                .param("minimumPayment", u.minimumPaymentOrNull())
                .param("lastStatementBalance", u.lastStatementBalanceOrNull())
                .param("lastPaymentAmount", u.lastPaymentAmountOrNull())
                .param("lastStatementInterest", u.lastStatementInterestOrNull())
                .param("mappedDebtType", toDb(DebtType.fromProvider(u.rawType(), u.rawSubtype())))
                .update();
    }

    public List<ConnectionFlags> connectionFlags(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select status, disconnect_at is not null as disconnect_soon,
                               new_accounts_available
                        from connections
                        where linked_by_user_id = :userId and status <> 'removed'
                        order by created_at, id
                        """)
                .param("userId", userId)
                .query(
                        (rs, rowNum) ->
                                new ConnectionFlags(
                                        rs.getString("status"),
                                        rs.getBoolean("disconnect_soon"),
                                        rs.getBoolean("new_accounts_available")))
                .list();
    }

    public void setPossibleDuplicateOf(UUID userId, UUID id, UUID duplicateOfOrNull) {
        jdbcClient
                .sql(
                        """
                        update accounts set possible_duplicate_of = :duplicateOf
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("duplicateOf", duplicateOfOrNull)
                .update();
    }

    public void closeByProvider(UUID userId, UUID id, LocalDate closedOn) {
        jdbcClient
                .sql(
                        """
                        update accounts set closed_on = :closedOn, closed_by_provider = true
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("closedOn", closedOn)
                .update();
    }

    public void reopenByProvider(UUID userId, UUID id) {
        jdbcClient
                .sql(
                        """
                        update accounts set closed_on = null, closed_by_provider = false
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .update();
    }

    /**
     * Detaches a linked account from its connection; balance and history stay. An open duplicate
     * question is dropped with the link, so the account counts again.
     */
    public void convertToManual(UUID userId, UUID id) {
        jdbcClient
                .sql(
                        """
                        update accounts
                        set source = 'manual', connection_id = null, provider_account_id = null,
                            closed_on = null, closed_by_provider = false,
                            update_reminder = 'monthly', possible_duplicate_of = null
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .update();
    }

    public void setKindByOwner(UUID userId, UUID id, AccountKind kind) {
        // The provider's own words, if there are any, pick the debt type when the owner says
        // "debt".
        var raw =
                jdbcClient
                        .sql(
                                "select raw_type, raw_subtype from accounts "
                                        + "where id = :id and user_id = :userId")
                        .param("id", id)
                        .param("userId", userId)
                        .query(
                                (rs, rowNum) ->
                                        DebtType.fromProvider(
                                                rs.getString("raw_type"),
                                                rs.getString("raw_subtype")))
                        .optional()
                        .orElse(DebtType.OTHER);
        jdbcClient
                .sql(
                        """
                        update accounts
                        set kind = :kind, kind_set_by_owner = true, kind_confirmed = true,
                        """
                                + FACTS_FOLLOW_KIND
                                + " where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("kind", toDb(kind))
                .param("mappedDebtType", toDb(raw))
                .update();
    }

    /** The owner's four facts. The service has already checked them against the account's kind. */
    public void setFacts(
            UUID userId,
            UUID id,
            DebtType debtType,
            boolean paysInFull,
            boolean emergencyFund,
            BigDecimal monthlyContribution) {
        jdbcClient
                .sql(
                        """
                        update accounts
                        set debt_type = :debtType, pays_in_full = :paysInFull,
                            emergency_fund = :emergencyFund,
                            monthly_contribution = :monthlyContribution
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("debtType", debtType == null ? null : toDb(debtType))
                .param("paysInFull", paysInFull)
                .param("emergencyFund", emergencyFund)
                .param("monthlyContribution", monthlyContribution)
                .update();
    }

    /** The owner's choice for a retirement account. The service has checked the kind. */
    public void setTaxTreatment(UUID userId, UUID id, String taxTreatment) {
        jdbcClient
                .sql("update accounts set tax_treatment = :t where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .param("t", taxTreatment)
                .update();
    }

    /**
     * Makes this property the owner's primary residence (or, with false, clears it). The owner's
     * other flags clear first, in the same transaction, so the one-per-owner unique index never
     * trips. The service has already checked the account is a property.
     */
    @Transactional
    public void setPrimaryResidence(UUID userId, UUID id, boolean value) {
        if (value) {
            jdbcClient
                    .sql(
                            """
                            update accounts set primary_residence = false
                            where user_id = :userId and primary_residence and id <> :id
                            """)
                    .param("id", id)
                    .param("userId", userId)
                    .update();
        }
        jdbcClient
                .sql(
                        """
                        update accounts set primary_residence = :value
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("value", value)
                .update();
    }

    /** Clears the owner's primary residence flag, whichever property has it. */
    public void clearPrimaryResidence(UUID userId) {
        jdbcClient
                .sql(
                        "update accounts set primary_residence = false"
                                + " where user_id = :userId and primary_residence")
                .param("userId", userId)
                .update();
    }

    /**
     * The months this account has transactions in, so a delete can recompute just those months'
     * totals. A range read of the account's entries in the (account_id, date) index, so it reads
     * every one of the account's transactions once (cheap next to the delete that follows), never
     * the rest of the table.
     */
    public Set<YearMonth> transactionMonths(UUID userId, UUID accountId) {
        return new HashSet<>(
                jdbcClient
                        .sql(
                                """
                                select distinct date_trunc('month', date)::date as month
                                from transactions
                                where account_id = :accountId and user_id = :userId
                                """)
                        .param("accountId", accountId)
                        .param("userId", userId)
                        .query((rs, i) -> YearMonth.from(rs.getDate("month").toLocalDate()))
                        .list());
    }

    /**
     * Remembers a deleted linked account by its provider id on its connection, so a later sync
     * skips it. Deleting the same one twice is harmless.
     */
    public void tombstone(UUID userId, UUID connectionId, String providerAccountId) {
        jdbcClient
                .sql(
                        """
                        insert into deleted_provider_accounts (user_id, connection_id,
                                                               provider_account_id)
                        select :userId, c.id, :providerAccountId
                        from connections c
                        where c.id = :connectionId and c.linked_by_user_id = :userId
                        on conflict (connection_id, provider_account_id) do nothing
                        """)
                .param("userId", userId)
                .param("connectionId", connectionId)
                .param("providerAccountId", providerAccountId)
                .update();
    }

    /** Whether the owner deleted this provider account permanently (see {@link #tombstone}). */
    public boolean isTombstoned(UUID userId, UUID connectionId, String providerAccountId) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                          select 1 from deleted_provider_accounts
                          where connection_id = :connectionId
                            and provider_account_id = :providerAccountId
                            and user_id = :userId)
                        """)
                .param("userId", userId)
                .param("connectionId", connectionId)
                .param("providerAccountId", providerAccountId)
                .query(Boolean.class)
                .single();
    }

    /**
     * Locks the connection's row for the rest of the transaction with the same lock a sync of it
     * takes ("for no key update", see the sync package's lockForSync), so a delete and a sync of
     * that connection run one after the other. This is SQL on the shared table rather than a call
     * into the sync package, which already depends on this one. False when it isn't the owner's.
     */
    public boolean lockConnection(UUID userId, UUID connectionId) {
        return jdbcClient
                .sql(
                        """
                        select id from connections
                        where linked_by_user_id = :userId and id = :connectionId
                        for no key update
                        """)
                .param("userId", userId)
                .param("connectionId", connectionId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    /**
     * Deletes the row. Its snapshots, transactions (and their splits and transfer suggestions) and
     * loan routes go with it (on delete cascade); a goal, a property's linked loan, a possible
     * duplicate, or the other half of a matched transfer that pointed at it is set to null.
     */
    public void delete(UUID userId, UUID id) {
        jdbcClient
                .sql("delete from accounts where id = :id and user_id = :userId")
                .param("id", id)
                .param("userId", userId)
                .update();
    }
}

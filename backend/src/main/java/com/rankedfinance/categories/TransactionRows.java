package com.rankedfinance.categories;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;

/** The select and row mapper behind every list of {@link TransactionRow}s. */
public final class TransactionRows {

    /**
     * Callers add the {@code where} (scoped to the household, and to what the viewer sees) and bind
     * {@code :viewerId}, the person asking: a row paired with a transaction on a private account
     * the viewer doesn't own says only {@code transfer_counterpart = 'private'}. Nothing else of
     * that other half (its account, its amount, its id) is selected.
     */
    public static final String SELECT =
            """
            select t.id, t.account_id, a.name as account_name, t.date, t.amount, t.currency, t.description,
                   t.merchant, t.merchant_key, t.pending, c.key as category_key, t.category_source,
                   ml.id as merchant_logo_id, ml.tile_color as merchant_logo_color,
                   case when pa.visibility = 'private' and pa.owner_user_id <> :viewerId
                        then 'private' end as transfer_counterpart
            from transactions t
            join accounts a on a.id = t.account_id
            left join categories c on c.id = t.category_id
            left join merchant_logos ml on ml.household_id = t.household_id
                and ml.merchant_key = t.merchant_key and ml.image is not null
            left join transactions pt on pt.id = t.transfer_pair_id
            left join accounts pa on pa.id = pt.account_id
            """;

    public static final RowMapper<TransactionRow> ROW_MAPPER =
            (rs, rowNum) -> {
                String source = rs.getString("category_source");
                String merchant = rs.getString("merchant");
                String description = rs.getString("description");
                String storedKey = rs.getString("merchant_key");
                return new TransactionRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("account_id", UUID.class),
                        rs.getString("account_name"),
                        rs.getObject("date", LocalDate.class),
                        rs.getBigDecimal("amount").toPlainString(),
                        rs.getString("currency"),
                        description,
                        merchant,
                        // Rows saved before the column existed are null until the backfill runs.
                        storedKey != null ? storedKey : MerchantKey.of(merchant, description),
                        rs.getString("category_key"),
                        source == null ? null : CategorySource.fromDb(source),
                        rs.getBoolean("pending"),
                        rs.getObject("merchant_logo_id", UUID.class),
                        rs.getString("merchant_logo_color"),
                        rs.getString("transfer_counterpart"));
            };

    private TransactionRows() {}
}

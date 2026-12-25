package com.rankedfinance.peers;

import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the survey benchmarks. They belong to the install (no {@code household_id}, no row-level
 * security), and the app role may only read them. Each lookup reads one group through the leading
 * columns of the {@code peer_benchmarks_group} index.
 */
@Repository
class PeerRepository {

    /**
     * One group's percentile cut points.
     *
     * @param p1to99 the cut points in order, index 0 being p1
     * @param sampleSize the unweighted households or persons in the group
     * @param dollarMonth the month the dollars are adjusted to
     */
    record Cuts(
            List<BigDecimal> p1to99,
            int sampleSize,
            String source,
            int surveyYear,
            LocalDate dollarMonth) {

        Cuts {
            p1to99 = List.copyOf(p1to99);
        }

        /** The group's median, the p50 cut point. */
        BigDecimal median() {
            return p1to99.get(p1to99.size() / 2);
        }

        /** The p10 cut point, the low end of a peer strip. */
        BigDecimal low() {
            return p1to99.get(9);
        }

        /** The p90 cut point, the high end of a peer strip. */
        BigDecimal high() {
            return p1to99.get(89);
        }
    }

    /** One survey edition; {@code loadedAt} moves only when a new survey year is loaded. */
    record Edition(String source, int surveyYear, LocalDate dollarMonth, Instant loadedAt) {}

    private final JdbcClient jdbcClient;

    PeerRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The group's cut points for a whole-group percentile metric; empty when the group has none.
     * Item rows (the asset rows) are never read here.
     */
    Optional<Cuts> cuts(String metric, PeerGroup g) {
        return cuts(metric, null, g);
    }

    /**
     * The group's cut points for one item of a percentile metric ({@code asset} / {@code cash}), or
     * for the whole group when {@code item} is null; empty when the group has none.
     */
    Optional<Cuts> cuts(String metric, String item, PeerGroup g) {
        List<BigDecimal> values = new ArrayList<>();
        Cuts[] first = new Cuts[1];
        jdbcClient
                .sql(
                        """
                        select value, sample_size, source, survey_year, dollar_month
                        from peer_benchmarks
                        where metric = :metric and unit = :unit and age_band = :ageBand
                          and household_type = :householdType
                          and item is not distinct from :item and percentile is not null
                        order by percentile
                        """)
                .param("metric", metric)
                .param("item", item, Types.VARCHAR)
                .param("unit", g.unit())
                .param("ageBand", g.ageBand())
                .param("householdType", g.householdType())
                .query(
                        rs -> {
                            values.add(rs.getBigDecimal("value"));
                            if (first[0] == null) {
                                Date month = rs.getDate("dollar_month");
                                first[0] =
                                        new Cuts(
                                                List.of(),
                                                rs.getInt("sample_size"),
                                                rs.getString("source"),
                                                rs.getInt("survey_year"),
                                                month == null ? null : month.toLocalDate());
                            }
                        });
        if (first[0] == null) {
            return Optional.empty();
        }
        Cuts c = first[0];
        return Optional.of(
                new Cuts(values, c.sampleSize(), c.source(), c.surveyYear(), c.dollarMonth()));
    }

    /**
     * One rank share.
     *
     * @param households the unweighted households behind it; null on a legacy row
     */
    record RankShare(BigDecimal share, Integer households) {}

    /**
     * One step of a rank's depth curve: the share of the group that holds the rank (stacked) and
     * has saved at least {@code value} whole months (Gold) or years (Diamond, Master, Grandmaster,
     * Legend) of its own expenses.
     *
     * @param households the unweighted households behind it
     */
    record DepthStep(int value, BigDecimal share, int households) {}

    /** The group's SCF rank shares, lowest rank first (Iron never has one); empty when none. */
    Map<Rank, RankShare> shares(PeerGroup g) {
        Map<Rank, RankShare> shares = new EnumMap<>(Rank.class);
        jdbcClient
                .sql(
                        """
                        select rank, share, households
                        from peer_benchmarks
                        where metric = 'rank_share' and unit = :unit and age_band = :ageBand
                          and household_type = :householdType and rank is not null
                        """)
                .param("unit", g.unit())
                .param("ageBand", g.ageBand())
                .param("householdType", g.householdType())
                .query(
                        rs -> {
                            int households = rs.getInt("households");
                            boolean legacy = rs.wasNull();
                            shares.put(
                                    Rank.of(rs.getString("rank")),
                                    new RankShare(
                                            rs.getBigDecimal("share"), legacy ? null : households));
                        });
        return shares;
    }

    /**
     * The group's depth curve for a rank, in order of step; empty when it has none. Each step is
     * the share of the group holding the rank that has saved at least that many whole months (Gold)
     * or years (the higher ranks) of its own expenses.
     */
    List<DepthStep> depth(PeerGroup g, Rank rank) {
        return jdbcClient
                .sql(
                        """
                        select value, share, households
                        from peer_benchmarks
                        where metric = 'rank_depth' and unit = :unit and age_band = :ageBand
                          and household_type = :householdType and rank = :rank
                        order by value
                        """)
                .param("unit", g.unit())
                .param("ageBand", g.ageBand())
                .param("householdType", g.householdType())
                .param("rank", rank.key())
                .query(
                        (rs, i) ->
                                new DepthStep(
                                        rs.getBigDecimal("value").intValueExact(),
                                        rs.getBigDecimal("share"),
                                        rs.getInt("households")))
                .list();
    }

    /**
     * A savings curve's key.
     *
     * @param rank the highest rank its households hold
     * @param unit {@code months} or {@code years}
     */
    record SavingsCurve(Rank rank, String unit) {}

    /**
     * The group's savings curves: per rank and unit, the share of its households at the rank or
     * lower that has saved at least each step, in order of step; empty when it has none.
     */
    Map<SavingsCurve, List<DepthStep>> savings(PeerGroup g) {
        Map<SavingsCurve, List<DepthStep>> curves = new LinkedHashMap<>();
        jdbcClient
                .sql(
                        """
                        select item, rank, value, share, households
                        from peer_benchmarks
                        where metric = 'savings_depth' and unit = :unit and age_band = :ageBand
                          and household_type = :householdType
                        order by rank, item, value
                        """)
                .param("unit", g.unit())
                .param("ageBand", g.ageBand())
                .param("householdType", g.householdType())
                .query(
                        rs -> {
                            SavingsCurve curve =
                                    new SavingsCurve(
                                            Rank.of(rs.getString("rank")), rs.getString("item"));
                            curves.computeIfAbsent(curve, c -> new ArrayList<>())
                                    .add(
                                            new DepthStep(
                                                    rs.getBigDecimal("value").intValueExact(),
                                                    rs.getBigDecimal("share"),
                                                    rs.getInt("households")));
                        });
        return curves;
    }

    /**
     * The group's value per item for a value metric ({@code spending_mean}, {@code
     * debt_holder_median}); empty when the group has none.
     */
    Map<String, BigDecimal> itemValues(String metric, PeerGroup g) {
        return items(metric, "value", g);
    }

    /**
     * The group's share per item for a share metric ({@code debt_holder_share}); a whole-household
     * share ({@code saved_share}, {@code home_ownership}, {@code payment_over_40_share}) comes back
     * under the key {@code ""}. Empty when the group has none.
     */
    Map<String, BigDecimal> itemShares(String metric, PeerGroup g) {
        return items(metric, "share", g);
    }

    private Map<String, BigDecimal> items(String metric, String column, PeerGroup g) {
        Map<String, BigDecimal> items = new LinkedHashMap<>();
        // column is one of two constants above, never input, so it is safe to put in the SQL.
        jdbcClient
                .sql(
                        "select coalesce(item, '') as item, "
                                + column
                                + " as amount from peer_benchmarks"
                                + " where metric = :metric and unit = :unit and age_band = :ageBand"
                                + " and household_type = :householdType and "
                                + column
                                + " is not null order by item")
                .param("metric", metric)
                .param("unit", g.unit())
                .param("ageBand", g.ageBand())
                .param("householdType", g.householdType())
                .query(
                        rs -> {
                            items.put(rs.getString("item"), rs.getBigDecimal("amount"));
                        });
        return items;
    }

    /** Every loaded survey edition, the most recently loaded first. */
    List<Edition> editions() {
        return jdbcClient
                .sql(
                        """
                        select source, survey_year, dollar_month, loaded_at
                        from peer_editions
                        order by loaded_at desc, source
                        """)
                .query(
                        (rs, i) -> {
                            Date month = rs.getDate("dollar_month");
                            return new Edition(
                                    rs.getString("source"),
                                    rs.getInt("survey_year"),
                                    month == null ? null : month.toLocalDate(),
                                    rs.getTimestamp("loaded_at").toInstant());
                        })
                .list();
    }
}

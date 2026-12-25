package com.rankedfinance.peers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Writes peer benchmark rows for a full-app test, as the schema owner (the app role may only read
 * them), and puts the generated rows back afterwards. Each {@code (metric, group)} a test touches
 * is saved and cleared before the first insert, and {@link #restore} deletes the test's rows and
 * re-inserts the saved ones, so other tests see the real {@code R__peer_benchmarks.sql} data.
 */
final class PeerRows {

    private static final String COLUMNS =
            "source, survey_year, dollar_month, unit, age_band, household_type, metric, item,"
                    + " percentile, rank, share, value, sample_size, households";
    private static final String VALUES =
            ":source, :survey_year, :dollar_month, :unit, :age_band, :household_type, :metric,"
                    + " :item, :percentile, :rank, :share, :value, :sample_size, :households";

    private record Key(String metric, PeerGroup group) {}

    private final JdbcClient owner;
    private final Map<Key, List<Map<String, Object>>> saved = new LinkedHashMap<>();
    // Each edition a test wrote, with the generated row it replaced (empty when there was none).
    private final Map<String, List<Map<String, Object>>> editions = new LinkedHashMap<>();

    PeerRows(PostgreSQLContainer postgres) {
        owner =
                JdbcClient.create(
                        new DriverManagerDataSource(
                                postgres.getJdbcUrl(), "rankedfinance", "rankedfinance"));
    }

    /** One value per item ({@code spending_mean}, {@code debt_holder_median}). */
    PeerRows value(String metric, PeerGroup g, String item, String value) {
        clear(metric, g);
        insert(
                row(metric, g, item)
                        .with("value", new BigDecimal(value))
                        .with("dollar_month", LocalDate.of(2026, 11, 1)));
        return this;
    }

    /** A share; {@code item} null for a whole-household share. */
    PeerRows share(String metric, PeerGroup g, String item, String share) {
        clear(metric, g);
        insert(row(metric, g, item).with("share", new BigDecimal(share)));
        return this;
    }

    /** One rank share and the survey households behind it (null for a legacy row). */
    PeerRows rankShare(PeerGroup g, String rank, String share, Integer households) {
        clear("rank_share", g);
        insert(
                row("rank_share", g, null)
                        .with("rank", rank)
                        .with("share", new BigDecimal(share))
                        .with("households", households));
        return this;
    }

    /** One step of a rank's depth curve, with the survey households behind it. */
    PeerRows rankDepth(PeerGroup g, String rank, int value, String share, int households) {
        clear("rank_depth", g);
        insert(
                row("rank_depth", g, null)
                        .with("rank", rank)
                        .with("value", new BigDecimal(value))
                        .with("share", new BigDecimal(share))
                        .with("households", households));
        return this;
    }

    /**
     * One step of a savings curve: of the households at {@code rank} or lower, the share with at
     * least {@code value} {@code unit} saved.
     */
    PeerRows savingsDepth(
            PeerGroup g, String rank, String unit, int value, String share, int households) {
        clear("savings_depth", g);
        insert(
                row("savings_depth", g, unit)
                        .with("rank", rank)
                        .with("value", new BigDecimal(value))
                        .with("share", new BigDecimal(share))
                        .with("households", households));
        return this;
    }

    /** Leaves the group with no rows for the metric. */
    PeerRows none(String metric, PeerGroup g) {
        clear(metric, g);
        return this;
    }

    /** Cut points p1..p99; {@code item} null for a whole-group metric. */
    PeerRows cuts(String metric, PeerGroup g, String item, IntFunction<BigDecimal> cut) {
        clear(metric, g);
        for (int p = 1; p <= 99; p++) {
            insert(
                    row(metric, g, item)
                            .with("percentile", p)
                            .with("value", cut.apply(p))
                            .with("dollar_month", LocalDate.of(2026, 11, 1)));
        }
        return this;
    }

    /**
     * A survey edition row, loaded at the epoch so no update notice shows. It replaces the
     * generated edition for that source, if any, until {@link #restore}.
     */
    PeerRows edition(String source, int surveyYear) {
        editions.computeIfAbsent(
                source,
                s ->
                        owner.sql(
                                        "select source, survey_year, dollar_month, loaded_at"
                                                + " from peer_editions where source = :s")
                                .param("s", s)
                                .query()
                                .listOfRows());
        owner.sql(
                        """
                        insert into peer_editions (source, survey_year, dollar_month, loaded_at)
                        values (:s, :y, '2026-11-01', 'epoch')
                        on conflict (source) do update set survey_year = excluded.survey_year,
                          dollar_month = excluded.dollar_month, loaded_at = excluded.loaded_at
                        """)
                .param("s", source)
                .param("y", surveyYear)
                .update();
        return this;
    }

    /** Deletes what the test wrote and puts the saved rows back. */
    void restore() {
        for (var entry : saved.entrySet()) {
            delete(entry.getKey());
            entry.getValue().forEach(this::insertMap);
        }
        saved.clear();
        for (var entry : editions.entrySet()) {
            owner.sql("delete from peer_editions where source = :s")
                    .param("s", entry.getKey())
                    .update();
            for (Map<String, Object> original : entry.getValue()) {
                owner.sql(
                                "insert into peer_editions (source, survey_year, dollar_month,"
                                        + " loaded_at) values (:source, :survey_year,"
                                        + " :dollar_month, :loaded_at)")
                        .params(original)
                        .update();
            }
        }
        editions.clear();
    }

    private void clear(String metric, PeerGroup g) {
        Key key = new Key(metric, g);
        if (saved.containsKey(key)) {
            return;
        }
        saved.put(
                key,
                owner.sql(
                                "select "
                                        + COLUMNS
                                        + " from peer_benchmarks where metric = :m and unit = :u"
                                        + " and age_band = :a and household_type = :t")
                        .param("m", metric)
                        .param("u", g.unit())
                        .param("a", g.ageBand())
                        .param("t", g.householdType())
                        .query()
                        .listOfRows());
        delete(key);
    }

    private void delete(Key key) {
        owner.sql(
                        "delete from peer_benchmarks where metric = :m and unit = :u"
                                + " and age_band = :a and household_type = :t")
                .param("m", key.metric())
                .param("u", key.group().unit())
                .param("a", key.group().ageBand())
                .param("t", key.group().householdType())
                .update();
    }

    private static Row row(String metric, PeerGroup g, String item) {
        boolean ce = metric.equals("spending_mean");
        return new Row()
                .with("source", ce ? "CE" : "SCF")
                .with("survey_year", ce ? 2024 : 2025)
                .with("unit", g.unit())
                .with("age_band", g.ageBand())
                .with("household_type", g.householdType())
                .with("metric", metric)
                .with("item", item)
                .with("sample_size", 500);
    }

    private void insert(Row row) {
        insertMap(row.values);
    }

    private void insertMap(Map<String, Object> values) {
        var spec =
                owner.sql("insert into peer_benchmarks (" + COLUMNS + ") values (" + VALUES + ")");
        for (String column : COLUMNS.split(", ")) {
            spec = spec.param(column, values.get(column));
        }
        spec.update();
    }

    /** Column values for one row; unset columns are null. */
    private static final class Row {
        private final Map<String, Object> values = new LinkedHashMap<>();

        Row with(String column, Object value) {
            values.put(column, value);
            return this;
        }
    }

    /** The p50 a {@link #cuts} call wrote, for asserting a median. */
    static String median(IntFunction<BigDecimal> cut) {
        return cut.apply(50).setScale(2).toPlainString();
    }

    /** The p-th cut point a {@link #cuts} call wrote, as the API sends it. */
    static String cut(IntFunction<BigDecimal> cut, int p) {
        return cut.apply(p).setScale(2).toPlainString();
    }

    /** All cut points a {@link #cuts} call wrote, for computing an expected standing. */
    static List<BigDecimal> all(IntFunction<BigDecimal> cut) {
        List<BigDecimal> cuts = new ArrayList<>();
        for (int p = 1; p <= 99; p++) {
            cuts.add(cut.apply(p));
        }
        return cuts;
    }
}

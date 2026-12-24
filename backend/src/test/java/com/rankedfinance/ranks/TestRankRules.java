package com.rankedfinance.ranks;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The shipped rules, read from the real data file, for tests that need no database. */
public final class TestRankRules {
    private TestRankRules() {}

    public static RankRules shipped() {
        return build(null, null, null, null, false, null, null, null, null, null);
    }

    /**
     * The shipped rules with every rank's grace days replaced, for buffer tests that must not lean
     * on 14. A ToIntFunction is a function that returns an int, like {@code (rank) => number} in
     * JS.
     */
    static RankRules withGraceDays(ToIntFunction<Rank> graceDays) {
        return build(graceDays, null, null, null, false, null, null, null, null, null);
    }

    /** The shipped rules with one rank's grace days replaced. */
    static RankRules withGrace(Rank rank, int graceDays) {
        return build(null, rank, graceDays, null, false, null, null, null, null, null);
    }

    /** The shipped rules with one rank's clear days replaced. */
    static RankRules withClearDays(Rank rank, int clearDays) {
        return build(null, rank, null, null, false, null, null, null, null, clearDays);
    }

    /** The shipped rules with one rank's measure and window replaced. */
    static RankRules withMeasure(Rank rank, Measure measure, Integer windowDays) {
        return build(null, rank, null, measure, true, windowDays, null, null, null, null);
    }

    /** The shipped rules with one rank's spending multiple replaced. */
    static RankRules withSpendingMultiple(Rank rank, int multiple) {
        return build(null, rank, null, null, false, null, multiple, null, null, null);
    }

    /** The shipped rules with one of a rank's params set to {@code value}, or removed when null. */
    static RankRules withParam(Rank rank, String param, String value) {
        return build(null, rank, null, null, false, null, null, param, value, null);
    }

    private static RankRules build(
            ToIntFunction<Rank> allGrace,
            Rank changed,
            Integer graceOverride,
            Measure measureOverride,
            boolean replaceMeasure,
            Integer windowOverride,
            Integer multipleOverride,
            String paramName,
            String paramValue,
            Integer clearOverride) {
        Map<Rank, RankRules.Definition> rows = new EnumMap<>(Rank.class);
        for (JsonNode rank : read()) {
            Map<String, String> params = new LinkedHashMap<>();
            rank.get("params").forEachEntry((key, value) -> params.put(key, value.asString()));
            Rank key = Rank.of(rank.get("key").asString());
            int grace = allGrace == null ? rank.get("graceDays").asInt() : allGrace.applyAsInt(key);
            Measure measure = Measure.of(rank.get("measure").asString());
            Integer window = rank.has("windowDays") ? rank.get("windowDays").asInt() : null;
            int clear = rank.get("clearDays").asInt();
            if (key == changed) {
                if (graceOverride != null) {
                    grace = graceOverride;
                }
                if (clearOverride != null) {
                    clear = clearOverride;
                }
                if (multipleOverride != null) {
                    params.put("spendingMultiple", String.valueOf(multipleOverride));
                }
                if (paramName != null) {
                    if (paramValue == null) {
                        params.remove(paramName);
                    } else {
                        params.put(paramName, paramValue);
                    }
                }
                if (replaceMeasure) {
                    measure = measureOverride;
                    window = windowOverride;
                }
            }
            rows.put(
                    key,
                    new RankRules.Definition(
                            rank.get("name").asString(), grace, clear, measure, window, params));
        }
        return new RankRules(rows);
    }

    private static JsonNode read() {
        try (InputStream in =
                TestRankRules.class.getClassLoader().getResourceAsStream("ranks/ranks.json")) {
            return JsonMapper.builder().build().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

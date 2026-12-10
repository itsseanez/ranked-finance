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
final class TestRankRules {
    private TestRankRules() {}

    static RankRules shipped() {
        return build(
                node -> node.get("earnDays").asInt(), node -> node.get("dropDays").asInt(), null);
    }

    /**
     * The shipped rules with other day counts, for buffer tests that must not lean on 14. A
     * ToIntFunction is a function that returns an int, like {@code (rank) => number} in JS.
     */
    static RankRules withDays(ToIntFunction<Rank> earnDays, ToIntFunction<Rank> dropDays) {
        return withDays(earnDays, dropDays, null);
    }

    /** The same, also replacing the days known high-interest debt takes to cost Silver. */
    static RankRules withDays(
            ToIntFunction<Rank> earnDays, ToIntFunction<Rank> dropDays, Integer highInterestDays) {
        return build(
                node -> earnDays.applyAsInt(Rank.of(node.get("key").asString())),
                node -> dropDays.applyAsInt(Rank.of(node.get("key").asString())),
                highInterestDays);
    }

    /** The shipped rules with one rank's grace days replaced. */
    static RankRules withGrace(Rank rank, int graceDays) {
        return build(
                node -> node.get("earnDays").asInt(),
                node -> node.get("dropDays").asInt(),
                null,
                rank,
                graceDays,
                null,
                false,
                null);
    }

    /** The shipped rules with one rank's measure and window replaced. */
    static RankRules withMeasure(Rank rank, Measure measure, Integer windowDays) {
        return build(
                node -> node.get("earnDays").asInt(),
                node -> node.get("dropDays").asInt(),
                null,
                rank,
                null,
                measure,
                true,
                windowDays);
    }

    private static RankRules build(
            ToIntFunction<JsonNode> earnDays,
            ToIntFunction<JsonNode> dropDays,
            Integer highInterestDays) {
        return build(earnDays, dropDays, highInterestDays, null, null, null, false, null);
    }

    private static RankRules build(
            ToIntFunction<JsonNode> earnDays,
            ToIntFunction<JsonNode> dropDays,
            Integer highInterestDays,
            Rank changed,
            Integer graceOverride,
            Measure measureOverride,
            boolean replaceMeasure,
            Integer windowOverride) {
        Map<Rank, RankRules.Definition> rows = new EnumMap<>(Rank.class);
        for (JsonNode rank : read()) {
            Map<String, String> params = new LinkedHashMap<>();
            rank.get("params").forEachEntry((key, value) -> params.put(key, value.asString()));
            if (highInterestDays != null && params.containsKey("highInterestDropDays")) {
                params.put("highInterestDropDays", highInterestDays.toString());
            }
            Rank key = Rank.of(rank.get("key").asString());
            int grace = rank.get("graceDays").asInt();
            Measure measure = Measure.of(rank.get("measure").asString());
            Integer window = rank.has("windowDays") ? rank.get("windowDays").asInt() : null;
            if (key == changed) {
                if (graceOverride != null) {
                    grace = graceOverride;
                }
                if (replaceMeasure) {
                    measure = measureOverride;
                    window = windowOverride;
                }
            }
            rows.put(
                    key,
                    new RankRules.Definition(
                            rank.get("name").asString(),
                            earnDays.applyAsInt(rank),
                            dropDays.applyAsInt(rank),
                            grace,
                            measure,
                            window,
                            params));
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

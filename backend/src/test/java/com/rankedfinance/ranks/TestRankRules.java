package com.rankedfinance.ranks;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The shipped rules, read from the real data file, for tests that need no database. */
final class TestRankRules {
    private TestRankRules() {}

    static RankRules shipped() {
        Map<Rank, RankRules.Definition> rows = new EnumMap<>(Rank.class);
        for (JsonNode rank : read()) {
            Map<String, String> params = new LinkedHashMap<>();
            rank.get("params").forEachEntry((key, value) -> params.put(key, value.asString()));
            rows.put(
                    Rank.of(rank.get("key").asString()),
                    new RankRules.Definition(
                            rank.get("name").asString(),
                            rank.get("earnDays").asInt(),
                            rank.get("dropDays").asInt(),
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

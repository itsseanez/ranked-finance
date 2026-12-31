package com.rankedfinance.plan;

import java.util.Locale;

/** The kind of life event a goal was started from. It only names the goal; no math reads it. */
public enum LifeEventPreset {
    MOVE_OUT,
    NEW_CAR,
    BABY,
    WEDDING,
    NEW_JOB,
    CUSTOM;

    /** The lower-case wire value, such as {@code move_out}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The preset for an exact wire value; throws on anything else, null included. */
    public static LifeEventPreset of(String key) {
        for (LifeEventPreset preset : values()) {
            if (preset.key().equals(key)) {
                return preset;
            }
        }
        throw new IllegalArgumentException("Unknown life event preset");
    }
}

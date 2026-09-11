package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.Map;
import java.util.UUID;

/**
 * One node of an {@link IRGraph}.
 *
 * <p>{@code options} values are restricted to what the NBT codec can carry:
 * {@code String}, {@code Integer}, {@code Float}, {@code Boolean}, {@code int[]},
 * {@code float[]}, {@code String[]}. Unconnected-pin default values use the key
 * convention {@code "pin.<portId>"}.
 */
public record IRNode(UUID id, String typeId, Map<String, Object> options) {

    public IRNode {
        options = Map.copyOf(options);
    }

    public String stringOption(String key, String fallback) {
        return options.get(key) instanceof String s ? s : fallback;
    }

    public float floatOption(String key, float fallback) {
        Object v = options.get(key);
        if (v instanceof Float f) return f;
        if (v instanceof Integer i) return i;
        if (v instanceof Boolean b) return b ? 1f : 0f;
        return fallback;
    }

    public int intOption(String key, int fallback) {
        Object v = options.get(key);
        if (v instanceof Integer i) return i;
        if (v instanceof Float f) return (int) (float) f;
        return fallback;
    }

    public boolean boolOption(String key, boolean fallback) {
        Object v = options.get(key);
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.floatValue() != 0f;
        return fallback;
    }

    /** A list option, empty when absent — a physics bone's limit rows are the first user. */
    public String[] stringArrayOption(String key) {
        return options.get(key) instanceof String[] a ? a : new String[0];
    }
}

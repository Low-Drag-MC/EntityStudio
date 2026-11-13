package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.Map;
import java.util.UUID;

/**
 * One connection of an {@link IRGraph}. In a state machine graph, wires between state nodes are transitions:
 * {@code attrs} carries the transition's settings ({@code duration}, {@code hasExitTime}, {@code exitTime},
 * {@code priority}, {@code blendProfile}, {@code blendMode} and the rest), and {@code nestedKey} (nullable) points at
 * the transition-rule graph in {@link IRGraph#nested()}.
 */
public record IRWire(
        UUID fromNode, String fromPort, UUID toNode, String toPort, Map<String, Object> attrs, String nestedKey) {

    public IRWire {
        attrs = Map.copyOf(attrs);
    }

    public IRWire(UUID fromNode, String fromPort, UUID toNode, String toPort) {
        this(fromNode, fromPort, toNode, toPort, Map.of(), null);
    }

    public float floatAttr(String key, float fallback) {
        Object v = attrs.get(key);
        if (v instanceof Float f) return f;
        if (v instanceof Integer i) return i;
        return fallback;
    }

    public boolean boolAttr(String key, boolean fallback) {
        return attrs.get(key) instanceof Boolean b ? b : fallback;
    }

    public int intAttr(String key, int fallback) {
        Object v = attrs.get(key);
        if (v instanceof Integer i) return i;
        if (v instanceof Float f) return (int) (float) f;
        return fallback;
    }

    public String stringAttr(String key, String fallback) {
        return attrs.get(key) instanceof String s ? s : fallback;
    }
}

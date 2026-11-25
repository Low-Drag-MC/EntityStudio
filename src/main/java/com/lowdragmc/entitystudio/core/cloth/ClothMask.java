package com.lowdragmc.entitystudio.core.cloth;

import java.util.Arrays;
import java.util.Objects;

/**
 * One painted layer — UE's editor {@code FPointWeightMap} with its name, target and enable flag: 0..1 per welded
 * particle of the simulation mesh ({@link ClothBuild#particleCount()}). The editor keeps as many as it likes; at most one
 * per target is enabled, and that one is what the simulation reads (UE's {@code PushWeightsToMesh}).
 */
public final class ClothMask {

    public String name;
    public ClothTarget target;
    public boolean enabled;
    public float[] values;

    public ClothMask(String name, ClothTarget target, boolean enabled, float[] values) {
        this.name = name;
        this.target = target;
        this.enabled = enabled;
        this.values = values;
    }

    public ClothMask copy() {
        return new ClothMask(name, target, enabled, values.clone());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ClothMask m
                && name.equals(m.name)
                && target == m.target
                && enabled == m.enabled
                && Arrays.equals(values, m.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, target, enabled, Arrays.hashCode(values));
    }

    @Override
    public String toString() {
        return name + "(" + target + (enabled ? "" : ", off") + ", " + values.length + ")";
    }
}

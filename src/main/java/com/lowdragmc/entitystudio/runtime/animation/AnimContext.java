package com.lowdragmc.entitystudio.runtime.animation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The seam between gameplay and animation (design doc 16 §2).
 *
 * <p>Everything an Animation Blueprint can read about the world arrives through here, and
 * <b>nothing else</b>. That single constraint is what lets the same blueprint run in the editor
 * preview, on every client watching an entity, and (for the montage case) on the server, without
 * any of them knowing where the values came from.
 *
 * <p>Two kinds of value, deliberately kept apart:
 *
 * <ul>
 *   <li><b>Derived</b> — speed, grounded, and friends. Computed locally from state every side
 *       already has. These are <b>never replicated</b>: sending them would cost bandwidth to
 *       transmit something the receiver could compute, and would introduce a second source of
 *       truth that can disagree with the entity it was derived from.</li>
 *   <li><b>Authored</b> — anything gameplay decides that the entity's own state cannot express
 *       ("is rolling"). The server owns these and they replicate.</li>
 * </ul>
 *
 * <p>A blueprint variable is fed by whichever kind carries its name; the blueprint cannot tell
 * them apart, which is what keeps "simple case" and "custom case" from becoming two code paths.
 *
 * <p>Pure data — no Minecraft types, so this stays testable and side-agnostic.
 */
public final class AnimContext {

    /**
     * The values a host can derive from an entity without anyone authoring anything.
     *
     * <p>Names are the contract: a blueprint variable called {@code Speed} is fed by
     * {@link #SPEED} unless something authored writes over it.
     */
    public static final String SPEED = "Speed";
    public static final String SPEED_FORWARD = "SpeedForward";
    public static final String SPEED_RIGHT = "SpeedRight";
    /** Movement direction relative to facing, in degrees, [-180, 180]. */
    public static final String DIRECTION = "Direction";
    public static final String VERTICAL_SPEED = "VerticalSpeed";
    public static final String GROUNDED = "Grounded";
    public static final String IN_WATER = "InWater";
    public static final String FALLING = "Falling";

    private final Map<String, Float> floats = new HashMap<>();
    private final Map<String, Boolean> bools = new HashMap<>();
    private final Map<String, Integer> ints = new HashMap<>();
    /** Fired once and consumed on the next apply — a trigger is an event, not a state. */

    // ---- writing

    public AnimContext setFloat(String name, float value) {
        floats.put(name, value);
        return this;
    }

    public AnimContext setBool(String name, boolean value) {
        bools.put(name, value);
        return this;
    }

    public AnimContext setInt(String name, int value) {
        ints.put(name, value);
        return this;
    }

    // ---- reading (hosts derive from these, tests assert on them)

    public float getFloat(String name, float fallback) {
        Float value = floats.get(name);
        return value == null ? fallback : value;
    }

    public boolean getBool(String name, boolean fallback) {
        Boolean value = bools.get(name);
        return value == null ? fallback : value;
    }

    public int getInt(String name, int fallback) {
        Integer value = ints.get(name);
        return value == null ? fallback : value;
    }

    public boolean isEmpty() {
        return floats.isEmpty() && bools.isEmpty() && ints.isEmpty();
    }

    public void clear() {
        floats.clear();
        bools.clear();
        ints.clear();
    }

    /**
     * Copies the authored (non-derived) values out of {@code other} into this context.
     *
     * <p>Used on the receiving end of replication: derived values are recomputed locally each
     * frame, so only what actually travelled gets merged in.
     */
    public void mergeAuthored(AnimContext other) {
        floats.putAll(other.floats);
        bools.putAll(other.bools);
        ints.putAll(other.ints);
    }

    // ---- applying

    /**
     * Writes every value whose name matches a parameter of {@code instance}.
     *
     * <p>Names that no parameter answers to are ignored rather than reported: a context is shared
     * by every blueprint watching an entity, and a blueprint is entitled to care about only some
     * of what the host offers.
     *
     * @return how many parameters were written
     */
    public int applyTo(ParameterSink instance) {
        int written = 0;
        for (var entry : floats.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setFloat(index, entry.getValue());
                written++;
            }
        }
        for (var entry : bools.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setBool(index, entry.getValue());
                written++;
            }
        }
        for (var entry : ints.entrySet()) {
            int index = instance.paramIndex(entry.getKey());
            if (index >= 0) {
                instance.setInt(index, entry.getValue());
                written++;
            }
        }
        return written;
    }

    /**
     * What {@link #applyTo} needs of a graph instance.
     *
     * <p>An interface rather than {@code AnimGraphInstance} directly so this class stays free of
     * the animation graph — and so tests can assert on writes without compiling a graph.
     */
    public interface ParameterSink {
        int paramIndex(String name);

        void setFloat(int index, float value);

        void setBool(int index, boolean value);

        void setInt(int index, int value);
    }
}

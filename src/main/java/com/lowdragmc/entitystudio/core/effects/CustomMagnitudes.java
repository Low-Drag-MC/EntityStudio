package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>The numbers no table can express</b> — Unreal's {@code UGameplayModMagnitudeCalculation}
 * ("MMC"), as a registry of named calculations.
 *
 * <p>Distance falloff, a combo counter, the weather, how many allies are nearby: things that depend
 * on the world rather than on two attributes and a coefficient. Unreal makes each one a
 * {@code UClass} an author picks; ours is a name, so an add-on can register one and an asset that
 * names a calculation nobody installed keeps its data and goes quiet — the rule
 * {@code ChannelName} set for this project.
 *
 * <p>⚠️ <b>Java only for now, and that is the honest state.</b> doc 33 §4.3 has these as either a
 * script graph or a Java class; the graph half is the same machinery an <i>execution</i> needs
 * ("compute something from a spec and hand back numbers"), and doc 33 §6.1b puts executions in M3.
 * Building half of that machinery here would mean building it twice.
 */
public final class CustomMagnitudes {

    /** What a registered calculation is handed and what it must answer. */
    @FunctionalInterface
    public interface Calculation {
        /**
         * @param level  the spec's level
         * @param source the applier's attributes, or null when there is no applier
         * @param target the receiver's attributes
         * @param caller what the caller set by name, or null
         */
        float compute(int level, @Nullable AttributeContainer source, @Nullable AttributeContainer target,
                      @Nullable Map<String, Float> caller);
    }

    private static final Map<String, Calculation> REGISTERED = new ConcurrentHashMap<>();

    private CustomMagnitudes() {
    }

    /** Registers a calculation, replacing any earlier one of the same name. */
    public static void define(String id, Calculation calculation) {
        if (id != null && !id.isEmpty() && calculation != null) {
            REGISTERED.put(id.toLowerCase(Locale.ROOT), calculation);
        }
    }

    public static boolean has(String id) {
        return id != null && REGISTERED.containsKey(id.toLowerCase(Locale.ROOT));
    }

    /** Every registered id, for the picker an author chooses one from. */
    public static java.util.List<String> all() {
        java.util.List<String> ids = new java.util.ArrayList<>(REGISTERED.keySet());
        ids.sort(String::compareTo);
        return ids;
    }

    /**
     * Runs one.
     *
     * <p>⚠️ A name nobody registered answers <b>0</b> and says so once, rather than throwing. An
     * asset that names a calculation from a mod which is not installed should go quiet, not take the
     * world down — and a zero is visible in a way an exception in a tick is not.
     */
    public static float compute(String id, int level, @Nullable AttributeContainer source,
                                @Nullable AttributeContainer target, @Nullable Map<String, Float> caller) {
        Calculation calculation = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        if (calculation == null) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("custom-magnitude-" + id,
                    "[es] no magnitude calculation called '%s' is registered; using 0", id);
            return 0f;
        }
        return calculation.compute(level, source, target, caller);
    }

    /** Forgets everything — for a test that registers its own. */
    public static void resetForTests() {
        REGISTERED.clear();
    }
}

package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * The numbers no table can express — Unreal's {@code UGameplayModMagnitudeCalculation} ("MMC"), as a registry of named
 * calculations: distance falloff, a combo counter, how many allies are nearby. A name rather than Unreal's
 * {@code UClass}, so an add-on can register one and an asset naming a calculation nobody installed keeps its data and
 * goes quiet.
 *
 * <p>Java only for now: doc 33 §4.3 also allows a script graph.
 */
public final class CustomMagnitudes {

    /** What a registered calculation is handed and what it must answer. */
    @FunctionalInterface
    public interface Calculation {
        /**
         * @param level  the spec's level
         * @param source the applier's attributes, or null when there is no applier
         * @param target the receiver's attributes
         * @param caller what the caller set, or null
         */
        float compute(
                int level,
                @Nullable AttributeContainer source,
                @Nullable AttributeContainer target,
                @Nullable SetByCallerMagnitudes caller);

        /**
         * The parameters it reads out of {@code caller} — ours (doc 71), as {@link Executions.Execution#parameters}:
         * nothing can read them out of its code. None by default.
         */
        default List<EffectParameter> parameters() {
            return List.of();
        }
    }

    private static final Map<String, Calculation> REGISTERED = new ConcurrentHashMap<>();

    /** The parameters the calculation registered under {@code id} declares; none for a name nobody registered. */
    public static List<EffectParameter> parametersOf(String id) {
        Calculation calculation = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        return calculation == null ? List.of() : calculation.parameters();
    }

    private CustomMagnitudes() {}

    /** Registers a calculation, replacing any earlier one of the same name. */
    public static void register(String id, Calculation calculation) {
        if (id != null && !id.isEmpty() && calculation != null) {
            REGISTERED.put(id.toLowerCase(Locale.ROOT), calculation);
        }
    }

    public static boolean has(String id) {
        return id != null && REGISTERED.containsKey(id.toLowerCase(Locale.ROOT));
    }

    /** Every registered id, for the picker an author chooses one from. */
    public static List<String> all() {
        List<String> ids = new ArrayList<>(REGISTERED.keySet());
        ids.sort(String::compareTo);
        return ids;
    }

    /**
     * Runs one. A name nobody registered answers 0 and says so once, rather than throwing: an asset naming a
     * calculation from a mod that is not installed goes quiet.
     */
    public static float compute(
            String id,
            int level,
            @Nullable AttributeContainer source,
            @Nullable AttributeContainer target,
            @Nullable SetByCallerMagnitudes caller) {
        Calculation calculation = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        if (calculation == null) {
            WarnOnce.warn(
                    "custom-magnitude-" + id, "[es] no magnitude calculation called '%s' is registered; using 0", id);
            return 0f;
        }
        return calculation.compute(level, source, target, caller);
    }
}

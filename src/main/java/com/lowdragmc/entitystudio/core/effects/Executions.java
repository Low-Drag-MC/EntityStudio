package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>The calculations an effect can run</b> — Unreal's {@code UGameplayEffectExecutionCalculation},
 * as a registry of named calculations.
 *
 * <p>The same shape {@link CustomMagnitudes} uses, and deliberately so: Unreal makes each one a
 * {@code UClass} an author picks, ours is a <b>name</b>, so an add-on can register one and an asset
 * naming a calculation nobody installed keeps its data and goes quiet rather than failing to load.
 *
 * <p>⚠️ <b>Executions only run on the authority</b>, as in Unreal ({@code GameplayPrediction.h:39}).
 * Nothing here enforces that — the effect engine above it does — but an execution that reached for
 * the world would be reaching for a world only one side has.
 */
public final class Executions {

    /** What a registered calculation is handed and what it must do. */
    @FunctionalInterface
    public interface Execution {
        /**
         * @param context everything it may read — see {@link ExecutionContext}
         * @param output  everything it may ask for; it must not change anything itself
         */
        void run(ExecutionContext context, ExecutionOutput output);
    }

    private static final Map<String, Execution> REGISTERED = new ConcurrentHashMap<>();

    static {
        installBuiltIns();
    }

    private Executions() {
    }

    /** Registers a calculation, replacing any earlier one of the same name. */
    public static void define(String id, Execution execution) {
        if (id != null && !id.isEmpty() && execution != null) {
            REGISTERED.put(id.toLowerCase(Locale.ROOT), execution);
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
     * Runs one.
     *
     * <p>⚠️ A name nobody registered <b>does nothing and says so once</b>, rather than throwing —
     * the {@link CustomMagnitudes} rule, for the same reason: an asset naming a calculation from a
     * mod that is not installed should go quiet, not take the world down.
     *
     * @return whether a calculation actually ran. The caller needs this to tell "the execution said
     *         no conditional effects" apart from "there was no execution", which Unreal decides the
     *         same way ({@code GameplayEffect.cpp:3275})
     */
    public static boolean run(String id, ExecutionContext context, ExecutionOutput output) {
        return run(id, context, output, null);
    }

    /**
     * The same, looking in {@code authored} when nothing is registered under the name.
     *
     * <p>⚠️ Registry first, asset second, and that order is the one a name clash has to resolve the
     * safe way round: a built-in formula the engine itself names ({@code es:damage_execution}) must
     * not be replaceable by dropping a file with the same reference into a pack.
     *
     * @param authored where an {@code es_calculation} asset is looked up — the <b>applier's</b>
     *                 library, see {@code EffectSpec#calculations}
     */
    public static boolean run(String id, ExecutionContext context, ExecutionOutput output,
                              @Nullable java.util.function.Function<String, Execution> authored) {
        Execution execution = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        if (execution == null && authored != null && id != null) {
            execution = authored.apply(id);
        }
        if (execution == null) {
            WarnOnce.warn("execution-" + id,
                    "[es] nothing called '%s' is registered or in the library; the effect ran "
                            + "without it", id);
            return false;
        }
        execution.run(context, output);
        return true;
    }

    /**
     * Forgets everything an add-on or a test registered, and puts the built-ins back.
     *
     * <p>⚠️⚠️ <b>Puts them back</b>, unlike {@link CustomMagnitudes#resetForTests} which has none to
     * put back. A reset that left the registry empty would take {@code es:damage_execution} away
     * from every test that ran after it, and the symptom — damage silently becoming zero — looks
     * exactly like a broken formula.
     */
    public static void resetForTests() {
        REGISTERED.clear();
        installBuiltIns();
    }

    private static void installBuiltIns() {
        define(DamageExecution.ID, new DamageExecution());
        define(VanillaArmorExecution.ID, new VanillaArmorExecution());
        define(IncomingDamageExecution.ID, new IncomingDamageExecution());
        define(IncomingHealingExecution.ID, new IncomingHealingExecution());
    }
}

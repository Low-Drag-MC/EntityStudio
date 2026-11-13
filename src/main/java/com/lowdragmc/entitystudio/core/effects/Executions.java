package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * The calculations an effect can run — Unreal's {@code UGameplayEffectExecutionCalculation}, as a registry of named
 * calculations, the same shape as {@link CustomMagnitudes}: an add-on can register one, and an asset naming a
 * calculation nobody installed keeps its data and goes quiet rather than failing to load.
 *
 * <p>Executions only run on the authority, as in Unreal ({@code GameplayPrediction.h}: "Executions do not currently
 * predict") — enforced by the effect engine above this, not here.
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

    private Executions() {}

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
     * Runs one — registered under the name, or else in {@code authored}.
     *
     * <p>A name nobody registered does nothing and says so once, rather than throwing — the {@link CustomMagnitudes}
     * rule. Registry first, asset second: a built-in formula the engine itself names ({@code es:damage_execution})
     * must not be replaceable by dropping a file with the same reference into a pack.
     *
     * @param authored where an {@code es_calculation} asset is looked up — the applier's library, see
     *                 {@code EffectSpec#calculations}
     * @return whether a calculation actually ran, to tell "the execution said no conditional effects" from "there was
     *         no execution", as Unreal's {@code ExecuteActiveEffectsFrom} does
     */
    public static boolean run(
            String id,
            ExecutionContext context,
            ExecutionOutput output,
            @Nullable Function<String, Execution> authored) {
        Execution execution = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));
        if (execution == null && authored != null && id != null) {
            execution = authored.apply(id);
        }
        if (execution == null) {
            WarnOnce.warn(
                    "execution-" + id,
                    "[es] nothing called '%s' is registered or in the library; the effect ran " + "without it",
                    id);
            return false;
        }
        execution.run(context, output);
        return true;
    }

    /**
     * Forgets everything an add-on or a test registered, and puts the built-ins back — an empty registry would silently
     * zero the damage of every test after it.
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

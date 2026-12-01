package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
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

        /**
         * The parameters it reads — ours (es-builtin-res sheet): what an attack window lists for an effect that
         * runs it, and what its
         * entry in the resource panel says. A drawn calculation's are found by reading its graph; a Java one says them
         * here, since nothing can read them out of its code. None by default.
         */
        default List<EffectParameter> parameters() {
            return List.of();
        }

        /**
         * The temporary names it reads ({@link ExecutionContext#transientValue}) — a drawn calculation's Valid
         * Transient Aggregator Identifiers: what an effect's scoped modifier may set for it. A Java one says them here,
         * as it says its parameters. None by default.
         */
        default List<String> transientNames() {
            return List.of();
        }
    }

    /** The temporary names the calculation registered under {@code id} reads; none for a name nobody registered. */
    public static List<String> transientNamesOf(String id) {
        Execution execution = registered(id);
        return execution == null ? List.of() : execution.transientNames();
    }

    private static final Map<String, Execution> REGISTERED = new ConcurrentHashMap<>();

    /** The parameters the calculation registered under {@code id} declares; none for a name nobody registered. */
    public static List<EffectParameter> parametersOf(String id) {
        Execution execution = registered(id);
        return execution == null ? List.of() : execution.parameters();
    }

    /** The calculation registered under {@code id} — the bare id or the resource panel's spelling of it — or null. */
    @Nullable
    public static Execution registered(@Nullable String id) {
        return id == null ? null : REGISTERED.get(RegistryRefs.bareId(id).toLowerCase(Locale.ROOT));
    }

    static {
        installBuiltIns();
    }

    private Executions() {}

    /** Registers a calculation, replacing any earlier one of the same name. */
    public static void register(String id, Execution execution) {
        if (id != null && !id.isEmpty() && execution != null) {
            REGISTERED.put(id.toLowerCase(Locale.ROOT), execution);
        }
    }

    public static boolean has(String id) {
        return registered(id) != null;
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
        Execution execution = registered(id);
        if (execution == null && authored != null && id != null) {
            execution = authored.apply(id);
        }
        if (execution == null) {
            WarnOnce.warn(
                    "execution-" + id,
                    "nothing called '%s' is registered or in the library; the effect ran " + "without it",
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
        register(DamageExecution.ID, new DamageExecution());
        register(VanillaArmorExecution.ID, new VanillaArmorExecution());
        register(IncomingDamageExecution.ID, new IncomingDamageExecution());
        register(IncomingHealingExecution.ID, new IncomingHealingExecution());
    }
}

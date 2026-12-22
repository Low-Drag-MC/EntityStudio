package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * An {@code es_calculation} asset as an execution the effect engine can run — the bridge between
 * {@link EsCalculationGraph} and {@link Executions.Execution}. To the engine it is no different from
 * a formula written in Java.
 */
public final class CalculationExecution implements Executions.Execution {

    private final String ref;
    /**
     * Kept so that an edit is noticed: a library hands back the same payload instance for the same reference until
     * the file changes (the {@code AssetSource} contract), so a different instance means the runner has to be
     * rebuilt. The cache compares this whole payload, not the graph inside it.
     */
    private final CompoundTag payload;
    /** The class defaults beside the graph — see {@link CalculationSettings}. */
    private final CalculationSettings settings;

    /**
     * One runner, reused, and a flag saying it is busy. Building one deserialises the whole graph and a calculation
     * runs on every hit, so it is not built per run; but KilaGraph's executor is not re-entrant and executions nest (a
     * conditional effect applied inside a hit may run the same calculation). So the runner is lent out, and a nested
     * run while it is lent builds a throwaway.
     */
    @Nullable
    private EsScriptRunner runner;

    private boolean busy;

    private CalculationExecution(String ref, CompoundTag payload, CalculationSettings settings) {
        this.ref = ref;
        this.payload = payload;
        this.settings = settings;
    }

    /** @return null when the asset holds no payload this build can read */
    @Nullable
    public static CalculationExecution of(String ref, @Nullable CompoundTag payload, CalculationSettings settings) {
        return payload == null
                ? null
                : new CalculationExecution(ref, payload, settings == null ? CalculationSettings.NONE : settings);
    }

    /**
     * The formulas a library holds, by reference; null for one it has not. Each is kept until its asset is saved again,
     * so a hit does not deserialise the whole graph.
     */
    public static Function<String, Executions.Execution> in(Supplier<ESAssets> library) {
        Map<String, CalculationExecution> kept = new HashMap<>(0);
        return ref -> {
            CompoundTag payload = library.get().get(ESAssetKinds.CALCULATION, ref);
            if (payload == null) {
                return null;
            }
            CalculationExecution known = kept.get(ref);
            if (known == null || known.payload != payload) {
                // a document: the graph and the class defaults beside it (doc 33 §24)
                known = of(ref, payload, CalculationCodec.readSettings(payload.getCompound("settings")));
                kept.put(ref, known);
            }
            return known;
        };
    }

    /** What this formula declares about itself — read by {@code ExecutionContext}. */
    public CalculationSettings settings() {
        return settings;
    }

    @Override
    public void run(ExecutionContext context, ExecutionOutput output) {
        boolean nested = busy;
        EsScriptRunner active = nested ? build() : lend();
        if (active == null) {
            return;
        }
        try {
            List<NodeModel> entries = active.graph().entriesOf(EsCalculationNodes.OnCalculate.class);
            if (entries.isEmpty()) {
                // warned: writing nothing is indistinguishable from "the formula decided zero" above here
                WarnOnce.warn(
                        "calculation-no-entry-" + ref,
                        "the calculation '%s' has no Event Calculate, so it answers nothing "
                                + "and every effect that names it deals no damage",
                        ref);
                return;
            }
            // the context knows what this formula declared (which attributes it may read, whether
            // passed-in tags reach it) — Unreal's two class defaults, enforced inside the capture
            active.execute(
                    ScriptContext.standalone(new EsCalculationNodes.Run(context.declaring(settings), output), 0f),
                    entries);
        } finally {
            if (!nested) {
                busy = false;
            }
        }
    }

    @Nullable
    private EsScriptRunner lend() {
        EsScriptRunner existing = runner;
        if (existing == null) {
            existing = build();
            runner = existing;
        }
        if (existing != null) {
            busy = true;
        }
        return existing;
    }

    @Nullable
    private EsScriptRunner build() {
        // the graph inside the payload; the class defaults sit beside it
        EsScriptRunner built = EsScriptRunner.of(CalculationCodec.graphOf(payload), EsCalculationGraph::new);
        if (built == null) {
            WarnOnce.warn(
                    "calculation-unreadable-" + ref,
                    "the calculation '%s' could not be read as a graph — every effect that "
                            + "names it deals no damage",
                    ref);
        }
        return built;
    }
}

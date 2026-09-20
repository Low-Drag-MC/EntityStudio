package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>An {@code es_calculation} asset, as an execution the effect engine can run</b> — the bridge
 * between {@link EsCalculationGraph} and {@link Executions.Execution}.
 *
 * <p>From the engine's side there is no difference between this and the two formulas that ship in
 * Java: both are handed an {@link ExecutionContext} and an {@link ExecutionOutput} and both return
 * having written some modifiers. That is what makes an authored formula a first-class one rather
 * than a special case with an asterisk.
 */
public final class CalculationExecution implements Executions.Execution {

    private final String ref;
    /**
     * ⚠️ Kept so that an edit is noticed. A resolver hands back the <b>same instance</b> for the
     * same reference until the file changes (the {@code PrefabAssets.Resolver} contract), so a
     * different instance means somebody saved, and the runner has to be rebuilt.
     *
     * <p>⚠️⚠️ This is the whole <b>payload</b>, not the graph inside it — identity is what the cache
     * compares, and the nested graph is a fresh object on every {@code getCompound}.
     */
    private final CompoundTag payload;
    /** The class defaults beside the graph — see {@link CalculationSettings}. */
    private final CalculationSettings settings;

    /**
     * ⚠️⚠️⚠️ <b>One runner, reused, and a flag saying it is busy.</b> Two things pull in opposite
     * directions here:
     *
     * <ul>
     *   <li>Building one deserialises the whole graph, and a calculation runs <b>on every hit</b> —
     *       the one time this project decoded assets per use it cost eleven seconds of stall, so
     *       per-run construction is not on the table.</li>
     *   <li>KilaGraph's executor is <b>not re-entrant</b>, and executions do nest: a conditional
     *       effect brought along by one hit is applied inside that hit, and it may have a
     *       calculation of its own — the same one, if an author reused it.</li>
     * </ul>
     *
     * <p>⇒ Keep one and lend it out; if it is already lent, the nested run builds a throwaway. The
     * common path allocates nothing and the rare path is correct, which is the right way round.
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
    public static CalculationExecution of(String ref, @Nullable CompoundTag payload,
                                          CalculationSettings settings) {
        return payload == null ? null
                : new CalculationExecution(ref, payload,
                        settings == null ? CalculationSettings.NONE : settings);
    }

    /** Whether this is still the asset's current contents — see {@link #payload}. */
    public boolean isFor(CompoundTag current) {
        return payload == current;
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
                // ⚠️ Said, and loudly. A calculation with no entry writes nothing, and "nothing was
                // written" is indistinguishable from "the formula decided zero" at every layer above
                // this one — which is how a hit that does nothing becomes a balance discussion.
                WarnOnce.warn("calculation-no-entry-" + ref,
                        "[es] the calculation '%s' has no Event Calculate, so it answers nothing "
                                + "and every effect that names it deals no damage", ref);
                return;
            }
            // ⚠️⚠️ The formula runs against a context that knows what this formula DECLARED —
            // which attributes it may read, and whether the effect's passed-in tags reach it at
            // all. Unreal's two class defaults, honoured where they are honoured there: inside the
            // capture, not as a check somebody has to remember to write in the graph.
            active.execute(ScriptContext.standalone(
                    new EsCalculationNodes.Run(context.declaring(settings), output), 0f), entries);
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
        // ⚠️ The graph INSIDE the payload — and `graphOf` also reads a file written before the
        // payload had a second half, so an older calculation is not read as an empty graph.
        EsScriptRunner built = EsScriptRunner.of(
                com.lowdragmc.entitystudio.runtime.asset.CalculationCodec.graphOf(payload),
                EsCalculationGraph::new);
        if (built == null) {
            WarnOnce.warn("calculation-unreadable-" + ref,
                    "[es] the calculation '%s' could not be read as a graph — every effect that "
                            + "names it deals no damage", ref);
        }
        return built;
    }
}

package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.warp.ConditionContext;
import com.lowdragmc.entitystudio.core.warp.ConditionEvaluator;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionProcessor;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.script.EsMotionWarpingNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The scripts on an entity, as what the warp asks of user code</b>: a window's begin, update and
 * end ({@link MotionWarping.Listener}, Unreal's {@code OnWarpBegin/Update/End} on the notify), a
 * script root motion window's rewrite ({@link RootMotionProcessor}, {@code BP_ProcessRootMotion}),
 * and a script switch-off condition's answer ({@link ConditionEvaluator}, {@code BP_Check}).
 *
 * <p>Every script component on every mount of the entity is asked, so a weapon prefab's script may
 * answer for the body it is on. Found per call rather than cached: these run a handful of times per
 * attack, and a tree's shape may change between them.
 *
 * <p>{@link #muted}: a replay re-runs ticks the scripts already heard about, and hearing "warp
 * began" a second time for the same window would be a lie. The mover mutes this for the length of
 * a replay, as no notify fires during one.
 *
 * <h2>⚠️⚠️⚠️ The three window events are queued, not run where they are raised</h2>
 *
 * <p>They are raised from inside {@code MontageRootMotionMove.generateMove}, which the solver calls
 * from an <b>indexed loop over the mover's layered moves</b>
 * ({@code LayeredMoveGroup.generate}). A script handling {@code On Warp Begin} is ordinary user
 * code: {@code Play Montage} in it reaches {@code MontagePlayer.play}, which dispatches
 * {@code onMontageStarted} synchronously, which cancels and queues layered moves — removing and
 * adding entries in the very list being walked by index. The visible result is a move skipped for a
 * tick (a knockback that loses a tick of its shove) while the move that was just cancelled still
 * mixes its travel into the same tick.
 *
 * <p>So a raised event lands in {@link #pending} and the mover {@link #drain}s it after the whole
 * tick has been solved. {@link RootMotionProcessor} and {@link ConditionEvaluator} are <b>not</b>
 * queued and must not be: they are questions whose answers the solve needs in the same breath, and
 * they are part of the simulation, so a replay runs them too.
 */
public final class TreeWarpScripts implements MotionWarping.Listener, RootMotionProcessor, ConditionEvaluator {

    private final Entity host;
    private final List<ScriptComponent> scratch = new ArrayList<>(2);
    /** Raised during the solve, run after it — see the class note. Kinds and windows, paired by index. */
    private final List<EsMotionWarpingNodes.WarpEventKind> pendingKinds = new ArrayList<>(2);
    private final List<WarpWindow> pendingWindows = new ArrayList<>(2);
    /** True for the length of a replay: the events already happened. */
    public boolean muted;

    public TreeWarpScripts(Entity host) {
        this.host = host;
    }

    /**
     * Runs the window events this tick's solve raised, in the order it raised them.
     *
     * <p>Called by the mover once the backend has finished — after a replay, once, not once per
     * replayed tick. Nothing is queued while {@link #muted}, so a replay contributes nothing here.
     *
     * <p>⚠️ The queue is taken and cleared <b>before</b> anything runs: a handler that plays a
     * montage can raise the next window's begin, and appending to a list being walked is the shape
     * of bug this whole arrangement exists to avoid.
     */
    public void drain() {
        if (pendingKinds.isEmpty()) {
            return;
        }
        var kinds = List.copyOf(pendingKinds);
        var windows = List.copyOf(pendingWindows);
        pendingKinds.clear();
        pendingWindows.clear();
        for (int i = 0; i < kinds.size(); i++) {
            for (ScriptComponent script : scripts()) {
                script.fireWarp(kinds.get(i), windows.get(i));
            }
        }
    }

    private void raise(EsMotionWarpingNodes.WarpEventKind kind, WarpWindow window) {
        if (!muted) {
            pendingKinds.add(kind);
            pendingWindows.add(window);
        }
    }

    private List<ScriptComponent> scripts() {
        scratch.clear();
        ESEntityRuntime runtime = ESEntityRuntime.of(host);
        if (runtime != null) {
            runtime.findAll(ScriptComponent.class, scratch);
        }
        return scratch;
    }

    @Override
    public void onWarpBegin(WarpWindow window) {
        raise(EsMotionWarpingNodes.WarpEventKind.BEGIN, window);
    }

    @Override
    public void onWarpUpdate(WarpWindow window) {
        raise(EsMotionWarpingNodes.WarpEventKind.UPDATE, window);
    }

    @Override
    public void onWarpEnd(WarpWindow window) {
        raise(EsMotionWarpingNodes.WarpEventKind.END, window);
    }

    /** The first script that has an entry for the event answers; the rewrite is part of the simulation, so a replay runs it too. */
    @Override
    public boolean process(String event, WarpContext ctx, float[] delta) {
        for (ScriptComponent script : scripts()) {
            if (script.processRootMotion(event, ctx, delta)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean check(String event, ConditionContext ctx) {
        for (ScriptComponent script : scripts()) {
            if (script.checkWarpCondition(event, ctx)) {
                return true;
            }
        }
        return false;
    }
}

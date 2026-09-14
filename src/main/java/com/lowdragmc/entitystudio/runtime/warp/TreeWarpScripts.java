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
 */
public final class TreeWarpScripts implements MotionWarping.Listener, RootMotionProcessor, ConditionEvaluator {

    private final Entity host;
    private final List<ScriptComponent> scratch = new ArrayList<>(2);
    /** True for the length of a replay: the events already happened. */
    public boolean muted;

    public TreeWarpScripts(Entity host) {
        this.host = host;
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
        if (!muted) {
            for (ScriptComponent script : scripts()) {
                script.fireWarp(EsMotionWarpingNodes.WarpEventKind.BEGIN, window);
            }
        }
    }

    @Override
    public void onWarpUpdate(WarpWindow window) {
        if (!muted) {
            for (ScriptComponent script : scripts()) {
                script.fireWarp(EsMotionWarpingNodes.WarpEventKind.UPDATE, window);
            }
        }
    }

    @Override
    public void onWarpEnd(WarpWindow window) {
        if (!muted) {
            for (ScriptComponent script : scripts()) {
                script.fireWarp(EsMotionWarpingNodes.WarpEventKind.END, window);
            }
        }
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

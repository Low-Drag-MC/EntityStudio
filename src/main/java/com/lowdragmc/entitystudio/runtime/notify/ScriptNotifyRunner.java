package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The part of a script notify that runs the script — shared by {@link ScriptNotify} and
 * {@link ScriptNotifyState}, one per notify instance.
 *
 * <p><b>One runner per notify per side, like Unreal's const notify object per class.</b> The notify
 * lives on the asset, so every entity playing it shares the runner — and its graph keeps no memory
 * per entity. Two sides, because a single-player world is one process holding a client and an
 * integrated server, each delivering notifies on its own thread, and an executor is not
 * thread-safe.
 *
 * <p>⚠️ <b>Let go with the world, not with the asset.</b> The notify lives on the asset, and a client's
 * library lives as long as the game does; the runner keeps what a script keeps between runs — its
 * variables, what a node remembers, what a member node last handed back or was aimed at — so it would
 * keep the last entity it ran for, and that world, after the client left it. The client's are dropped
 * when it does ({@link #releaseClientSide}), and made again by the next world's first notify. The
 * server's go with the server's library, which is made anew when the server stops.
 */
public final class ScriptNotifyRunner {

    /** Every notify's runner, weakly: a notify goes with its asset. */
    private static final Set<ScriptNotifyRunner> LIVE =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    ScriptNotifyRunner() {
        LIVE.add(this);
    }

    /**
     * Drops every notify's client-side runner — the client left its world. On the client's thread, which is
     * the one its notifies are delivered on.
     */
    public static void releaseClientSide() {
        List<ScriptNotifyRunner> all;
        synchronized (LIVE) {
            all = new ArrayList<>(LIVE);
        }
        for (ScriptNotifyRunner notify : all) {
            notify.client.release();
        }
    }

    /** The runner and its entries for one side. */
    private static final class Side {
        @Nullable
        CompoundTag tag;
        @Nullable
        EsScriptRunner runner;
        List<NodeModel> point = List.of();
        List<NodeModel> begin = List.of();
        List<NodeModel> tick = List.of();
        List<NodeModel> end = List.of();
        /** Whether {@link #tag} has been given to the runner factory — a graph that failed to load stays tried. */
        boolean attempted;

        /**
         * Re-resolves when the library hands out another tag — which is how a saved-over asset
         * shows. ⚠️ A tag that produced no runner is not retried: the factory logs the failure with
         * its stack trace, and a broken graph on a state notify would otherwise be re-parsed and
         * re-logged on every frame the window is open.
         */
        void follow(@Nullable CompoundTag current) {
            if (current == tag && attempted) {
                return;
            }
            tag = current;
            attempted = true;
            runner = EsScriptRunner.of(current);
            EsScriptGraph graph = runner == null ? null : runner.graph();
            point = graph == null ? List.of() : graph.notifyEntries(NotifyPhase.POINT);
            begin = graph == null ? List.of() : graph.notifyEntries(NotifyPhase.BEGIN);
            tick = graph == null ? List.of() : graph.notifyEntries(NotifyPhase.TICK);
            end = graph == null ? List.of() : graph.notifyEntries(NotifyPhase.END);
        }

        /** Drops the runner and everything it kept; the next notify builds one afresh. */
        void release() {
            tag = null;
            attempted = false;
            runner = null;
            point = List.of();
            begin = List.of();
            tick = List.of();
            end = List.of();
        }

        List<NodeModel> entries(NotifyPhase phase) {
            return switch (phase) {
                case POINT -> point;
                case BEGIN -> begin;
                case TICK -> tick;
                case END -> end;
            };
        }
    }

    private final Side client = new Side();
    private final Side server = new Side();

    /** This notify's runner on one side, or null before anything fired there. For tests. */
    @Nullable
    EsScriptRunner runner(boolean clientSide) {
        return (clientSide ? client : server).runner;
    }

    /**
     * Resolves the script through the animated object's tree and runs the entries for this phase
     * whose filter accepts the notify's name.
     *
     * <p>The host is the animated {@link ESObject}; its tree is what knows which library to ask and
     * which side this is. A context with no object behind it — a hand-driven instance in a test —
     * resolves nothing and runs nothing, which is the honest answer rather than a guess at a library.
     */
    void run(NotifyContext ctx, AssetRef script) {
        ESObject owner = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null || script.isEmpty()) {
            return;
        }
        // a preview, in no level, is a client; any tree in a level is on the side its level is
        Level level = tree.level();
        boolean clientSide = level == null || level.isClientSide();
        Side side = clientSide ? client : server;
        side.follow(tree.assets().get(ESAssetKinds.SCRIPT, script.ref()));
        EsScriptRunner runner = side.runner;
        if (runner == null) {
            return;
        }
        List<NodeModel> candidates = side.entries(ctx.phase());
        if (candidates.isEmpty()) {
            return;
        }
        List<NodeModel> live = new ArrayList<>(candidates.size());
        for (NodeModel node : candidates) {
            String filter = EsScriptGraph.notifyFilterOf(node);
            if (filter.isEmpty() || filter.equals(ctx.name())) {
                live.add(node);
            }
        }
        if (!live.isEmpty()) {
            float delta = ctx.phase() == NotifyPhase.TICK ? ctx.frameDelta() : 0f;
            runner.execute(ScriptContext.of(owner, null, delta, ctx), live);
        }
    }
}

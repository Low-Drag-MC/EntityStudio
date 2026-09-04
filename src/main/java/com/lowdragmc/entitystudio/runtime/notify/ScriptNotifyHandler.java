package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A notify whose handler is a script</b> — Unreal's Blueprint {@code UAnimNotify} /
 * {@code UAnimNotifyState} subclass (doc 24 §3.2, {@code es:script}).
 *
 * <p>The author picks a script asset on the notify in the clip editor; when the notify fires, the
 * script is entered from its {@code Anim Notify} entry (a point) or its {@code Anim Notify State
 * Begin / Tick / End} entries (a window), with the animated entity, the notify's name and its
 * arguments on the pins. Everything the script can reach from there is what any script can:
 * KilaGraph's entity, world and action libraries.
 *
 * <p><b>One runner per handler per side, like Unreal's const notify object per class.</b> The
 * handler lives on the clip, so every entity playing the clip shares the runner — and its graph
 * keeps no memory per entity. The {@code args} the author typed on the notify are this handler's
 * instance data, the way a Blueprint notify's Instanced properties are; the script is the class.
 *
 * <p><b>Runs in the clip editor's preview too</b> ({@link #shouldFireInEditor}), with no entity on
 * the pin: that is how an author sees the script react while scrubbing, and a node that needs the
 * entity answers its default there.
 *
 * <p>⚠️ <b>Exclusive with named dispatch</b>, as in Unreal: a notify with this handler never reaches
 * the Animation Blueprint's {@code On Anim Notify}.
 */
public final class ScriptNotifyHandler extends ConfiguredNotifyHandler {

    public static final String ID = "es:script";

    /** Registered by {@link RuntimeNotifyHandlers#bootstrap()}; built once the registry has the id. */
    static final NotifyHandlerType<ScriptNotifyHandler> TYPE =
            NotifyHandlers.ship(ID, ScriptNotifyHandler::new);

    @Configurable(name = "es.notify.script", tips = "es.notify.script.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    /**
     * The runner and its entries for one side. Two of these, because a single-player world is one
     * process holding a client and an integrated server, each delivering notifies on its own
     * thread, and an executor is not thread-safe. Held on the handler, which lives on the clip: one
     * runner per asset per side, as Unreal keeps one const notify object per class — and nothing
     * static to leak an entity through when a world unloads.
     */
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

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    @Override
    public NotifyHandlerType<?> type() {
        return TYPE;
    }

    @Override
    public void notify(NotifyContext ctx) {
        run(ctx);
    }

    @Override
    public void begin(NotifyContext ctx) {
        run(ctx);
    }

    @Override
    public void tick(NotifyContext ctx) {
        run(ctx);
    }

    @Override
    public void end(NotifyContext ctx) {
        run(ctx);
    }

    /** This handler's runner on one side, or null before anything fired there. For tests. */
    @Nullable
    public EsScriptRunner runner(boolean clientSide) {
        return (clientSide ? client : server).runner;
    }

    /**
     * Resolves the script through the animated object's tree and runs the entries for this phase
     * whose filter accepts the notify's name.
     *
     * <p>The host is the animated {@link ESObject} ({@code AnimGraphInstance.host},
     * {@code AnimationComponent.owner}); its tree is what knows which library to ask and which side
     * this is. A context with no object behind it — a hand-driven instance in a test — resolves
     * nothing and runs nothing, which is the honest answer rather than a guess at a library.
     */
    private void run(NotifyContext ctx) {
        ESObject owner = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null || script.isEmpty()) {
            return;
        }
        PrefabAssets.Resolver assets = tree.assets();
        Entity host = tree.host();
        boolean clientSide = host == null || host.level().isClientSide();
        Side side = clientSide ? client : server;
        side.follow(assets.script(script.ref()));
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
            float delta = ctx.phase() == NotifyPhase.TICK
                    ? ctx.frameDelta() : 0f;
            runner.execute(ScriptContext.of(owner, null, delta, ctx), live);
        }
    }

    @Override
    public NotifyHandler copy() {
        ScriptNotifyHandler copy = new ScriptNotifyHandler();
        copy.script = script;
        return copy;
    }
}

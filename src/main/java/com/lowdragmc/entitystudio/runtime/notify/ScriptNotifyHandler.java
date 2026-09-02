package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptRunners;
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
 * <p><b>Shared per asset, like Unreal's const notify object</b> — see {@link SharedScriptRunners}.
 * The {@code args} the author typed on the notify are this handler's instance data, the way a
 * Blueprint notify's Instanced properties are; the script is the class.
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
    @ESAssetRef(InspectorFields.AssetKind.SCRIPT)
    private AssetRef script = AssetRef.EMPTY;

    /** Entries of the last-seen runner, by delivery phase — indexed once per runner, not per fire. */
    @Nullable
    private EsScriptRunner indexed;
    private List<NodeModel> point = List.of();
    private List<NodeModel> begin = List.of();
    private List<NodeModel> tick = List.of();
    private List<NodeModel> end = List.of();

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
        run(ctx, point);
    }

    @Override
    public void begin(NotifyContext ctx) {
        run(ctx, begin);
    }

    @Override
    public void tick(NotifyContext ctx) {
        run(ctx, tick);
    }

    @Override
    public void end(NotifyContext ctx) {
        run(ctx, end);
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
    private void run(NotifyContext ctx, List<NodeModel> entriesForPhase) {
        ESObject owner = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = owner == null ? null : owner.tree();
        if (tree == null || script.isEmpty()) {
            return;
        }
        PrefabAssets.Resolver assets = tree.assets();
        CompoundTag tag = assets.script(script.ref());
        Entity host = tree.host();
        boolean clientSide = host == null || host.level().isClientSide();
        EsScriptRunner runner = SharedScriptRunners.get(tag, clientSide);
        if (runner == null) {
            return;
        }
        if (runner != indexed) {
            index(runner);
            entriesForPhase = switch (ctx.phase()) {
                case POINT -> point;
                case BEGIN -> begin;
                case TICK -> tick;
                case END -> end;
            };
        }
        if (entriesForPhase.isEmpty()) {
            return;
        }
        List<NodeModel> live = new ArrayList<>(entriesForPhase.size());
        for (NodeModel node : entriesForPhase) {
            String filter = EsScriptGraph.notifyFilterOf(node);
            if (filter.isEmpty() || filter.equals(ctx.name())) {
                live.add(node);
            }
        }
        if (!live.isEmpty()) {
            float delta = ctx.phase() == com.lowdragmc.entitystudio.core.notify.NotifyPhase.TICK
                    ? ctx.frameDelta() : 0f;
            runner.execute(ScriptContext.of(owner, null, delta, ctx), live);
        }
    }

    private void index(EsScriptRunner runner) {
        indexed = runner;
        EsScriptGraph graph = runner.graph();
        point = graph.notifyEntries(com.lowdragmc.entitystudio.core.notify.NotifyPhase.POINT);
        begin = graph.notifyEntries(com.lowdragmc.entitystudio.core.notify.NotifyPhase.BEGIN);
        tick = graph.notifyEntries(com.lowdragmc.entitystudio.core.notify.NotifyPhase.TICK);
        end = graph.notifyEntries(com.lowdragmc.entitystudio.core.notify.NotifyPhase.END);
    }

    @Override
    public NotifyHandler copy() {
        ScriptNotifyHandler copy = new ScriptNotifyHandler();
        copy.script = script;
        return copy;
    }
}

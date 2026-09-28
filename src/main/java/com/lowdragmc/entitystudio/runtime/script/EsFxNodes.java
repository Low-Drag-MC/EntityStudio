package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

/**
 * <b>Spawning effects and finding them again on a body</b> — Unreal's {@code Spawn System Attached}, and the
 * lookups by notify and by tag.
 *
 * <p>An FX Player component's {@code Play} / {@code Stop} and a playback's {@code Stop}, {@code Restart},
 * {@code Set Play Rate} and {@code Set Float} are the {@code FxPlayer} and {@code FxHandle} script functions
 * (doc 47). These four stay nodes because each first finds the side's {@link FxPlayback} and the target's tree —
 * a service lookup the member nodes do not do yet.
 *
 * <p>Every one of these is common code and runs on every copy of the entity, and every one of them does
 * <b>nothing on a server</b>: the side that draws installs an {@link FxPlayback} ({@link FxPlaybacks#current()}),
 * a dedicated server never does. So {@code Spawn FX} hands back null and {@code ok = false} on the authority and a
 * real instance on a client — which is what a script that runs on both should expect, and what a server that
 * wants an effect on a body asks a client for through {@code es_client_rpc}. Nothing here replicates.
 *
 * <p>An {@link FxHandle} pin is a playback, not an asset: it lives as long as its particles and is not a thing a
 * variable can save. Find one again by the component that owns it, the notify that started it, or the tag
 * {@code Spawn FX} was given.
 */
public final class EsFxNodes {

    public static final String GROUP = "es_fx";

    private EsFxNodes() {
    }

    public static void init() {
    }

    @Nullable
    private static PrefabInstance treeOf(@Nullable ESObject target) {
        return target == null ? null : target.tree();
    }

    private static Vector3f vec(ExecContext ctx, String port, Vector3f fallback) {
        Vector3f value = ctx.getInput(port, Vector3f.class, fallback);
        return value == null ? fallback : value;
    }

    // ---- spawning without a component ----

    /**
     * Plays an FX at an object of the tree, or at a bone of the body that object is animated by —
     * Unreal's {@code Spawn System Attached}. {@code tag} is how a script finds it again
     * ({@link GetTaggedFx}); the handle is what it stops or feeds.
     */
    @NodeAttribute(name = "es_fx_spawn", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SpawnFx extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** The Photon FX id, {@code namespace:path}. */
        @InputPort
        public String fx = "";
        /** What to hang it from; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        /** A bone of the body, by name; empty hangs it from the object itself. */
        @InputPort
        public String bone = "";
        @InputPort
        public Vector3f offset = new Vector3f();
        /** Euler degrees, XYZ. */
        @InputPort
        public Vector3f rotation = new Vector3f();
        @InputPort
        public Vector3f scale = new Vector3f(1f, 1f, 1f);
        /** Follows the object or bone after spawning; off leaves it where it spawned. */
        @InputPort
        public boolean attached = true;
        @InputPort
        public String tag = "";
        /** The playback; null on a server, or when the FX does not exist. */
        @OutputPort
        public FxHandle instance;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            FxPlayback playback = FxPlaybacks.current();
            ESObject target = ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Spawn FX");
            String fx = ctx.getInput("fx", String.class, "");
            FxHandle handle = null;
            if (playback != null && target != null && fx != null && !fx.isEmpty()) {
                String bone = ctx.getInput("bone", String.class, "");
                Boolean follow = ctx.getInput("attached", Boolean.class, true);
                String tag = ctx.getInput("tag", String.class, "");
                Vector3f offset = vec(ctx, "offset", new Vector3f());
                Vector3f rotation = vec(ctx, "rotation", new Vector3f());
                Vector3f scale = vec(ctx, "scale", new Vector3f(1f, 1f, 1f));
                boolean attached = follow == null || follow;
                handle = bone == null || bone.isEmpty()
                        ? playback.spawnAt(target, fx, attached, offset, rotation, scale, tag == null ? "" : tag)
                        : playback.spawnAtBone(target, bone, fx, attached, offset, rotation, scale, tag == null ? "" : tag);
            }
            ctx.setOutput("instance", handle);
            ctx.setOutput("ok", handle != null);
            ctx.flow("next");
        }
    }

    // ---- finding playbacks on a body ----

    /** The playbacks a notify with this label started on the target's body and still playing. */
    @NodeAttribute(name = "es_fx_of_notify", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetNotifyFx extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        /** The notify's label — an effect notify is labelled by its effect's name. */
        @InputPort
        public String name = "";
        @OutputPort
        public List<FxHandle> instances;
        /** The oldest of them, or null. */
        @OutputPort
        public FxHandle first;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            FxPlayback playback = FxPlaybacks.current();
            PrefabInstance tree = treeOf(ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Notify FX"));
            String name = ctx.getInput("name", String.class, "");
            List<FxHandle> found = playback == null || tree == null || name == null ? List.of()
                    : playback.ofNotify(tree, name);
            answer(ctx, found);
        }
    }

    /** The playbacks {@code Spawn FX} started under this tag on the target's body and still playing. */
    @NodeAttribute(name = "es_fx_of_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetTaggedFx extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public String tag = "";
        @OutputPort
        public List<FxHandle> instances;
        @OutputPort
        public FxHandle first;
        @OutputPort
        public int count;

        @Override
        public void evaluate(EvalContext ctx) {
            FxPlayback playback = FxPlaybacks.current();
            PrefabInstance tree = treeOf(ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Get Tagged FX"));
            String tag = ctx.getInput("tag", String.class, "");
            List<FxHandle> found = playback == null || tree == null || tag == null ? List.of()
                    : playback.ofTag(tree, tag);
            answer(ctx, found);
        }
    }

    private static void answer(EvalContext ctx, List<FxHandle> found) {
        ctx.setOutput("instances", found);
        ctx.setOutput("first", found.isEmpty() ? null : found.get(0));
        ctx.setOutput("count", found.size());
    }

    /** Stops every effect on the target's body — a notify's, a component's, a script's alike. */
    @NodeAttribute(name = "es_fx_stop_all", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class StopAllFx extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean force = false;

        @Override
        public void execute(ExecContext ctx) {
            FxPlayback playback = FxPlaybacks.current();
            PrefabInstance tree = treeOf(ScriptTargets.of(ctx, EsScriptEnv.contextOf(ctx), "Stop All FX"));
            if (playback != null && tree != null) {
                Boolean forced = ctx.getInput("force", Boolean.class, false);
                playback.stopAll(tree, forced != null && forced);
            }
            ctx.flow("next");
        }
    }
}

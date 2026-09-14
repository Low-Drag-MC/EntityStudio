package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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
 * <b>What a script says about effects</b> — Unreal's {@code Spawn System Attached},
 * {@code Activate} / {@code Deactivate} on a Niagara component, {@code Set Float Parameter}.
 *
 * <p>Every one of these is common code and runs on every copy of the entity, and every one of them
 * does <b>nothing on a server</b>: the side that draws installs an {@link FxPlayback}
 * ({@link FxPlaybacks#current()}), a dedicated server never does, and an FX Player component is an
 * {@code UnknownComponent} there rather than an {@link FxPlayer}. So {@code Spawn FX} hands back null
 * and {@code ok = false} on the authority and a real instance on a client — which is what a script
 * that runs on both should expect, and what a server that wants an effect on a body asks a client
 * for through {@code es_client_rpc}. Nothing here replicates.
 *
 * <p>An {@link FxHandle} pin is a playback, not an asset: it lives as long as its particles and is
 * not a thing a variable can save. Find one again by the component that owns it, the notify that
 * started it, or the tag {@code Spawn FX} was given.
 */
public final class EsFxNodes {

    public static final String GROUP = "es_fx";

    private EsFxNodes() {
    }

    public static void init() {
    }

    /**
     * The FX Player a node acts on — the target pin resolved to one. Null where there is none,
     * including every server, where the component is an {@code UnknownComponent} and these nodes are
     * a deliberate no-op ({@link ScriptTargets#componentIfAny}).
     *
     * <p>⚠️ There used to be a second pin here, {@code component}, because a {@code target} pin could
     * only carry an object and there was no way to hand a node one exact player. The pin takes
     * either now ({@code ESTarget}), so the second one is gone.
     *
     * <p>⚠️⚠️ Aiming it at the wrong kind of component is still <b>silent</b>, and deliberately:
     * {@code componentIfAny} is the quiet resolver because these nodes run on a server where there
     * is no FX player to find at all, and a warning there would fire once per script per world. The
     * cost is that a genuine mis-aim in the editor says nothing either — which is the trade, not an
     * oversight.
     */
    @Nullable
    private static FxPlayer playerOf(ExecContext ctx, @Nullable ScriptContext context, String node) {
        return ScriptTargets.componentIfAny(ctx, context, node, FxPlayer.class);
    }

    @Nullable
    private static PrefabInstance treeOf(@Nullable ESObject target) {
        return target == null ? null : target.tree();
    }

    private static Vector3f vec(ExecContext ctx, String port, Vector3f fallback) {
        Vector3f value = ctx.getInput(port, Vector3f.class, fallback);
        return value == null ? fallback : value;
    }

    // ---- the FX Player component ----

    /** Starts (or restarts) an FX Player — Unreal's {@code Activate (bReset)} on a Niagara component. */
    @NodeAttribute(name = "es_fx_play", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PlayFx extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or one exact FX Player on it; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        /** False where there was no FX Player to start — every server. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            FxPlayer player = playerOf(ctx, EsScriptEnv.contextOf(ctx), "Play FX");
            if (player != null) {
                player.play();
            }
            ctx.setOutput("ok", player != null);
            ctx.flow("next");
        }
    }

    /** Stops an FX Player — {@code Deactivate}; {@code force} drops what is in the air rather than draining it. */
    @NodeAttribute(name = "es_fx_stop", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class StopFx extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object, or one exact FX Player on it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @InputPort
        public boolean force = false;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            FxPlayer player = playerOf(ctx, EsScriptEnv.contextOf(ctx), "Stop FX");
            if (player != null) {
                Boolean forced = ctx.getInput("force", Boolean.class, false);
                player.stop(forced != null && forced);
            }
            ctx.setOutput("ok", player != null);
            ctx.flow("next");
        }
    }

    /** The playback an FX Player has going, or null. */
    @NodeAttribute(name = "es_fx_of_component", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetComponentFx extends AnnotatedNode {
        @InputPort
        public ESComponent component;
        @OutputPort
        public FxHandle instance;
        @OutputPort
        public boolean playing;

        @Override
        public void evaluate(EvalContext ctx) {
            ESComponent given = ctx.getInput("component", ESComponent.class, null);
            FxPlayer player = given instanceof FxPlayer found ? found : null;
            FxHandle handle = player == null ? null : player.instance();
            ctx.setOutput("instance", handle);
            ctx.setOutput("playing", player != null && player.isPlaying());
        }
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

    // ---- a playback in hand ----

    /** Stops a playback: {@code force} drops what is in the air, otherwise it drains. */
    @NodeAttribute(name = "es_fx_stop_instance", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class StopFxInstance extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public FxHandle instance;
        @InputPort
        public boolean force = false;

        @Override
        public void execute(ExecContext ctx) {
            FxHandle handle = ctx.getInput("instance", FxHandle.class, null);
            if (handle != null) {
                Boolean forced = ctx.getInput("force", Boolean.class, false);
                handle.stop(forced != null && forced);
            }
            ctx.flow("next");
        }
    }

    /** Drops what is playing and emits the FX again from its start. */
    @NodeAttribute(name = "es_fx_restart_instance", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RestartFxInstance extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public FxHandle instance;

        @Override
        public void execute(ExecContext ctx) {
            FxHandle handle = ctx.getInput("instance", FxHandle.class, null);
            if (handle != null) {
                handle.restart();
            }
            ctx.flow("next");
        }
    }

    /**
     * How fast a playback runs — 1 normal, 0.5 half speed, 0 frozen. Unreal's
     * {@code SetCustomTimeDilation} on the spawned Niagara component.
     *
     * <p>Scales the particles <b>and</b> the FX's own timeline together ({@code FXRuntime.setRate}).
     * Above 1 it costs the extra simulated time (the simulation sub-steps) and nothing else.
     */
    @NodeAttribute(name = "es_fx_set_play_rate", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetFxPlayRate extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public FxHandle instance;
        @InputPort
        public float rate = 1f;

        @Override
        public void execute(ExecContext ctx) {
            FxHandle handle = ctx.getInput("instance", FxHandle.class, null);
            Float rate = ctx.getInput("rate", Float.class, 1f);
            if (handle != null) {
                handle.setPlayRate(rate == null ? 1f : rate);
            }
            ctx.flow("next");
        }
    }

    /**
     * Writes a number into one of the FX's runtime slots — Unreal's {@code Set Float Parameter}.
     * {@code object} is an object's name in the FX editor, {@code path} the slot's key, the same
     * dotted key the FX timeline's control track uses ({@code "physics.friction"}).
     */
    @NodeAttribute(name = "es_fx_set_float", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetFxFloat extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public FxHandle instance;
        @InputPort
        public String object = "";
        @InputPort
        public String path = "";
        @InputPort
        public float value;
        /** False when there is no playback, no such object or no such slot. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            FxHandle handle = ctx.getInput("instance", FxHandle.class, null);
            String object = ctx.getInput("object", String.class, "");
            String path = ctx.getInput("path", String.class, "");
            Float value = ctx.getInput("value", Float.class, 0f);
            boolean ok = handle != null && object != null && path != null
                    && handle.set(object, path, value == null ? 0f : value);
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /** Whether a playback is still going — false for null, for one that ended, for one its engine discarded. */
    @NodeAttribute(name = "es_fx_is_alive", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsFxAlive extends AnnotatedNode {
        @InputPort
        public FxHandle instance;
        @OutputPort
        public boolean alive;

        @Override
        public void evaluate(EvalContext ctx) {
            FxHandle handle = ctx.getInput("instance", FxHandle.class, null);
            ctx.setOutput("alive", handle != null && handle.isAlive());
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

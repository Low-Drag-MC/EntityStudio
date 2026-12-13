package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.warp.ConditionContext;
import com.lowdragmc.entitystudio.core.warp.ConditionEvaluator;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionProcessor;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * What a mover's motion warping asks of user code, as events: a window's begin, update and end
 * ({@link MotionWarping.Listener}, Unreal's {@code OnWarpBegin/Update/End} on {@code UAnimNotifyState_MotionWarping}),
 * a script root motion window's rewrite ({@link RootMotionProcessor}, {@code BP_ProcessRootMotion}) and a script
 * switch-off condition's answer ({@link ConditionEvaluator}, {@code BP_Check}). One per mover, and one per animation
 * blueprint for a body no mover drives; a script on any mount of the entity hears them all.
 *
 * <p>{@link #muted}: a replay re-runs ticks the scripts already heard about, and hearing "warp began" a second
 * time for the same window would be a lie. The mover mutes this for the length of a replay, as no notify fires
 * during one.
 *
 * <p>The three window events are queued, not raised where the warping raises them. They come from inside
 * {@code MontageRootMotionMove.generateMove}, which the solver calls from an indexed loop over the mover's layered
 * moves. A handler is ordinary user code: {@code Play Montage} in it reaches {@code MontagePlayer.play}, which
 * dispatches {@code onMontageStarted} synchronously, which cancels and queues layered moves — removing and adding
 * entries in the very list being walked by index. So a raised event lands in a queue and the mover {@link #drain}s it
 * after the whole tick has been solved. The two questions are not queued and must not be: the solve needs their
 * answers in the same breath, and they are part of the simulation, so a replay asks them too.
 *
 * <p>Where two scripts both answer a question, the last answer stands. Unreal's is one object's function override, so
 * it has only ever one answer; this used to stop at the first script that had an entry at all, whether or not it
 * answered.
 *
 * <p>The two questions are entries with a sink: {@code On Root Motion} runs the graph with the tick's travel on its
 * pins and {@code Set Root Motion} — {@link RootMotionCall}'s script function — writes the answer back; {@code On Warp
 * Condition} likewise with {@code Set Warp Condition}. A graph that runs the entry and never reaches the sink leaves
 * the travel as it was, and the condition not holding. What a script does to a body's warp targets is
 * {@link MotionWarpingComponent}'s script functions (doc 47); doc 34 §3.8.
 */
public final class WarpEvents implements MotionWarping.Listener, RootMotionProcessor, ConditionEvaluator {

    // ---- what the entries carry ----

    public enum WarpEventKind {
        BEGIN,
        UPDATE,
        END
    }

    /** What {@code On Warp Begin/Update/End} carries into its run. */
    public record WarpEvent(WarpEventKind kind, WarpWindow window) {

        /** The window's target name when it has one, so an entry can be narrowed to it. */
        public String targetName() {
            return window.modifier() instanceof WarpModifier warp ? warp.warpTargetName : "";
        }
    }

    /**
     * {@code BP_ProcessRootMotion}'s call: the travel in, the answer out — {@link #ON_ROOT_MOTION}. From a script, the
     * run of an On Root Motion entry answers it ({@code BuiltInMemberTargets}).
     */
    @ScriptClass(category = "es_motion_warping")
    public static final class RootMotionCall implements ESEvent.Timed {
        public final String event;
        public final Vector3f delta;
        public final float yawDeltaDeg;
        public final float dt;
        public final Vector3f body;
        public final float bodyYaw;
        public boolean answered;
        public final Vector3f result = new Vector3f();
        public float resultYawDeg;

        public RootMotionCall(String event, WarpContext ctx, float[] delta) {
            this.event = event;
            this.delta = new Vector3f(delta[0], delta[1], delta[2]);
            this.yawDeltaDeg = ctx.yawDeltaDeg;
            this.dt = ctx.dt;
            this.body = new Vector3f((float) ctx.body.x, (float) ctx.body.y, (float) ctx.body.z);
            this.bodyYaw = ctx.bodyYaw;
            this.result.set(this.delta);
            this.resultYawDeg = ctx.yawDeltaDeg;
        }

        /** The tick's length — what a run answering it reports as its delta. */
        @Override
        public float deltaSeconds() {
            return dt;
        }

        /**
         * The answer to On Root Motion: this tick's travel and turn, replaced. The last answer stands; a run that
         * never answers leaves them as they were.
         *
         * @param travel the tick's travel, in model space and the animation's units: -Z forward, +X right, +Y up
         * @param yaw    the tick's turn, in body degrees
         * @implNote What a Java listener on {@link #ON_ROOT_MOTION} calls too.
         */
        @ScriptCallable(name = "setRootMotion")
        public void answer(Vector3f travel, float yaw) {
            result.set(travel);
            resultYawDeg = yaw;
            answered = true;
        }
    }

    /**
     * {@code BP_Check}'s call — {@link #ON_WARP_CONDITION}. From a script, the run of an On Warp Condition entry
     * answers it.
     */
    @ScriptClass(category = "es_motion_warping")
    public static final class ConditionCall {
        public final String event;
        public final ConditionContext ctx;
        public boolean answered;
        public boolean holds;

        public ConditionCall(String event, ConditionContext ctx) {
            this.event = event;
            this.ctx = ctx;
        }

        /**
         * The answer to On Warp Condition: whether the condition holds. A run that never answers means it does not.
         *
         * @param holds whether it holds
         * @implNote What Java calls too.
         */
        @ScriptCallable(name = "setWarpCondition")
        public void answer(boolean holds) {
            this.holds = holds;
            answered = true;
        }
    }

    // ---- the mover's side ----

    private final MulticastDelegate<WarpEvent> begin = new MulticastDelegate<>();
    private final MulticastDelegate<WarpEvent> update = new MulticastDelegate<>();
    private final MulticastDelegate<WarpEvent> end = new MulticastDelegate<>();
    private final MulticastDelegate<RootMotionCall> rootMotion = new MulticastDelegate<>();
    private final MulticastDelegate<ConditionCall> condition = new MulticastDelegate<>();
    /** Raised during the solve, run after it — see the class note. */
    private final List<WarpEvent> pending = new ArrayList<>(2);
    /** True for the length of a replay: the events already happened. */
    public boolean muted;

    /**
     * Tells the window events this tick's solve raised, in the order it raised them — once the backend has
     * finished, after a replay once, not once per replayed tick.
     *
     * <p>The queue is taken and cleared before anything runs: a handler that plays a montage can raise the next
     * window's begin, and appending to a list being walked is the shape of bug this exists to avoid.
     */
    public void drain() {
        if (pending.isEmpty()) {
            return;
        }
        List<WarpEvent> told = List.copyOf(pending);
        pending.clear();
        for (WarpEvent event : told) {
            (switch (event.kind()) {
                        case BEGIN -> begin;
                        case UPDATE -> update;
                        case END -> end;
                    })
                    .broadcast(event);
        }
    }

    private void raise(WarpEventKind kind, WarpWindow window) {
        if (!muted) {
            pending.add(new WarpEvent(kind, window));
        }
    }

    @Override
    public void onWarpBegin(WarpWindow window) {
        raise(WarpEventKind.BEGIN, window);
    }

    @Override
    public void onWarpUpdate(WarpWindow window) {
        raise(WarpEventKind.UPDATE, window);
    }

    @Override
    public void onWarpEnd(WarpWindow window) {
        raise(WarpEventKind.END, window);
    }

    @Override
    public boolean process(String event, WarpContext ctx, float[] delta) {
        if (rootMotion.isEmpty() || event == null || event.isEmpty()) {
            return false;
        }
        RootMotionCall call = new RootMotionCall(event, ctx, delta);
        rootMotion.broadcast(call);
        if (!call.answered) {
            return false;
        }
        delta[0] = call.result.x;
        delta[1] = call.result.y;
        delta[2] = call.result.z;
        ctx.yawDeltaDeg = call.resultYawDeg;
        return true;
    }

    @Override
    public boolean check(String event, ConditionContext ctx) {
        if (condition.isEmpty() || event == null || event.isEmpty()) {
            return false;
        }
        ConditionCall call = new ConditionCall(event, ctx);
        condition.broadcast(call);
        return call.answered && call.holds;
    }

    // ---- as a script hears them (ESEvent) ----

    /** Whatever warps the entity the script's tree rides: its movers, and its blueprints' montages. */
    private static final ESEvent.Locator<WarpEvents> ENTITY_MOVERS = new ESEvent.Locator<>() {
        @Override
        public void locate(ESObject listener, String objectName, List<WarpEvents> into) {
            PrefabInstance tree = listener.tree();
            Entity host = tree == null ? null : tree.host();
            if (host == null) {
                return;
            }
            for (MovementComponent mover : ESEntityRuntime.findAll(host, MovementComponent.class, new ArrayList<>(1))) {
                into.add(mover.warpEvents());
            }
            // listed whether or not a montage has played yet: playing one changes nothing that would locate again
            for (AnimationBlueprintComponent blueprint :
                    ESEntityRuntime.findAll(host, AnimationBlueprintComponent.class, new ArrayList<>(1))) {
                into.add(blueprint.rootMotionWarpEvents());
            }
        }

        @Override
        public Object memo(ESObject listener) {
            return ESEventLocators.treeMemo(listener);
        }

        @Override
        public Component describe() {
            return Component.translatable("es.event.locator.entity_movers");
        }
    };

    /** {@code OnWarpBegin}: a window the playhead entered started affecting the body's travel. */
    public static final ESEvent<WarpEvents, WarpEvent> ON_WARP_BEGIN =
            windowEvent("es:warp/begin", "es.event.warp.begin", "kg.node.es_on_warp_begin", events -> events.begin);

    /** {@code OnWarpUpdate}: once per tick while a window affects the travel. */
    public static final ESEvent<WarpEvents, WarpEvent> ON_WARP_UPDATE =
            windowEvent("es:warp/update", "es.event.warp.update", "kg.node.es_on_warp_update", events -> events.update);

    /** {@code OnWarpEnd}: the window stopped affecting the travel — passed, or went quiet for want of a target. */
    public static final ESEvent<WarpEvents, WarpEvent> ON_WARP_END =
            windowEvent("es:warp/end", "es.event.warp.end", "kg.node.es_on_warp_end", events -> events.end);

    private static ESEvent<WarpEvents, WarpEvent> windowEvent(
            String id, String label, String docs, Function<WarpEvents, MulticastDelegate<WarpEvent>> delegate) {
        return ESEvent.builder(id, label, WarpEvents.class, WarpEvent.class)
                .docs(docs)
                .category("es.event.category.motion_warping")
                .providedBy("es.event.provider.motion_warping")
                .side(ESEvent.Side.SIMULATING)
                .delegate(delegate)
                .locator(ENTITY_MOVERS)
                .filter(
                        "target",
                        "es.event.filter.warp_target",
                        TypeHandles.STRING,
                        (name, event) -> name.equals(event.targetName()))
                .param("target", String.class, "es.event.param.warp_target", WarpEvent::targetName)
                .param("source", String.class, "es.event.param.warp_source", event -> event.window()
                        .source())
                .param("start", Float.class, "es.event.param.start", event -> event.window()
                        .start())
                .param("end", Float.class, "es.event.param.end", event -> event.window()
                        .end())
                .param("index", Integer.class, "es.event.param.index", event -> event.window()
                        .index())
                .build();
    }

    /**
     * {@code BP_ProcessRootMotion}: each tick of a {@code Script Root Motion} window of this event, with the tick's
     * travel — model space, the animation's own units — and the turn in body degrees. {@code Set Root Motion} is
     * the answer. An event rather than Unreal's function override: our graphs have no function to override.
     */
    public static final ESEvent<WarpEvents, RootMotionCall> ON_ROOT_MOTION = ESEvent.builder(
                    "es:warp/root_motion", "es.event.warp.root_motion", WarpEvents.class, RootMotionCall.class)
            .docs("kg.node.es_on_root_motion")
            .category("es.event.category.motion_warping")
            .providedBy("es.event.provider.motion_warping")
            .side(ESEvent.Side.SIMULATING)
            .delegate(events -> events.rootMotion)
            .locator(ENTITY_MOVERS)
            .filter("event", "es.event.filter.warp_event", TypeHandles.STRING, (name, call) -> name.equals(call.event))
            .param("delta", Vector3f.class, "es.event.param.delta", call -> new Vector3f(call.delta))
            .param("yaw", Float.class, "es.event.param.yaw", call -> call.yawDeltaDeg)
            .param("dt", Float.class, "es.event.param.dt", call -> call.dt)
            .param("body", Vector3f.class, "es.event.param.body", call -> new Vector3f(call.body))
            .param("bodyYaw", Float.class, "es.event.param.body_yaw", call -> call.bodyYaw)
            .build();

    /**
     * {@code BP_Check}: a switch-off condition {@code Create Switch Off Script Condition} made with this event being
     * judged, with the body and the location it measures against. {@code Set Warp Condition} says whether it holds;
     * not reaching it means it does not.
     */
    public static final ESEvent<WarpEvents, ConditionCall> ON_WARP_CONDITION = ESEvent.builder(
                    "es:warp/condition", "es.event.warp.condition", WarpEvents.class, ConditionCall.class)
            .docs("kg.node.es_on_warp_condition")
            .category("es.event.category.motion_warping")
            .providedBy("es.event.provider.motion_warping")
            .side(ESEvent.Side.SIMULATING)
            .delegate(events -> events.condition)
            .locator(ENTITY_MOVERS)
            .filter("event", "es.event.filter.warp_event", TypeHandles.STRING, (name, call) -> name.equals(call.event))
            .param("owner", Vector3f.class, "es.event.param.owner", call -> vector(call.ctx.owner()))
            .param("ownerYaw", Float.class, "es.event.param.owner_yaw", call -> call.ctx.ownerYaw())
            .param("location", Vector3f.class, "es.event.param.location", call -> vector(call.ctx.location()))
            .param("locationYaw", Float.class, "es.event.param.location_yaw", call -> call.ctx.locationYaw())
            .param("distance", Float.class, "es.event.param.distance", call -> (float) Math.sqrt(
                    call.ctx.dx() * call.ctx.dx() + call.ctx.dy() * call.ctx.dy() + call.ctx.dz() * call.ctx.dz()))
            .build();

    private static Vector3f vector(Vector3dc v) {
        return new Vector3f((float) v.x(), (float) v.y(), (float) v.z());
    }
}

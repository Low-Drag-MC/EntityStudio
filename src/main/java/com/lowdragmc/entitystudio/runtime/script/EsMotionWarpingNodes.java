package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.warp.ConditionContext;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import org.joml.Vector3f;

/**
 * <b>Motion warping in a script</b> — what its declared events carry. The notify's three events
 * ({@code OnWarpBegin/Update/End}) and the two Blueprint-implementable hooks ({@code BP_ProcessRootMotion},
 * {@code BP_Check}) are {@code WarpEvents}' declared events; Unreal's {@code UMotionWarpingComponent} Blueprint
 * functions ({@code AddOrUpdateWarpTargetFrom*}, {@code RemoveWarpTarget(s)}, {@code FindWarpTarget},
 * {@code AddSwitchOffCondition}) and the switch-off condition factories ({@code CreateSwitchOff*Condition}) are
 * script functions of {@code MotionWarpingComponent}, {@code WarpTarget} and {@code MotionWarpings} (doc 47). Doc 34
 * §3.8.
 *
 * <p>The two hooks are entries with a sink: {@code On Root Motion} runs the graph with the tick's travel on its pins
 * and {@code Set Root Motion} — {@link RootMotionCall}'s script function — writes the answer back; {@code On Warp
 * Condition} likewise with {@code Set Warp Condition}. A graph that runs the entry and never reaches the sink leaves
 * the travel as it was, and the condition not holding.
 */
public final class EsMotionWarpingNodes {

    public static final String GROUP = "es_motion_warping";

    private EsMotionWarpingNodes() {
    }

    public static void init() {
    }

    // ---- what the entries carry ----

    public enum WarpEventKind {
        BEGIN, UPDATE, END
    }

    /** What {@code On Warp Begin/Update/End} carries into its run. */
    public record WarpEvent(WarpEventKind kind, WarpWindow window) {

        /** The window's target name when it has one, so an entry can be narrowed to it. */
        public String targetName() {
            return window.modifier() instanceof WarpModifier warp ? warp.warpTargetName : "";
        }
    }

    /**
     * {@code BP_ProcessRootMotion}'s call: the travel in, the answer out — {@code WarpEvents.ON_ROOT_MOTION}. From a
     * script, the run of an On Root Motion entry answers it ({@code BuiltInMemberTargets}).
     */
    @ScriptClass(category = GROUP)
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
         * @param travel the tick's travel, in model space and the animation's units
         * @param yaw    the tick's turn, in body degrees
         * @implNote What a Java listener on {@code WarpEvents.ON_ROOT_MOTION} calls too.
         */
        @ScriptCallable(name = "setRootMotion")
        public void answer(Vector3f travel, float yaw) {
            result.set(travel);
            resultYawDeg = yaw;
            answered = true;
        }
    }

    /**
     * {@code BP_Check}'s call — {@code WarpEvents.ON_WARP_CONDITION}. From a script, the run of an On Warp Condition
     * entry answers it.
     */
    @ScriptClass(category = GROUP)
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
}

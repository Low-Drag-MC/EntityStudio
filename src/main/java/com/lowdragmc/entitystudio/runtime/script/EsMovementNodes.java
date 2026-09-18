package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>What a script does to a body's movement</b> — the graph's way into
 * {@code MoveState.layered}.
 *
 * <p>Every node here queues a {@link LayeredMove}, which is the only way anything outside the solver
 * is allowed to move a mover. There is deliberately no "add impulse" that writes a velocity: a
 * replayed tick is reproduced from a snapshot, a {@code MoveInput} and the world, and a velocity
 * shoved in from the side is in none of the three — so it survives exactly until the first
 * correction and then silently never happened. Unreal's Mover 2.0 removed {@code AddImpulse} for
 * the same reason and has no replacement for it either.
 *
 * <h2>⚠️ Server side</h2>
 *
 * <p>These say so once and do nothing on a client, like {@code Apply Damage}. A move started only on
 * a predicting client is a guess the server never made, and the next correction is right to remove
 * it. Gate the graph on {@code Has Authority}, or run it from a hit, which already arrives on the
 * side that owns the fight.
 *
 * <h2>⚠️ One node per kind, where Unreal has one node for all of them</h2>
 *
 * <p>{@code UMoverComponent::K2_QueueLayeredMove} is a single wildcard node taking any
 * {@code FLayeredMoveBase} struct, because Unreal gets struct pins from USTRUCT for free. Ours are
 * separate nodes with typed pins: this toolkit's strength is a named pin with its own default and
 * its own tooltip, and a wildcard struct would have to be authored through a dynamic-pin set with
 * none of that. The concept is identical — the difference is only how it is drawn.
 */
public class EsMovementNodes {

    public static final String GROUP = "es_movement";

    private EsMovementNodes() {
    }

    public static void init() {
    }

    /**
     * Who the node was aimed at.
     *
     * <p>Three answers, in order: the pin, the target of the hit this run is answering, and — when
     * there is no hit — <b>the script's own body</b>. The last is Unreal's {@code self} default and
     * it is what makes these nodes usable outside combat: a jump pad, a leap, a dash are all "push
     * me", and a node that could only ever push somebody else would need a Get Host Entity wired
     * into it to say the obvious. {@code Apply Damage} resolves its attacker the same way round.
     */
    @Nullable
    private static Entity victim(ExecContext ctx) {
        Entity wired = ctx.getInput("target", Entity.class, null);
        if (wired != null) {
            return wired;
        }
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        if (context == null) {
            return null;
        }
        Hit hit = context.extra(Hit.class);
        if (hit != null && hit.target() != null) {
            return hit.target();
        }
        return context.hostEntity();
    }

    /**
     * Queues a move on the server, refusing on a client — see the class note.
     *
     * <p>⚠️ Through {@link TemporaryMovers}, so it works on a body that has no mover of its own: a
     * vanilla zombie is lent one for the length of the move and has it taken away afterwards. That
     * is the whole reason a knock-up can hang on anything rather than only on our own characters —
     * vanilla's {@code aiStep} subtracts gravity every tick with no seam to suspend it.
     *
     * @return whether it started
     */
    private static boolean queue(@Nullable Entity entity, LayeredMove move, String node) {
        if (entity == null) {
            return false;
        }
        if (entity.level().isClientSide()) {
            WarnOnce.warn("movement-node-client:" + node,
                    "[es] {} ran on a client and did nothing: a layered move is the server's, and the "
                            + "next correction would remove one a client started on its own. Gate the "
                            + "graph on Has Authority.", node);
            return false;
        }
        boolean started = TemporaryMovers.start(entity, move);
        if (!started) {
            WarnOnce.warn("movement-node-no-mover:" + node,
                    "[es] {} did nothing to {}: it has no EntityStudio mover and cannot be lent one.",
                    node, entity.getType().getDescriptionId());
        }
        return started;
    }

    /**
     * <b>Throws a body along an arc</b> — a knock-up, a launcher pad, a pounce.
     *
     * <p>{@link JumpToMove}, so the landing point is decided here and gravity cannot move it. What
     * makes it a <i>knock-up</i> rather than a jump is {@link LaunchEntity#hang}: for that fraction
     * of the duration the body sits at the top of the arc, which is the window a combo has to land
     * the next hit in.
     */
    @NodeAttribute(name = "es_launch_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class LaunchEntity extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Who to launch; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** How high the arc goes at its peak, in blocks. */
        @InputPort
        public float height = 2f;

        /** How far it travels along {@code direction}, in blocks. Zero is straight up and down. */
        @InputPort
        public float distance = 0f;

        /**
         * Seconds the whole arc takes — and, because the move overrides the body's own movement for
         * all of it, exactly how long the victim is not in control.
         */
        @InputPort
        public float duration = 0.8f;

        /**
         * Which way it travels. Unwired or zero, the body's own facing.
         *
         * <p>For a knock-up away from the attacker, wire the victim's position minus the attacker's;
         * the vertical part is ignored, because an arc's height is {@code height}.
         */
        @InputPort
        public Vector3f direction = new Vector3f();

        /**
         * How much of the duration is spent hanging at the top, 0 to 1.
         *
         * <p>0 is a plain parabola — up and straight back down, which is a jump. 0.5 holds the body
         * at the peak for half the move. Built into {@link JumpToMove#timeMapping}, so an author who
         * wants a shape this cannot express writes the curve from Java.
         */
        @InputPort
        public float hang = 0.4f;

        /** Whether the launch started: false on a client, or on a body nothing is driving. */
        @OutputPort
        public boolean launched;

        @Override
        public void execute(ExecContext ctx) {
            Entity entity = victim(ctx);
            JumpToMove move = new JumpToMove();
            move.jumpHeight = Math.max(0f, ctx.getInput("height", Float.class, 2f));
            move.jumpDistance = ctx.getInput("distance", Float.class, 0f);
            move.duration = Math.max(1e-3f, ctx.getInput("duration", Float.class, 0.8f));
            move.timeMapping = hangCurve(ctx.getInput("hang", Float.class, 0.4f));

            Vector3f aim = ctx.getInput("direction", Vector3f.class, null);
            if (aim != null && (aim.x != 0f || aim.z != 0f)) {
                move.useBodyYaw = false;
                move.jumpYaw = Orientation.yawOf(aim.x, aim.z);
            }
            ctx.setOutput("launched", queue(entity, move, "Launch Entity"));
            ctx.flow("next");
        }
    }

    /**
     * A time-mapping curve that holds the middle of the arc still for {@code hang} of the duration.
     *
     * <p>Two keys at the same value across the middle: the pace along the arc stops there while the
     * clock does not, so the body sits at whatever point of the arc the flat section names — the
     * peak, because the flat is centred. Null below a tick's worth, where the two middle keys would
     * collide and a curve that is linear anyway costs a serialised curve per correction.
     */
    @Nullable
    private static BlendCurve hangCurve(float hang) {
        float held = Math.max(0f, Math.min(0.95f, hang));
        if (held < 0.05f) {
            return null;
        }
        float opens = (1f - held) * 0.5f;
        return new BlendCurve(Interpolation.LINEAR,
                new float[]{0f, opens, 1f - opens, 1f},
                new float[]{0f, 0.5f, 0.5f, 1f});
    }

    /**
     * <b>Pushes a body for a while</b> — a knockback, a wind volume, a conveyor, a dash.
     *
     * <p>{@link LinearVelocityMove}, whose three useful shapes are all here in the pins: a duration
     * of 0 is a one-tick shove, a duration with {@code ADDITIVE_VELOCITY} is a push a walking body
     * can fight, and a duration with {@code OVERRIDE_VELOCITY} is a dash it cannot.
     */
    @NodeAttribute(name = "es_push_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PushEntity extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Who to push; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Blocks per second — <b>not</b> per tick, which is what {@code Entity.getDeltaMovement} is. */
        @InputPort
        public Vector3f velocity = new Vector3f();

        /** Seconds. 0 is a single tick, which is what a knockback is. */
        @InputPort
        public float duration = 0f;

        /** Whether the push fades to nothing over its duration. A wind volume does; a dash does not. */
        @InputPort
        public boolean fadeOut = false;

        /**
         * How it combines with what the body's own movement mode wanted — Unreal's
         * {@code EMoveMixMode}.
         *
         * <p>⚠️ An additive push is skipped entirely while any overriding move is running, rather
         * than being added on top of it. So a wind volume does not nudge a body that is being
         * knocked back: the shove is the answer, not a starting point.
         */
        @Option
        public MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;

        @OutputPort
        public boolean pushed;

        @Override
        public void execute(ExecContext ctx) {
            Vector3f perSecond = ctx.getInput("velocity", Vector3f.class, null);
            LinearVelocityMove move = LinearVelocityMove.push(
                    perSecond == null ? new Vector3f() : perSecond,
                    Math.max(0f, ctx.getInput("duration", Float.class, 0f)),
                    mixMode == null ? MoveMixMode.ADDITIVE_VELOCITY : mixMode);
            move.fadeOut = Boolean.TRUE.equals(ctx.getInput("fadeOut", Boolean.class, false));
            ctx.setOutput("pushed", queue(victim(ctx), move, "Push Entity"));
            ctx.flow("next");
        }
    }

    /**
     * <b>Ends the pushes a body is under.</b> A parry that cancels a knock-up, a cleanse, a landing
     * that cuts a dash short.
     *
     * <p>⚠️ Every layered move, including a montage's own root motion travel if one is running. That
     * is the honest meaning of "stop being moved by anything but yourself"; a node that quietly
     * spared some kinds would be a cancel that does not cancel.
     */
    @NodeAttribute(name = "es_cancel_movement_effects", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CancelMovementEffects extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** How many were ended. */
        @OutputPort
        public int ended;

        @Override
        public void execute(ExecContext ctx) {
            Entity entity = victim(ctx);
            int ended = 0;
            if (entity != null && !entity.level().isClientSide()) {
                // the driving mover only: a body with none has nothing to cancel, and lending it one
                // in order to cancel nothing would be the opposite of what this node is for
                MovementComponent mover = DrivenEntities.drivingMover(entity);
                if (mover != null) {
                    ended = mover.state().layered.size();
                    mover.clearLayeredMoves();
                }
            }
            ctx.setOutput("ended", ended);
            ctx.flow("next");
        }
    }

    /**
     * <b>How fast a body is actually moving</b>, in blocks per second, as the mover sees it.
     *
     * <p>Different from {@code Entity.getDeltaMovement}, which is per <i>tick</i> and which for a
     * driven body is the leftovers of what the mover wrote. This is the simulation's own number, the
     * one the modes and the blueprints blend on.
     */
    @NodeAttribute(name = "es_get_movement_velocity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMovementVelocity extends AnnotatedNode {

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        @OutputPort
        public Vector3f velocity = new Vector3f();
        @OutputPort
        public float speed;
        /** Which movement mode it is in — empty when nothing is driving it. */
        @OutputPort
        public String mode = "";

        @Override
        public void evaluate(EvalContext ctx) {
            Entity entity = ctx.getInput("target", Entity.class, null);
            MovementComponent mover = entity == null ? null : DrivenEntities.drivingMover(entity);
            Vector3f out = new Vector3f();
            String mode = "";
            if (mover != null) {
                out.set(mover.state().velocity);
                mode = mover.state().modeId;
            }
            ctx.setOutput("velocity", out);
            ctx.setOutput("speed", out.length());
            ctx.setOutput("mode", mode);
        }
    }
}

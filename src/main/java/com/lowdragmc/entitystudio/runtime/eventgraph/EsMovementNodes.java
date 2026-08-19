package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.runtime.animation.AnimHost;
import com.lowdragmc.entitystudio.runtime.animation.MovementHost;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What an Animation Blueprint may ask about its subject's <b>movement</b>.
 *
 * <p>The counterpart of Unreal's {@code Cast<AMyCharacter>(TryGetPawnOwner())->GetCharacterMovement()}
 * followed by dragging a property out. Nodes rather than a generic function-call node, because a
 * blueprint's extension point is a node — the same reasoning that removed the old {@code es.*}
 * native functions.
 *
 * <p><b>Pull, not push.</b> These are not pre-derived into the parameter block: {@code AnimContext}
 * publishes only the handful every graph reads, and everything else is asked for. This project
 * deleted a set of pre-derived values once already, and recorded why — computing them for everybody
 * decides on everybody's behalf which questions may be asked.
 *
 * <p><b>Every node tolerates no host.</b> The blueprint editor previews a graph with no entity
 * anywhere, and a mount on an entity with no mover has no movement to report. Both answer zero
 * rather than failing, because an author dragging a node into a preview should see a number.
 */
public final class EsMovementNodes {

    public static final String GROUP = "es_movement";

    private EsMovementNodes() {
    }

    /**
     * The mover behind this run, or null.
     *
     * <p>Null in three ordinary situations, none of them an error: the node library previewing a
     * pin with no run behind it, an editor preview with no entity, and an entity that simply has no
     * movement component. Every node below takes the null and answers zero.
     */
    @Nullable
    private static MovementHost host(EvalContext ctx) {
        EsEvalEnvironment environment = EsEvalEnvironment.of(ctx.getExecutor());
        if (environment == null || environment.instance() == null) {
            return null;
        }
        return environment.instance().host() instanceof AnimHost animHost
                ? MovementHost.of(animHost) : null;
    }

    /** Velocity in blocks per second, world space — first-hand from the mover. */
    @NodeAttribute(name = "es_get_velocity", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetVelocity extends AnnotatedNode {

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null ? new Vector3f() : host.movementVelocity(new Vector3f()));
        }
    }

    /** Horizontal speed — what a locomotion blend space is normally driven by. */
    @NodeAttribute(name = "es_get_speed", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetSpeed extends AnnotatedNode {

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null ? 0f : host.movementHorizontalSpeed());
        }
    }

    /**
     * The current mode's speed ceiling.
     *
     * <p>Dividing speed by this is how a walk cycle keeps its feet planted at any max speed: the
     * result is a normalised 0..1 that a blend space axis can take directly, so changing a
     * profile's walk speed does not mean re-authoring the blend space.
     */
    @NodeAttribute(name = "es_get_max_speed", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetMaxSpeed extends AnnotatedNode {

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null ? 0f : host.movementMaxSpeed());
        }
    }

    @NodeAttribute(name = "es_is_grounded", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsGrounded extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host != null && host.movementGrounded());
        }
    }

    @NodeAttribute(name = "es_is_falling", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsFalling extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host != null && host.movementFalling());
        }
    }

    /**
     * In a fluid under its own power.
     *
     * <p>Separate from {@code es_is_movement_mode("es:swimming")} on purpose: this asks what the
     * mode <i>is</i>, so a dragon whose river-swim carries its own id still answers yes. Comparing
     * the id would make every graph that used it break the day somebody renamed a mode.
     */
    @NodeAttribute(name = "es_is_swimming", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsSwimming extends AnnotatedNode {

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host != null && host.movementSwimming());
        }
    }

    /**
     * Whether the mover is in the named mode.
     *
     * <p>A predicate taking the id, rather than a node returning the mode as a number.
     * The parameter block holds fixed-width numbers only, so a mode would have to be mapped to an
     * int — and there is nowhere for that mapping to live that both sides agree on: registration
     * order differs with mod load order, and an index that disagreed between client and server
     * would silently animate an entity as something else. Naming the mode makes the author state
     * the mapping, in the graph, where it is visible.
     */
    @NodeAttribute(name = "es_is_movement_mode", group = GROUP, graphTypes = EsEventGraph.class)
    public static class IsMovementMode extends AnnotatedNode {

        @InputPort
        public String mode = "es:walking";

        @OutputPort
        public boolean out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            String wanted = ctx.getInput("mode", String.class, mode);
            ctx.setOutput("out", host != null && host.movementModeId().equals(wanted));
        }
    }

    /** Contact normal of the floor — what a foot-IK or a lean would align to. */
    @NodeAttribute(name = "es_get_ground_normal", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetGroundNormal extends AnnotatedNode {

        @OutputPort
        public Vector3f out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null
                    ? new Vector3f(0f, 1f, 0f) : host.movementGroundNormal(new Vector3f()));
        }
    }

    /** Where the body faces, in degrees. */
    @NodeAttribute(name = "es_get_actor_yaw", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetActorYaw extends AnnotatedNode {

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null ? 0f : host.yaw());
        }
    }

    /**
     * Where the controller is looking, in degrees.
     *
     * <p>Its difference from {@link GetActorYaw} is the aim offset, and the reason the two are
     * separate quantities all the way down from the movement component.
     */
    @NodeAttribute(name = "es_get_control_yaw", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetControlYaw extends AnnotatedNode {

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            MovementHost host = host(ctx);
            ctx.setOutput("out", host == null ? 0f : host.controlYaw());
        }
    }
}

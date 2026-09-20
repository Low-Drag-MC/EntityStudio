package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a body is aimed, and whether its controls are listened to</b> — {@code AController}'s
 * blueprint surface, for graphs that are not input handlers.
 *
 * <h2>⚠️ Why these exist separately from the input nodes</h2>
 *
 * <p>{@code Add Control Rotation} over in {@code EsInputNodes} is the node a <b>Look action</b>
 * wires into: it runs inside the frame the mouse moved, and what it asks for is spent once at the
 * end of that frame with everything else that frame asked for. That is the right shape for a mouse
 * and the wrong shape for everything else.
 *
 * <p>A cutscene framing a shot, a lock-on snapping to a target, a spawn facing you down a corridor,
 * an ability that turns you to your victim — none of those is input, none of them runs on an input
 * frame, and <b>none of them should need a Player Input component to exist</b>. Before these nodes
 * the only route to the view went through one, which made "the camera" a thing only a keyboard
 * could move. Unreal has no such restriction: {@code GetControlRotation} and
 * {@code SetControlRotation} are {@code BlueprintCallable} on {@code AController} itself
 * ({@code Controller.h:158-163}), reachable from any graph that can name a controller.
 *
 * <p>The locks ({@code Set Input Lock}, {@code Release All Input Locks}) are in this same menu
 * group and live next to the other mover-writing nodes in {@code EsMovementNodes} — see
 * {@link ControllerComponent} for who owns what.
 */
public class EsControllerNodes {

    /** The menu group these and the two input-lock nodes appear under. */
    public static final String GROUP = "es_controller";

    private EsControllerNodes() {
    }

    public static void init() {
    }

    /**
     * <b>Points the view outright.</b> Unreal's {@code AController::SetControlRotation}.
     *
     * <p>Absolute, so it does not compose and is not meant to — {@code Add Control Rotation} is the
     * one that composes. Use it for the things that <i>decide</i> where you are looking rather than
     * nudge it.
     *
     * <p>⚠️ <b>The look lock does not stop it</b>, and that asymmetry is Unreal's too: the lock is
     * about <i>input</i>, a mouse that stops being listened to, and a cutscene that took the lock in
     * order to aim the camera itself would have locked itself out of the thing it locked everyone
     * else out for.
     *
     * <p>⚠️⚠️ <b>Where this runs is where it takes effect.</b> It writes the entity's own rotation,
     * which for the local player is the camera — so a graph running on the server aims a mob and a
     * graph running on the owning client aims that player's view. It is not replicated, on purpose:
     * a body's rotation already travels with the entity, and a player's camera belongs to the
     * machine holding the mouse.
     */
    @NodeAttribute(name = "es_set_control_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetControlRotation extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        /** Degrees, Minecraft's convention: 0 is south, and it grows clockwise. */
        @InputPort
        public float yaw;

        /** Degrees; negative looks up. Clamped to ±90, which is not ours to reinvent. */
        @InputPort
        public float pitch;

        @Override
        public void execute(ExecContext ctx) {
            ControllerComponent controller =
                    controllerFor(ctx.getInput("target", Entity.class, null), "Set Control Rotation");
            if (controller != null) {
                controller.setControlRotation(ctx.getInput("yaw", Float.class, 0f),
                        ctx.getInput("pitch", Float.class, 0f));
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Where a body is aimed.</b> Unreal's {@code AController::GetControlRotation}.
     *
     * <p>⚠️ <b>Not the same question as "which way is the body facing".</b> The body's facing is the
     * mover's, and the two are different angles the whole time somebody is strafing or backing away
     * — that difference is what an aim offset is made of. This is the aim; {@code Get Movement
     * Velocity}'s neighbours are the body.
     */
    @NodeAttribute(name = "es_get_control_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetControlRotation extends AnnotatedNode {

        /** Whose; unwired, the target of the hit this run is answering. */
        @InputPort
        public Entity target;

        @OutputPort
        public float yaw;
        @OutputPort
        public float pitch;
        /** Whether anything is steering it at all — false leaves the two angles at zero. */
        @OutputPort
        public boolean steered;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity entity = ctx.getInput("target", Entity.class, null);
            ControllerComponent controller =
                    entity == null ? null : DrivenEntities.drivingController(entity);
            ctx.setOutput("yaw", controller == null ? 0f : controller.controlYaw());
            ctx.setOutput("pitch", controller == null ? 0f : controller.controlPitch());
            ctx.setOutput("steered", controller != null);
        }
    }

    /**
     * The controller steering {@code entity}, or null with one warning.
     *
     * <p>Shared with the two lock nodes, which resolve the same way for the same reason: "who is
     * steering this body" is a property of the mount, not of which prefab happens to hold the
     * component ({@code ESMountFlags.CONTROL}).
     */
    @Nullable
    static ControllerComponent controllerFor(@Nullable Entity entity, String node) {
        if (entity == null) {
            return null;
        }
        ControllerComponent controller = DrivenEntities.drivingController(entity);
        if (controller == null) {
            WarnOnce.warn("controller-node-nocontroller:" + node,
                    "[es] {} was aimed at a body with no controller component on it — add one to "
                            + "the prefab (it comes with Player Input)", node);
        }
        return controller;
    }
}

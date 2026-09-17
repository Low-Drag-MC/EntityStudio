package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OrientationWarpingNode;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The three directions an Orientation Warp is arguing about</b> — Unreal's own debug draw
 * ({@code a.AnimNode.OrientationWarping.Debug}), which draws exactly these three arrows and a ring
 * at the end of each:
 *
 * <ul>
 *   <li><b>red</b> — where the body is <i>travelling</i> (the locomotion direction);</li>
 *   <li><b>blue</b> — where the <i>animation</i> is travelling (the root motion direction), drawn
 *       only in Graph mode, because in Manual mode there is no measured direction to draw — the
 *       angle came off a pin;</li>
 *   <li><b>green</b> — where the lower body was actually turned to, which is the blue one (or the
 *       rig's own forward) rotated by the angle the node applied.</li>
 * </ul>
 *
 * <p>⚠️ <b>Red and green apart is the node working; red and green apart with a flat blue is the
 * node being lied to.</b> That is the whole diagnostic: if the animation is going where the body is
 * going there is nothing to warp, and a warp that appears anyway means the locomotion angle being
 * fed in does not match the body's real travel. Reading it off two numbers in a log cannot show
 * that; three arrows from the same point can.
 *
 * <p>The arrows are stacked a little higher than each other, as Unreal stacks them, so two that
 * agree do not draw over each other and read as one.
 */
public class OrientationWarpingGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.orientation_warping";

    private static final int LOCOMOTION = 0xFFFF5A5A;
    private static final int ROOT_MOTION = 0xFF5A8CFF;
    private static final int WARPED = 0xFF6AFF6A;
    private static final float LENGTH = 1f;
    private static final float RING = 0.08f;
    private static final float STACK = 0.08f;
    private static final int SEGMENTS = 16;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<OrientationWarpingNode> nodes = instance.nodesOf(OrientationWarpingNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> locomotion = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> rootMotion = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> warped = new ArrayList<>();
        for (OrientationWarpingNode node : nodes) {
            var bound = node.bound(instance);
            if (!bound.hasEvaluated()) {
                continue;   // the node is gated off or its bones are missing: nothing to say
            }
            Vector3f at = bound.model().matrix(0).getTranslation(new Vector3f());
            Vector3f axis = axisOf(node);

            Vector3f travel = bound.locomotionForward(new Vector3f());
            if (travel.lengthSquared() < 1e-6f) {
                travel.set(0f, 0f, -1f);   // Manual mode: no measured direction, so the rig's own
            }
            arrow(locomotion, at, travel, 0f, axis);

            Vector3f animation = bound.rootMotionDirection(new Vector3f());
            boolean measured = bound.isGraphDriven() && animation.lengthSquared() > 1e-6f;
            if (measured) {
                arrow(rootMotion, at, animation, STACK, axis);
            }

            Vector3f from = measured ? animation : travel;
            Vector3f turned = new Vector3f(from)
                    .rotateAxis((float) Math.toRadians(bound.appliedAngleDegrees()), axis.x, axis.y, axis.z);
            arrow(warped, at, turned, STACK * 2f, axis);
        }
        if (locomotion.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, locomotion, LOCOMOTION);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, rootMotion, ROOT_MOTION);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, warped, WARPED);
        context.poseStack().popPose();
    }

    /** A line out along {@code direction} with a ring at its tip, raised by {@code lift}. */
    private static void arrow(List<Pair<Vector3f, Vector3f>> into, Vector3f at, Vector3f direction,
                              float lift, Vector3f axis) {
        Vector3f from = new Vector3f(at).fma(lift, axis);
        Vector3f tip = new Vector3f(from).fma(LENGTH, direction);
        into.add(new Pair<>(new Vector3f(from), new Vector3f(tip)));
        ring(into, tip, axis);
    }

    /** A ring about the rotation axis, so a direction is a mark rather than a line that ends. */
    private static void ring(List<Pair<Vector3f, Vector3f>> into, Vector3f centre, Vector3f axis) {
        Vector3f a = Math.abs(axis.y) > 0.9f ? new Vector3f(1f, 0f, 0f) : new Vector3f(0f, 1f, 0f);
        Vector3f u = new Vector3f(axis).cross(a).normalize().mul(RING);
        Vector3f v = new Vector3f(axis).cross(u).normalize().mul(RING);
        Vector3f previous = null;
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / SEGMENTS;
            Vector3f point = new Vector3f(centre)
                    .fma((float) Math.cos(angle), u).fma((float) Math.sin(angle), v);
            if (previous != null) {
                into.add(new Pair<>(previous, new Vector3f(point)));
            }
            previous = point;
        }
    }

    private static Vector3f axisOf(OrientationWarpingNode node) {
        return switch (node.settings().rotationAxis) {
            case X -> new Vector3f(1f, 0f, 0f);
            case Z -> new Vector3f(0f, 0f, 1f);
            default -> new Vector3f(0f, 1f, 0f);
        };
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LookAtNode;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * <b>What a Look At is looking at</b> — Unreal's {@code ConditionalDebugDraw}: a yellow line from
 * the bone to the point it looks at this frame (clamped or mid-swing), a blue one to the target
 * it is swinging to, a green one to the target it is swinging from while it swings, a red arrow
 * along the turned look-at axis, and the clamp as a ring at the end of that arrow.
 */
public class LookAtGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.look_at";

    private static final int LOOK_AT = 0xFFFFE05A;
    private static final int TARGET = 0xFF5A8CFF;
    private static final int PREVIOUS = 0xFF6AFF6A;
    private static final int AXIS = 0xFFFF5A5A;
    private static final float CROSS = 0.04f;
    private static final float ARROW = 0.3f;
    private static final int SEGMENTS = 24;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<LookAtNode> nodes = instance.nodesOf(LookAtNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> lookAt = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> target = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> previous = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> axis = new ArrayList<>();
        for (LookAtNode node : nodes) {
            var bound = node.bound(instance);
            if (!bound.isValid()) {
                continue;
            }
            Vector3f bone = bound.boneLocation(new Vector3f());
            Vector3f at = bound.currentLookAt(new Vector3f());
            lookAt.add(new Pair<>(new Vector3f(bone), at));
            cross(lookAt, at);
            Vector3f to = bound.currentTarget(new Vector3f());
            target.add(new Pair<>(new Vector3f(bone), to));
            cross(target, to);
            if (node.settings().interpolationTime > 0f
                    && bound.accumulatedInterpolationTime() < node.settings().interpolationTime) {
                previous.add(new Pair<>(new Vector3f(bone), bound.previousTarget(new Vector3f())));
            }
            Vector3f aim = bound.aim(new Vector3f());
            Vector3f tip = new Vector3f(bone).fma(ARROW, aim);
            axis.add(new Pair<>(new Vector3f(bone), tip));
            float clamp = node.settings().lookAtClamp;
            if (clamp > 0f && clamp < 90f) {
                ring(axis, bone, aim, (float) Math.toRadians(clamp));
            }
        }
        if (lookAt.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, previous, PREVIOUS);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, target, TARGET);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, lookAt, LOOK_AT);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, axis, AXIS);
        context.poseStack().popPose();
    }

    private static void cross(List<Pair<Vector3f, Vector3f>> into, Vector3f at) {
        into.add(new Pair<>(new Vector3f(at).sub(CROSS, 0f, 0f), new Vector3f(at).add(CROSS, 0f, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, CROSS, 0f), new Vector3f(at).add(0f, CROSS, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, 0f, CROSS), new Vector3f(at).add(0f, 0f, CROSS)));
    }

    /** The clamp cone's rim: a ring about {@code axis} at the arrow's length, opened by {@code angle}. */
    private static void ring(List<Pair<Vector3f, Vector3f>> into, Vector3f apex, Vector3f axis, float angle) {
        Vector3f a = Math.abs(axis.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(1f, 0f, 0f);
        a.cross(axis).normalize();
        Vector3f b = new Vector3f(axis).cross(a).normalize();
        Vector3f center = new Vector3f(apex).fma(ARROW * (float) Math.cos(angle), axis);
        float radius = ARROW * (float) Math.sin(angle);
        Vector3f last = null;
        for (int i = 0; i <= SEGMENTS; i++) {
            double t = 2.0 * Math.PI * i / SEGMENTS;
            Vector3f point =
                    new Vector3f(center).fma((float) (radius * Math.cos(t)), a).fma((float) (radius * Math.sin(t)), b);
            if (last != null) {
                into.add(new Pair<>(last, point));
            }
            last = point;
        }
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

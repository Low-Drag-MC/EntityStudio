package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SplineIkNode;
import com.lowdragmc.entitystudio.core.ik.Spline;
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
 * <b>The curve a Spline IK laid its chain along</b>, and the handles that shape it — Unreal's
 * {@code SplineIKEditMode} draws the same two things.
 *
 * <p>The one gizmo on this line that is not optional. Every other solver's result can be read off
 * the bones themselves; here the <b>curve</b> is the thing being authored, the bones only follow
 * it, and a handle dragged with no curve drawn is a number typed blind.
 */
public class SplineIkGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.spline_ik";

    private static final int CURVE = 0xFFFFC85A;
    private static final int HANDLE = 0xFFFF5AC8;
    private static final int CHAIN = 0xFF8CFF5A;
    private static final float CROSS = 0.05f;
    /** Line segments per curve segment — enough that a bend reads as a curve and not a polygon. */
    private static final int STEPS = 12;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<SplineIkNode> nodes = instance.nodesOf(SplineIkNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> curve = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> handles = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> chain = new ArrayList<>();
        for (SplineIkNode node : nodes) {
            SplineIkNode.Bound bound = node.bound(instance);
            if (!bound.hasSolved() || bound.boneCount() < 2) {
                continue;
            }
            Spline spline = bound.spline();
            if (spline.count() >= 2) {
                int steps = (spline.count() - 1) * STEPS;
                Vector3f previous = spline.eval(0f, new Vector3f());
                for (int i = 1; i <= steps; i++) {
                    Vector3f at = spline.eval(spline.totalParam() * i / steps, new Vector3f());
                    curve.add(new Pair<>(previous, at));
                    previous = new Vector3f(at);
                }
                for (int i = 0; i < spline.count(); i++) {
                    cross(handles, spline.point(i));
                }
            }
            Vector3f previousBone = bound.bonePosition(0, new Vector3f());
            for (int i = 1; i < bound.boneCount(); i++) {
                Vector3f at = bound.bonePosition(i, new Vector3f());
                chain.add(new Pair<>(previousBone, at));
                previousBone = new Vector3f(at);
            }
        }
        if (curve.isEmpty() && chain.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, curve, CURVE);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, handles, HANDLE);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, chain, CHAIN);
        context.poseStack().popPose();
    }

    private static void cross(List<Pair<Vector3f, Vector3f>> into, Vector3f at) {
        into.add(new Pair<>(new Vector3f(at).sub(CROSS, 0f, 0f), new Vector3f(at).add(CROSS, 0f, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, CROSS, 0f), new Vector3f(at).add(0f, CROSS, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, 0f, CROSS), new Vector3f(at).add(0f, 0f, CROSS)));
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

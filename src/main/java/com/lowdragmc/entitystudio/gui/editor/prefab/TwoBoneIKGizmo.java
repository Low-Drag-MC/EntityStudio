package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.TwoBoneIKNode;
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
 * <b>What a Two Bone IK solved</b>: the limb's three joints as a triangle, and a line from each to
 * the joint target — Unreal's {@code FAnimNode_TwoBoneIK::ConditionalDebugDraw}, which draws the
 * triangle filled and the three red lines. Ours is the outline; the plane the triangle lies in is
 * what the joint target decides, and the picture says which way the knee will go before it does.
 *
 * <p>Registered against the blueprint like {@link AnimDynamicsGizmo}; drawn from the node's own
 * cache of the solve, so it is the solve and not a re-reading of the final pose.
 */
public class TwoBoneIKGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.two_bone_ik";

    private static final int LIMB = 0xFFFFC83C;
    private static final int TARGET = 0xFFFF5A5A;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<TwoBoneIKNode> nodes = instance.nodesOf(TwoBoneIKNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> limb = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> target = new ArrayList<>();
        for (TwoBoneIKNode node : nodes) {
            var solved = node.solved(instance);
            if (!solved.hasSolved()) {
                continue;
            }
            Vector3f root = solved.cachedJoint(0, new Vector3f());
            Vector3f joint = solved.cachedJoint(1, new Vector3f());
            Vector3f end = solved.cachedJoint(2, new Vector3f());
            Vector3f jointTarget = solved.cachedJointTarget(new Vector3f());
            limb.add(new Pair<>(root, joint));
            limb.add(new Pair<>(joint, end));
            limb.add(new Pair<>(end, root));
            target.add(new Pair<>(new Vector3f(root), jointTarget));
            target.add(new Pair<>(new Vector3f(joint), new Vector3f(jointTarget)));
            target.add(new Pair<>(new Vector3f(end), new Vector3f(jointTarget)));
        }
        if (limb.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, limb, LIMB);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, target, TARGET);
        context.poseStack().popPose();
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

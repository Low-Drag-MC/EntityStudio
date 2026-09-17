package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CcdIkNode;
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
 * <b>What a CCDIK solved</b>: the chain it turned and a cross at the effector — Unreal keeps the
 * same thing in {@code FAnimNode_CCDIK::DebugLines}.
 *
 * <p>A different colour from {@link FabrikGizmo}'s on purpose. The two nodes do the same job with
 * different feels, and a rig can carry both; a debug view that drew them alike would make "which
 * of my two solvers moved this" unanswerable at a glance.
 */
public class CcdIkGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.ccdik";

    private static final int CHAIN = 0xFF5AC8FF;
    private static final int EFFECTOR = 0xFFFF5A5A;
    private static final float CROSS = 0.06f;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<CcdIkNode> nodes = instance.nodesOf(CcdIkNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> chain = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> effector = new ArrayList<>();
        for (CcdIkNode node : nodes) {
            CcdIkNode.Bound bound = node.bound(instance);
            if (bound.boneCount() < 2) {
                continue;
            }
            Vector3f previous = bound.bonePosition(0, new Vector3f());
            for (int i = 1; i < bound.boneCount(); i++) {
                Vector3f at = bound.bonePosition(i, new Vector3f());
                chain.add(new Pair<>(previous, at));
                previous = new Vector3f(at);
            }
            Vector3f goal = bound.effector(new Vector3f());
            effector.add(new Pair<>(new Vector3f(goal).sub(CROSS, 0f, 0f), new Vector3f(goal).add(CROSS, 0f, 0f)));
            effector.add(new Pair<>(new Vector3f(goal).sub(0f, CROSS, 0f), new Vector3f(goal).add(0f, CROSS, 0f)));
            effector.add(new Pair<>(new Vector3f(goal).sub(0f, 0f, CROSS), new Vector3f(goal).add(0f, 0f, CROSS)));
        }
        if (chain.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, chain, CHAIN);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, effector, EFFECTOR);
        context.poseStack().popPose();
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

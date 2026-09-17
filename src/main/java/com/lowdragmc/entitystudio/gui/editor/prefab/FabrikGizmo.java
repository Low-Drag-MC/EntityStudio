package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FabrikNode;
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
 * <b>What a FABRIK solved</b>: the chain it moved, joint by joint, and a cross where the effector
 * was — Unreal's {@code FAnimNode_Fabrik::ConditionalDebugDraw}, which draws the same two things.
 *
 * <p>Worth drawing because a chain solver's failures all look alike from the outside: a chain that
 * did not reach, a chain that reached with the wrong bones (the root named too far up), and a chain
 * that never ran at all produce the same "my tail is not doing anything". The line shows which
 * bones the node owns, and the cross shows what it was aiming at.
 */
public class FabrikGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.fabrik";

    private static final int CHAIN = 0xFF8CFF5A;
    private static final int EFFECTOR = 0xFFFF5A5A;
    private static final float CROSS = 0.06f;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<FabrikNode> nodes = instance.nodesOf(FabrikNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> chain = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> effector = new ArrayList<>();
        for (FabrikNode node : nodes) {
            FabrikNode.Bound bound = node.bound(instance);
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

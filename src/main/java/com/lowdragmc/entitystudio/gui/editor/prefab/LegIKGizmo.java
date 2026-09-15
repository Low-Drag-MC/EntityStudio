package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LegIKNode;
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
 * <b>What a Leg IK solved</b>: each leg's joints joined foot to hip, and a small cross on the IK
 * foot the leg was bent onto — Unreal's {@code DrawDebugLeg} and the sphere it draws at the IK
 * foot ({@code a.AnimNode.LegIK.Debug}). A leg the node dropped (too few joints) draws nothing,
 * which is itself the diagnosis.
 */
public class LegIKGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.leg_ik";

    private static final int LEG = 0xFF6AFF6A;
    private static final int GOAL = 0xFFFF5A5A;
    private static final float CROSS = 0.05f;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<LegIKNode> nodes = instance.nodesOf(LegIKNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> legs = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> goals = new ArrayList<>();
        for (LegIKNode node : nodes) {
            var bound = node.bound(instance);
            for (int i = 0; i < bound.legCount(); i++) {
                var leg = bound.leg(i);
                if (leg.numBones() == 0) {
                    continue;
                }
                for (int link = 0; link < leg.numBones() - 1; link++) {
                    legs.add(new Pair<>(leg.position(link, new Vector3f()), leg.position(link + 1, new Vector3f())));
                }
                Vector3f goal = leg.ikFoot(new Vector3f());
                goals.add(new Pair<>(new Vector3f(goal).sub(CROSS, 0f, 0f), new Vector3f(goal).add(CROSS, 0f, 0f)));
                goals.add(new Pair<>(new Vector3f(goal).sub(0f, CROSS, 0f), new Vector3f(goal).add(0f, CROSS, 0f)));
                goals.add(new Pair<>(new Vector3f(goal).sub(0f, 0f, CROSS), new Vector3f(goal).add(0f, 0f, CROSS)));
            }
        }
        if (legs.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, legs, LEG);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, goals, GOAL);
        context.poseStack().popPose();
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

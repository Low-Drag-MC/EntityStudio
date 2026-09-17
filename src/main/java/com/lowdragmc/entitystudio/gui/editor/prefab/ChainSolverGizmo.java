package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SolvedChain;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * <b>What a point-reaching chain solver did</b>: the chain it moved, and a cross where the effector
 * was — Unreal draws the same two things from {@code FAnimNode_Fabrik::ConditionalDebugDraw} and
 * {@code FAnimNode_CCDIK::DebugLines}.
 *
 * <p>One class for FABRIK and CCDIK, in different colours. They answer the same three questions
 * ({@link SolvedChain}) and were previously two files identical but for a colour constant — the
 * kind of pair where a fix lands in one and not the other.
 *
 * <p>Worth drawing at all because a chain solver's failures look alike from outside: a chain that
 * did not reach, one that reached with the wrong bones (the root named too far up), and one that
 * never ran produce the same "my tail is not doing anything". The line says which bones the node
 * owns; the cross says what it was aiming at.
 */
public class ChainSolverGizmo<N extends AnimNode> implements IComponentGizmo<AnimationBlueprintComponent> {

    private static final int EFFECTOR = 0xFFFF5A5A;
    private static final float CROSS = 0.06f;

    private final String kind;
    private final Class<N> nodeType;
    private final BiFunction<N, AnimGraphInstance, SolvedChain> boundOf;
    private final int chainColour;

    public ChainSolverGizmo(String kind, Class<N> nodeType,
                            BiFunction<N, AnimGraphInstance, SolvedChain> boundOf, int chainColour) {
        this.kind = kind;
        this.nodeType = nodeType;
        this.boundOf = boundOf;
        this.chainColour = chainColour;
    }

    public String kind() {
        return kind;
    }

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<N> nodes = instance.nodesOf(nodeType);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> chain = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> effector = new ArrayList<>();
        for (N node : nodes) {
            SolvedChain bound = boundOf.apply(node, instance);
            // ⚠️ hasEvaluated, not boneCount: the bone count is set at bind time and never cleared,
            // so gating on it alone kept drawing the last solved chain for as long as the node was
            // switched off — a debug view showing a pose that is not in the pose.
            if (bound == null || !bound.hasEvaluated() || bound.boneCount() < 2) {
                continue;
            }
            Vector3f previous = bound.bonePosition(0, new Vector3f());
            for (int i = 1; i < bound.boneCount(); i++) {
                Vector3f at = bound.bonePosition(i, new Vector3f());
                chain.add(new Pair<>(previous, at));
                previous = new Vector3f(at);
            }
            GizmoLines.cross(effector, bound.effector(new Vector3f()), CROSS);
        }
        if (chain.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, chain, chainColour);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, effector, EFFECTOR);
        context.poseStack().popPose();
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

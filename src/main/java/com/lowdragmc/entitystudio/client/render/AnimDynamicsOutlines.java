package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animdynamics.ChainOutline;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The Anim Dynamics chains, drawn in the world under F3+B: every body's box and the arm to the joint it hangs off, as
 * the editor's gizmo draws them ({@link ChainOutline} builds both).
 *
 * <p>A physics chain is the one part of a pose you cannot check by looking at the character: the mesh is skinned over
 * it, so a chain of the wrong length, off the wrong bone, in the wrong space or not running at all gives a model that
 * looks plausible and moves wrongly. The editor's preview shows chains, but a chain only misbehaves once it is on a
 * body being carried around, which the editor does not have.
 *
 * <p>The simulated chain, not the animated one: these boxes are where the solver put the bodies this frame. A chain
 * that has snapped back to the animation shows here as the bind pose.
 *
 * <p>Read live, from the render thread. The chain is stepped on a worker, so a body may be drawn from a half-updated
 * position for one frame, the same trade the editor's gizmo makes. Nothing here writes or samples: it reads positions
 * the solver already computed rather than asking a bone or a collider where it is, which must never happen off the
 * game thread.
 */
public final class AnimDynamicsOutlines {

    /**
     * A strong blue: none of the collider colours, and not the sky. A chain shares the screen with the hit volumes
     * under the same switch but answers a different question ("is it simulated, and where"), so it gets its own
     * colour.
     *
     * <p>Not the editor's unselected-chain {@code 0xFF7FB8FF}: the editor's viewport is dark, the world has a sky, and
     * pale blue lines over pale blue sky are invisible to a person and indistinguishable to the pixel assertion meant
     * to prove they were drawn.
     */
    public static final int CHAIN = 0xFF3C7CFF;

    private AnimDynamicsOutlines() {}

    /** Every chain on every tracked entity of the client's level, in level space. */
    public static void draw(
            PoseStack poseStack, VertexConsumer buffer, Vec3 camera, Minecraft minecraft, float partialTicks) {
        if (minecraft.level == null) {
            return;
        }
        Matrix4f pose = poseStack.last().pose();
        Matrix4f modelToWorld = new Matrix4f();
        List<AnimationBlueprintComponent> graphs = new ArrayList<>();
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity host = runtime.entity();
            if (host == null || !host.isAlive()) {
                continue;
            }
            for (PrefabInstance tree : runtime.all()) {
                graphs.clear();
                tree.root().getComponentsInChildren(AnimationBlueprintComponent.class, graphs);
                for (AnimationBlueprintComponent graph : graphs) {
                    drawChains(pose, buffer, camera, tree, graph, modelToWorld, partialTicks);
                }
            }
        }
    }

    private static void drawChains(
            Matrix4f pose,
            VertexConsumer buffer,
            Vec3 camera,
            PrefabInstance tree,
            AnimationBlueprintComponent graph,
            Matrix4f modelToWorld,
            float partialTicks) {
        AnimGraphInstance instance = graph.instance();
        if (instance == null || instance.animDynamicsNodes().isEmpty()) {
            return;
        }
        ESObject rig = graph.poseRoot();
        if (rig == null) {
            return;
        }
        // The same composition the simulation's game-thread half makes
        // (AnimationBlueprintComponent.preUpdateAnimDynamics): the host's place in the world at this
        // frame's partial tick, then the rig's place inside its prefab. Built here rather than read off
        // the component, which holds the last frame the chain stepped in; a drawing a frame behind its
        // body is exactly the artefact this view is for finding.
        tree.hostToWorld(modelToWorld, partialTicks);
        modelToWorld.mul(rig.transform().localToWorld());

        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (AnimDynamicsNode node : instance.animDynamicsNodes()) {
            AnimDynamicsSim sim = node.sim(instance);
            AnimDynamicsChain chain = sim == null ? null : sim.chain();
            if (chain == null || !chain.isBuilt()) {
                continue;
            }
            for (float[] line : ChainOutline.edges(chain, sim.simToModel())) {
                modelToWorld.transformPosition(from.set(line[0], line[1], line[2]));
                modelToWorld.transformPosition(to.set(line[3], line[4], line[5]));
                ColliderOutlines.segment(
                        buffer,
                        pose,
                        new Vector3f(
                                (float) (from.x - camera.x), (float) (from.y - camera.y), (float) (from.z - camera.z)),
                        new Vector3f((float) (to.x - camera.x), (float) (to.y - camera.y), (float) (to.z - camera.z)),
                        CHAIN);
            }
        }
    }
}

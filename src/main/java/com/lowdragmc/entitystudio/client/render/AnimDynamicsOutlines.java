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
 * <b>The Anim Dynamics chains, drawn in the world under F3+B</b> — every body's box and the arm to the
 * joint it hangs off, exactly as the editor's gizmo draws them ({@link ChainOutline} builds both).
 *
 * <h2>Why it is worth a debug view at all</h2>
 *
 * <p>A physics chain is the one part of a pose you cannot check by looking at the character: the mesh
 * is skinned over it, so a chain that is the wrong length, hung off the wrong bone, simulated in the
 * wrong space or quietly not running at all produces a model that looks <i>plausible</i> and moves
 * wrongly. The editor's preview has had this since the chains were written; a running game had
 * nothing, and a chain only misbehaves once it is on a body that is being carried around — which is
 * exactly what the editor has not got.
 *
 * <p>⚠️ <b>The simulated chain, not the animated one.</b> These boxes are where the solver actually put
 * the bodies this frame, so the drawing is the answer rather than a second description of the question.
 * A chain that has snapped back to the animation shows it here as a picture of the bind pose.
 *
 * <p>⚠️⚠️ <b>Read live, from the render thread.</b> The chain is stepped on a worker, so a body may be
 * drawn from a half-updated position for one frame — the same trade the editor's gizmo has always made.
 * Nothing here writes, and nothing here <i>samples</i>: it reads positions the solver already computed
 * rather than asking a bone or a collider where it is, which is the thing that must never happen off
 * the game thread.
 */
public final class AnimDynamicsOutlines {

    /**
     * A strong blue: not any of the collider colours, and <b>not the sky</b>.
     *
     * <p>A chain shares the screen with the hit volumes under the same switch, and the one question this
     * answers — "is my tail actually being simulated, and where" — is not a question about hitting
     * anything, so it gets a colour of its own.
     *
     * <p>⚠️ The editor draws an unselected chain in {@code 0xFF7FB8FF}, and this is deliberately not
     * that: the editor's viewport has a dark background, the world has a <b>sky</b>, and pale blue lines
     * over pale blue sky are invisible to a person and — worse — indistinguishable to the pixel
     * assertion that is supposed to prove they were drawn.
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
        // ⚠️ The same composition the simulation's own game-thread half makes
        // (AnimationBlueprintComponent.preUpdateAnimDynamics): the host's place in the world at this
        // frame's partial tick, then the rig's place inside its prefab. Built here rather than read off
        // the component because that one is the state of the LAST frame the chain stepped in, and a
        // drawing a frame behind the body it is on is exactly the artefact this view is for finding.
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

package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementOutline;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Foot Placement drawn on a body in the world, under F3+B</b> — the same picture the blueprint
 * editor's gizmo draws, from the same geometry ({@link FootPlacementOutline}).
 *
 * <h2>Why the world needs its own</h2>
 *
 * <p>The editor's preview stands a character on a flat plane, and a flat plane is the one surface
 * where foot placement has nothing to do. Every question an author actually has — is the trace
 * finding that slab, is this foot planted or skating, is the pelvis being pulled down, is the node
 * running at all on this body — is a question about a body on real ground, and until this there was
 * no way to see any of it outside a log.
 *
 * <p>The colours are the gizmo's, deliberately: <b>blue</b> is the pose as the animation had it
 * (the FK feet and the FK pelvis), the IK foot is <b>red planted / orange replanted / green
 * free</b>, the line under each foot drops to its plant plane, and the circles on that plane are
 * the radii that decide when a planted foot lets go. The extra one the editor has no use for is
 * the <b>green square flat on the ground</b>: where that leg's probe hit the world. A foot with no
 * square under it is a foot the trace found nothing for, which is a different fault from a foot the
 * solver chose not to move.
 *
 * <p>⚠️ Read live from the render thread, like the physics chains beside it: the pose is evaluated
 * on a worker, so a frame may be drawn half-updated. Nothing here writes, and nothing samples the
 * world — it reads values the node already computed.
 */
public final class FootPlacementOutlines {

    /** The gizmo's colours, so one debug view can be learnt and read in both places. */
    public static final int FK = 0xFF5A8CFF;
    public static final int PLANTED = 0xFFFF5A5A;
    public static final int REPLANTED = 0xFFFFA040;
    public static final int UNPLANTED = 0xFF6AFF6A;

    private FootPlacementOutlines() {
    }

    public static int colourOf(FootPlacementOutline.Part part) {
        return switch (part) {
            case FK -> FK;
            case PLANTED -> PLANTED;
            case REPLANTED -> REPLANTED;
            case UNPLANTED -> UNPLANTED;
        };
    }

    /** Every foot placement on every tracked entity of the client's level. */
    public static void draw(PoseStack poseStack, VertexConsumer buffer, Vec3 camera, Minecraft minecraft,
                            float partialTicks) {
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
                    drawGraph(pose, buffer, camera, tree, graph, modelToWorld, partialTicks);
                }
            }
        }
    }

    private static void drawGraph(Matrix4f pose, VertexConsumer buffer, Vec3 camera, PrefabInstance tree,
                                  AnimationBlueprintComponent graph, Matrix4f modelToWorld,
                                  float partialTicks) {
        AnimGraphInstance instance = graph.instance();
        if (instance == null) {
            return;
        }
        List<FootPlacementNode> nodes = instance.nodesOf(FootPlacementNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        ESObject rig = graph.poseRoot();
        if (rig == null) {
            return;
        }
        // the same composition the physics chains beside this one make: the host's place in the
        // world at this frame's partial tick, then the rig's place inside its prefab
        tree.hostToWorld(modelToWorld, partialTicks);
        modelToWorld.mul(rig.transform().localToWorld());
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (FootPlacementNode node : nodes) {
            FootPlacementNode.Bound bound = node.bound(instance);
            if (bound == null) {
                continue;
            }
            FootPlacementOutline.edges(node, bound, (part, line) -> {
                modelToWorld.transformPosition(from.set(line[0], line[1], line[2]));
                modelToWorld.transformPosition(to.set(line[3], line[4], line[5]));
                segment(buffer, pose, camera, from, to, colourOf(part));
            });
            // …and the probe hits, which are already in the world's own frame
            FootPlacementOutline.ground(bound, (part, line) -> {
                from.set(line[0], line[1], line[2]);
                to.set(line[3], line[4], line[5]);
                segment(buffer, pose, camera, from, to, colourOf(part));
            });
        }
    }

    private static void segment(VertexConsumer buffer, Matrix4f pose, Vec3 camera, Vector3f from,
                                Vector3f to, int colour) {
        ColliderOutlines.segment(buffer, pose,
                new Vector3f((float) (from.x - camera.x), (float) (from.y - camera.y),
                        (float) (from.z - camera.z)),
                new Vector3f((float) (to.x - camera.x), (float) (to.y - camera.y),
                        (float) (to.z - camera.z)),
                colour);
    }
}

package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.ModelPass;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.gui.editor.physics.BodyLines;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.minebox3d.physics.Body;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * A Rigid Body node's bodies and joints where the simulation has them (doc 56 §18). Unreal draws them in Persona's
 * viewport over the previewed rig while the node is selected ({@code UAnimGraphNode_RigidBody::Draw}): the simulated
 * bodies in one colour, the ones following the animation in another, each joint as the arms from its two bodies to where
 * it holds them. Like {@link AnimDynamicsGizmo}, registered against the blueprint, and drawn in a blueprint's preview only
 * while a Rigid Body node is selected there (Show All draws it always; a viewport with no graph draws it always).
 *
 * <p>The bodies' outlines come from the GPU ({@link BodyLines}), drawn at once; the joints' arms after them, with the other
 * gizmos, so they stay on top.
 */
public class RigidBodyGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.rigid_body";
    /** What a blueprint's preview is told as its focus while a Rigid Body node is selected ({@code GizmoContext.chainFocus}) */
    public static final String FOCUS = "es:rigid_body";

    private static final int SIMULATED = 0xFFFFA040;
    private static final int KINEMATIC = 0xFF5AB4FF;
    private static final int JOINT = 0xFFFFF27A;

    private final BodyLines lines = new BodyLines();
    private final ModelPass.Queue kept = new ModelPass.Queue();
    /** This frame's segments written out, six floats and a colour each: the joints', and the bodies' where none are kept */
    private final FloatArrayList segments = new FloatArrayList();

    private final IntArrayList colours = new IntArrayList();
    private final Matrix4d place = new Matrix4d(), worldToModel = new Matrix4d();
    private final Vector3d at = new Vector3d();
    private final Quaternionf turn = new Quaternionf();
    private final Quaterniond turnD = new Quaterniond();
    private final Matrix4f inOwner = new Matrix4f();
    private Matrix4f[] frames = new Matrix4f[0];

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        String focus = context.chainFocus();
        if (instance == null || !ComponentGizmos.showAll(KIND) && focus != null && !FOCUS.equals(focus)) {
            return;
        }
        MultiBufferSource.BufferSource batched =
                context.bufferSource() instanceof MultiBufferSource.BufferSource source ? source : null;
        // the owner's space is on the stack: the model's, the frame the simulation's places are brought back into
        PoseStack.Pose pose = context.poseStack().last();
        segments.clear();
        colours.clear();
        collect(instance, pose.pose(), batched != null);
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            collect(layer, pose.pose(), batched != null);
        }
        if (batched != null && !kept.isEmpty()) {
            batched.endBatch();
            kept.flush(ESRenderTypes.gizmoLines());
        }
        if (!segments.isEmpty()) {
            VertexConsumer out = context.lines();
            float[] s = segments.elements();
            for (int i = 0; i < colours.size(); i++) {
                int o = i * 6, colour = colours.getInt(i);
                float dx = s[o + 3] - s[o], dy = s[o + 4] - s[o + 1], dz = s[o + 5] - s[o + 2];
                float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (length < 1e-6f) {
                    continue;
                }
                out.addVertex(pose, s[o], s[o + 1], s[o + 2])
                        .setColor(colour)
                        .setNormal(pose, dx / length, dy / length, dz / length);
                out.addVertex(pose, s[o + 3], s[o + 4], s[o + 5])
                        .setColor(colour)
                        .setNormal(pose, dx / length, dy / length, dz / length);
            }
        }
    }

    private void collect(AnimGraphInstance instance, Matrix4f pose, boolean keep) {
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            if (!(node.solver(instance) instanceof RigidBodySimulation sim) || sim.bodies() == null) {
                continue;
            }
            PhysicsAssetInstance bodies = sim.bodies();
            AffineInverse.invert(sim.modelToWorld(worldToModel));
            if (frames.length < bodies.bodyCount()) {
                frames = new Matrix4f[bodies.bodyCount()];
            }
            for (int i = 0; i < bodies.bodyCount(); i++) {
                Body body = bodies.body(i);
                if (!body.isValid()) {
                    frames[i] = null;
                    continue;
                }
                body.position(at);
                body.rotation(turn);
                worldToModel.mul(place.translation(at).rotate(turnD.set(turn)), place);
                if (frames[i] == null) {
                    frames[i] = new Matrix4f();
                }
                frames[i].set(place);
                int colour = bodies.isSimulating(i) ? SIMULATED : KINEMATIC;
                if (keep) {
                    lines.body(bodies, i, pose.mul(frames[i], inOwner), colour, kept);
                } else {
                    lines.body(
                            bodies, i, frames[i], (ax, ay, az, bx, by, bz) -> segment(ax, ay, az, bx, by, bz, colour));
                }
            }
            lines.joints(bodies, frames, (ax, ay, az, bx, by, bz) -> segment(ax, ay, az, bx, by, bz, JOINT));
        }
    }

    private void segment(float ax, float ay, float az, float bx, float by, float bz, int colour) {
        segments.add(ax);
        segments.add(ay);
        segments.add(az);
        segments.add(bx);
        segments.add(by);
        segments.add(bz);
        colours.add(colour);
    }

    /** Nothing to click: the bodies move every frame (as {@link AnimDynamicsGizmo}'s chain). */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.gui.editor.physics.BodyLines;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A Rigid Body node's bodies and joints where the simulation has them</b> (doc 56 §18) — Unreal draws them in Persona's
 * viewport over the previewed rig while the node is selected ({@code UAnimGraphNode_RigidBody::Draw}): the simulated
 * bodies in one colour, the ones following the animation in another, each joint as the arms from its two bodies to where
 * it holds them. Like {@link AnimDynamicsGizmo}, registered against the blueprint, and drawn in a blueprint's preview only
 * while a Rigid Body node is selected there (Show All draws it always; a viewport with no graph draws it always).
 */
public class RigidBodyGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.rigid_body";
    /** What a blueprint's preview is told as its focus while a Rigid Body node is selected ({@code GizmoContext.chainFocus}) */
    public static final String FOCUS = "es:rigid_body";

    private static final int SIMULATED = 0xFFFFA040;
    private static final int KINEMATIC = 0xFF5AB4FF;
    private static final int JOINT = 0xFFFFF27A;

    private final BodyLines lines = new BodyLines();

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        String focus = context.chainFocus();
        if (instance == null || !ComponentGizmos.showAll(KIND) && focus != null && !FOCUS.equals(focus)) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> simulated = new ArrayList<>(), kinematic = new ArrayList<>(), joints = new ArrayList<>();
        collect(instance, simulated, kinematic, joints);
        for (AnimGraphInstance layer : instance.linkedInstances()) {
            collect(layer, simulated, kinematic, joints);
        }
        // the owner's space is on the stack: the model's, the frame the simulation's places are brought back into
        if (!kinematic.isEmpty()) {
            RenderBufferUtils.drawEdges(context.poseStack(), context.lines(), kinematic, KINEMATIC);
        }
        if (!simulated.isEmpty()) {
            RenderBufferUtils.drawEdges(context.poseStack(), context.lines(), simulated, SIMULATED);
        }
        if (!joints.isEmpty()) {
            RenderBufferUtils.drawEdges(context.poseStack(), context.lines(), joints, JOINT);
        }
    }

    private void collect(AnimGraphInstance instance, List<Pair<Vector3f, Vector3f>> simulated,
                         List<Pair<Vector3f, Vector3f>> kinematic, List<Pair<Vector3f, Vector3f>> joints) {
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            if (!(node.solver(instance) instanceof RigidBodySimulation sim) || sim.bodies() == null) {
                continue;
            }
            PhysicsAssetInstance bodies = sim.bodies();
            Matrix4d worldToModel = sim.modelToWorld(new Matrix4d()).invertAffine();
            Matrix4d place = new Matrix4d();
            Vector3d at = new Vector3d();
            Quaternionf turn = new Quaternionf();
            Matrix4f[] frames = new Matrix4f[bodies.bodyCount()];
            for (int i = 0; i < bodies.bodyCount(); i++) {
                Body body = bodies.body(i);
                if (!body.isValid()) {
                    continue;
                }
                body.position(at);
                body.rotation(turn);
                frames[i] = new Matrix4f(worldToModel.mul(place.translation(at).rotate(new Quaterniond(turn)), place));
                List<Pair<Vector3f, Vector3f>> into = bodies.isSimulating(i) ? simulated : kinematic;
                lines.body(bodies, i, frames[i], (ax, ay, az, bx, by, bz) ->
                        into.add(new Pair<>(new Vector3f(ax, ay, az), new Vector3f(bx, by, bz))));
            }
            lines.joints(bodies, frames, (ax, ay, az, bx, by, bz) ->
                    joints.add(new Pair<>(new Vector3f(ax, ay, az), new Vector3f(bx, by, bz))));
        }
    }

    /** Nothing to click: the bodies move every frame (as {@link AnimDynamicsGizmo}'s chain). */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

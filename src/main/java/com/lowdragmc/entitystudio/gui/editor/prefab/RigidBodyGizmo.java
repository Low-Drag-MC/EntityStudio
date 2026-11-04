package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.gui.editor.physics.ShapeTessellation;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
    /** Half the cross a joint's anchor is marked with, blocks */
    private static final float ANCHOR = 0.03f;

    /** By shape object; a re-saved asset is new shapes, and the cache is dropped when it outgrows a few assets' worth */
    private final Map<PhysicsShape, ShapeTessellation> meshes = new IdentityHashMap<>();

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
        if (meshes.size() > 512) {
            meshes.clear();
        }
        for (RigidBodyNode node : instance.nodesOf(RigidBodyNode.class)) {
            if (!(node.solver(instance) instanceof RigidBodySimulation sim) || sim.bodies() == null) {
                continue;
            }
            PhysicsAssetInstance bodies = sim.bodies();
            Matrix4d worldToModel = sim.modelToWorld(new Matrix4d()).invertAffine();
            Matrix4d place = new Matrix4d();
            Vector3d at = new Vector3d();
            Quaternionf turn = new Quaternionf();
            Vector3f a = new Vector3f(), b = new Vector3f();
            for (int i = 0; i < bodies.bodyCount(); i++) {
                Body body = bodies.body(i);
                if (!body.isValid()) {
                    continue;
                }
                body.position(at);
                body.rotation(turn);
                float scale = bodies.bodyScale(i);
                worldToModel.mul(place.translation(at).rotate(new Quaterniond(turn)).scale(scale), place);
                Matrix4f toModel = new Matrix4f(place);
                List<Pair<Vector3f, Vector3f>> into = bodies.isSimulating(i) ? simulated : kinematic;
                for (PhysicsShape shape : bodies.bodySource(i).shapes) {
                    float[] edges = meshes.computeIfAbsent(shape, ShapeTessellation::of).edges;
                    for (int e = 0; e + 5 < edges.length; e += 6) {
                        toModel.transformPosition(edges[e], edges[e + 1], edges[e + 2], a);
                        toModel.transformPosition(edges[e + 3], edges[e + 4], edges[e + 5], b);
                        into.add(new Pair<>(new Vector3f(a), new Vector3f(b)));
                    }
                }
            }
            // ⚠️ the frames from the asset, as the joints were made from them: reading a joint's own goes into the world,
            // which only the thread evaluating the pose may hold
            for (int j = 0; j < bodies.jointCount(); j++) {
                if (bodies.joint(j) == null) {
                    continue;   // broken
                }
                PhysicsConstraint constraint = bodies.jointSource(j);
                int parent = bodies.indexOf(constraint.parentBone), child = bodies.indexOf(constraint.childBone);
                if (parent >= 0 && child >= 0) {
                    arm(bodies.body(parent), new Vector3f(constraint.parentPosition).mul(bodies.bodyScale(parent)),
                            worldToModel, joints);
                    arm(bodies.body(child), new Vector3f(constraint.childPosition).mul(bodies.bodyScale(child)),
                            worldToModel, joints);
                }
            }
        }
    }

    /** A joint's arm from its body to where it holds it, and a cross there, model space. */
    private static void arm(Body body, Vector3f local, Matrix4d worldToModel, List<Pair<Vector3f, Vector3f>> into) {
        Vector3d origin = worldToModel.transformPosition(body.position(new Vector3d()));
        Vector3d anchor = worldToModel.transformPosition(body.toWorld(local.x, local.y, local.z, new Vector3d()));
        Vector3f at = new Vector3f((float) anchor.x, (float) anchor.y, (float) anchor.z);
        into.add(new Pair<>(new Vector3f((float) origin.x, (float) origin.y, (float) origin.z), new Vector3f(at)));
        into.add(new Pair<>(new Vector3f(at).sub(ANCHOR, 0, 0), new Vector3f(at).add(ANCHOR, 0, 0)));
        into.add(new Pair<>(new Vector3f(at).sub(0, ANCHOR, 0), new Vector3f(at).add(0, ANCHOR, 0)));
        into.add(new Pair<>(new Vector3f(at).sub(0, 0, ANCHOR), new Vector3f(at).add(0, 0, ANCHOR)));
    }

    /** Nothing to click: the bodies move every frame (as {@link AnimDynamicsGizmo}'s chain). */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

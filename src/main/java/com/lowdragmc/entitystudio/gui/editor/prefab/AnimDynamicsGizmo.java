package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBody;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What an Anim Dynamics chain looks like in the viewport</b>: every body as its own box, the arm
 * from each to the joint it hangs off, and the shapes it has to miss.
 *
 * <p>The gizmo is the whole of authoring this. A cone angle, a damping and a box are numbers that
 * mean nothing on their own — an author types them, watches the tail, and adjusts. The preview is
 * where that happens, so the preview has to show both what the solver is doing and what it is being
 * kept out of.
 *
 * <p>⚠️ <b>The chain is drawn where the solver has it, not where the animation does.</b> That is the
 * point: the two differ by exactly the amount this feature adds, so a chain drawn from the animated
 * pose would be a picture of the feature being switched off. Unreal's viewport has it both ways —
 * the authored boxes sit on the bones and {@code bPreviewLive} moves them onto the simulation — and
 * the live one is the view worth having by default.
 */
public class AnimDynamicsGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.anim_dynamics";

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF7FB8FF;
    /** The limit spheres, in a colour that reads as "not part of the chain". */
    private static final int LIMIT = 0x80FF7A7A;
    /** As {@code ColliderGizmo}: round enough that its edge is where an author aims. */
    private static final int SEGMENTS = 24;

    /**
     * ⚠️ Registered against the <b>blueprint</b> and not against a component of its own, because a
     * swinging chain is a node in a graph rather than something mounted on an object — see
     * {@code AnimDynamicsNode}. Unreal draws it the same way round: the picture belongs to
     * {@code UAnimGraphNode_AnimDynamics}, in Persona's viewport, over whatever rig the blueprint is
     * previewing. One blueprint may hold several chains and all of them are drawn.
     */
    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null || instance.animDynamicsNodes().isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        // ⚠️⚠️ Drawn in the OWNER's space, which is already on the stack — and NOT stepped down into
        // the rig's root bone. The solver works in model space: the frame the pose source's matrices
        // are in, which is the space of the object carrying the component (ModelPose.computeFrom
        // composes the root joint's own bind transform INTO the matrices, so the root joint is one
        // level below model space, not the same thing as it). This used to multiply the root bone's
        // matrix in on top, and the import bakes the facing flip and the fit into exactly that
        // joint — so the whole chain was drawn turned round by the root's 180° and sat on the fox's
        // chest instead of its tail. Same frame as AnimDynamicsSim measures in; see
        // AnimationBlueprintComponent.preUpdateAnimDynamics for the same mistake avoided there.
        context.poseStack().last().pose().mul(chainFrame(component, owner));
        for (AnimDynamicsNode node : instance.animDynamicsNodes()) {
            AnimDynamicsSim sim = node.sim(instance);
            AnimDynamicsChain chain = sim.chain();
            if (chain.isBuilt() && chain.bodyCount() > 0) {
                RenderBufferUtils.drawEdges(context.poseStack(), buffer,
                        chainEdges(chain, sim.simToModel()), context.selected() ? SELECTED : IDLE);
            }
            List<Pair<Vector3f, Vector3f>> limits =
                    limitEdges(component, node.sphericalLimits(), sim.modelUnitsPerBlock());
            limits.addAll(planeEdges(component, node.planarLimits(), sim.modelUnitsPerBlock()));
            if (!limits.isEmpty()) {
                RenderBufferUtils.drawEdges(context.poseStack(), buffer, limits, LIMIT);
            }
        }
        context.poseStack().popPose();
    }

    /**
     * Nothing to click.
     *
     * <p>⚠️ Not a box on the rig root, which is what this used to be. The chain is where the
     * <i>simulation</i> put it and moves every frame, so a pick shape that followed it would run away
     * from the cursor; and a box at the rig's origin is an invisible click target sitting inside the
     * model, which is the one thing {@link ComponentGizmos} says a gizmo must not be. A blueprint is
     * selected from the Hierarchy, where it is a row with a name.
     */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }

    /**
     * The transform the chain is drawn under, <b>on top of the owner's own</b> — the frame the
     * solver's positions are in.
     *
     * <p>Identity, and a method so that a test can hold the picture to the pose: the chain's last
     * body, put through this and the owner's matrix, must land where the pose has the tip bone. It
     * did not once — this stepped down into the rig's root bone, whose matrix carries the import's
     * facing flip, and the whole chain was drawn on the far side of the animal.
     */
    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {
        return new Matrix4f();
    }

    // ---- the outlines ----

    /** How many lines one body contributes: the twelve edges of its box, and the arm to its joint. */
    public static final int EDGES_PER_BODY = 13;

    /**
     * <b>Every body of the chain as its own box</b>, plus the arm from each body to the joint it
     * hangs off — Unreal's live preview draws exactly these two things
     * ({@code FAnimDynamicsEditMode::Render}: the body's {@code FAnimPhysShape} as wireframe, and a
     * line along {@code LocalPinOffset}).
     *
     * <p>⚠️ The box is the body's OWN — {@code Box Extents}, or what the import fitted to the bone
     * when they are left at zero. It was a fixed three-centimetre cross for a while, which drew the
     * chain's shape but said nothing about the one property the boxes exist for: a link's thickness
     * decides its inertia (how it resists twisting) and how far it stands off a limit, and neither
     * could be seen.
     *
     * @param simToModel the way back from the simulation's space into the model's — identity in
     *                   Component space, and a full affine (scale included) in the others, which is
     *                   why the corners go through it as POSITIONS rather than being rotated by hand
     */
    public static List<Pair<Vector3f, Vector3f>> chainEdges(AnimDynamicsChain chain, Matrix4f simToModel) {
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>();
        Vector3f joint = new Vector3f();
        for (int i = 0; i < chain.bodyCount(); i++) {
            AnimPhysBody body = chain.body(i);
            box(lines, body, simToModel);
            lines.add(new Pair<>(
                    simToModel.transformPosition(new Vector3f(body.position)),
                    simToModel.transformPosition(chain.jointAnchor(i, joint))));
        }
        return lines;
    }

    /** The twelve edges of one body's box, in model space. */
    private static void box(List<Pair<Vector3f, Vector3f>> lines, AnimPhysBody body, Matrix4f simToModel) {
        Vector3f[] corners = new Vector3f[8];
        for (int corner = 0; corner < corners.length; corner++) {
            Vector3f at = new Vector3f(
                    (corner & 1) == 0 ? -body.halfExtents.x : body.halfExtents.x,
                    (corner & 2) == 0 ? -body.halfExtents.y : body.halfExtents.y,
                    (corner & 4) == 0 ? -body.halfExtents.z : body.halfExtents.z);
            body.orientation.transform(at).add(body.position);
            corners[corner] = simToModel.transformPosition(at);
        }
        // one edge per axis per corner, taken only towards the higher corner, which is twelve
        for (int corner = 0; corner < corners.length; corner++) {
            for (int axis = 1; axis <= 4; axis <<= 1) {
                if ((corner & axis) == 0) {
                    lines.add(new Pair<>(new Vector3f(corners[corner]), new Vector3f(corners[corner | axis])));
                }
            }
        }
    }

    /**
     * The limit spheres, where their bones currently have them.
     *
     * <p>Read out of the pose the same way the solver reads them, so a sphere drawn here is the sphere
     * the chain is being kept out of rather than a second description of it.
     */
    private static List<Pair<Vector3f, Vector3f>> limitEdges(AnimationBlueprintComponent component,
                                                             List<AnimPhysSphericalLimit> limits,
                                                             float scale) {
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>();
        Skeleton skeleton = component.poseSkeleton();
        ModelPose pose = component.modelPose();
        Vector3f at = new Vector3f();
        // ⚠️ `scale` is the same one the runtime applies. A gizmo drawn in authored blocks while the
        // solver works in scaled model units would be a picture of a sphere that is not the one doing
        // the work — the worst kind of gizmo, because it looks like the setting is wrong.
        for (AnimPhysSphericalLimit limit : limits) {
            if (!(limit.radius > 0f)) {
                continue;
            }
            at.set(limit.offset).mul(scale);
            String bone = limit.bone.name();
            if (!bone.isEmpty()) {
                if (skeleton == null || pose == null) {
                    continue;
                }
                int joint = skeleton.indexOf(bone);
                if (joint < 0 || joint >= pose.size()) {
                    continue;
                }
                pose.matrix(joint).transformPosition(at);
            }
            float radius = limit.radius * scale;
            circle(lines, radius, at, 0, 2);
            circle(lines, radius, at, 0, 1);
            circle(lines, radius, at, 2, 1);
        }
        return lines;
    }

    /**
     * The limit planes, where their bones currently have them: a square a block across, drawn in
     * the plane, with a short line along the normal so which side the chain is kept on can be seen.
     */
    private static List<Pair<Vector3f, Vector3f>> planeEdges(AnimationBlueprintComponent component,
                                                             List<com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit> planes,
                                                             float scale) {
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>();
        Skeleton skeleton = component.poseSkeleton();
        ModelPose pose = component.modelPose();
        for (var plane : planes) {
            Vector3f at = new Vector3f(plane.offset).mul(scale);
            Vector3f normal = new Vector3f(plane.normal);
            String bone = plane.bone.name();
            if (!bone.isEmpty()) {
                if (skeleton == null || pose == null) {
                    continue;
                }
                int joint = skeleton.indexOf(bone);
                if (joint < 0 || joint >= pose.size()) {
                    continue;
                }
                pose.matrix(joint).transformPosition(at);
                pose.matrix(joint).transformDirection(normal);
            }
            if (!(normal.lengthSquared() > 1.0E-8f)) {
                continue;
            }
            normal.normalize();
            // two axes in the plane: the normal crossed with whichever world axis it is least along
            Vector3f helper = Math.abs(normal.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(1f, 0f, 0f);
            Vector3f u = new Vector3f(normal).cross(helper).normalize().mul(0.5f * scale);
            Vector3f v = new Vector3f(normal).cross(u).normalize().mul(0.5f * scale);
            Vector3f a = new Vector3f(at).add(u).add(v);
            Vector3f b = new Vector3f(at).sub(u).add(v);
            Vector3f c = new Vector3f(at).sub(u).sub(v);
            Vector3f d = new Vector3f(at).add(u).sub(v);
            lines.add(new Pair<>(a, b));
            lines.add(new Pair<>(b, c));
            lines.add(new Pair<>(c, d));
            lines.add(new Pair<>(d, a));
            lines.add(new Pair<>(new Vector3f(at), new Vector3f(at).add(new Vector3f(normal).mul(0.25f * scale))));
        }
        return lines;
    }

    /** One great circle of {@code radius} about {@code at}, in the plane of two axes. */
    private static void circle(List<Pair<Vector3f, Vector3f>> lines, float radius, Vector3f at,
                               int axisA, int axisB) {
        Vector3f previous = null;
        Vector3f first = null;
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = i * 2 * Math.PI / SEGMENTS;
            float[] xyz = new float[3];
            xyz[axisA] = (float) (Math.cos(angle) * radius);
            xyz[axisB] = (float) (Math.sin(angle) * radius);
            Vector3f point = new Vector3f(xyz[0], xyz[1], xyz[2]).add(at);
            if (previous != null) {
                lines.add(new Pair<>(previous, point));
            } else {
                first = point;
            }
            previous = point;
        }
        if (previous != null) {
            lines.add(new Pair<>(previous, first));
        }
    }
}

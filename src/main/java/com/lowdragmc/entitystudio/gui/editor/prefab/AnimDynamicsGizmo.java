package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animdynamics.ChainOutline;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * What an Anim Dynamics chain looks like in the viewport: every body as its own box, the arm from each to the joint
 * it hangs off, and the shapes it has to miss. The gizmo is the whole of authoring this: a cone angle, a damping and a
 * box mean nothing on their own, so the preview has to show both what the solver is doing and what it is kept out
 * of.
 *
 * <p>The chain is drawn where the solver has it, not where the animation does: the two differ by exactly what this
 * feature adds, so a chain drawn from the animated pose would picture the feature switched off. Unreal's viewport has
 * both (the authored boxes on the bones; {@code bPreviewLive} moves them onto the simulation), and the live one is
 * the view worth having by default.
 */
public class AnimDynamicsGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.anim_dynamics";

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF7FB8FF;
    /** The limit spheres, in a colour that reads as "not part of the chain". */
    private static final int LIMIT = 0x80FF7A7A;
    /**
     * The bodies as authored, where the rig has them, for a viewport with no simulation. Its own hue rather than a
     * paler {@link #IDLE}: "where the solver put this" and "where the rig has it" are different pictures, to be told
     * apart without checking whether the preview is running. It also has to be a colour a pixel assertion can find
     * (white matched the checkerboard floor).
     */
    private static final int AUTHORED = 0xFF3CFFC8;
    /** As {@code ColliderGizmo}: round enough that its edge is where an author aims. */
    private static final int SEGMENTS = 24;

    /**
     * Registered against the blueprint and not a component of its own, because a swinging chain is a node in a graph
     * rather than something mounted on an object ({@code AnimDynamicsNode}). Unreal draws it the same way round: the
     * picture belongs to {@code UAnimGraphNode_AnimDynamics}, in Persona's viewport, over whatever rig the blueprint is
     * previewing. One blueprint may hold several chains.
     */
    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null || instance.animDynamicsNodes().isEmpty()) {
            return;
        }
        // Not always every chain: a skirt is twelve, and drawn at once they are a ball of lines over the model they
        // are judged against. A viewport that knows which node is selected draws that one, Show All in the Gizmos
        // menu overrides it, and a viewport with no notion of a selected node (the prefab scene) draws them all.
        boolean all = ComponentGizmos.showAll(KIND);
        String focus = context.chainFocus();
        var buffer = context.lines();
        context.poseStack().pushPose();
        // Drawn in the owner's space, already on the stack, and not stepped down into the rig's root bone. The solver
        // works in model space, the frame the pose source's matrices are in (the object carrying the component);
        // ModelPose.computeFrom composes the root joint's own bind transform into the matrices, so the root joint is
        // one level below model space. Multiplying the root bone's matrix in on top once drew the whole chain turned
        // round by the facing flip the import put in that joint, on the chest instead of the tail. Same frame as
        // AnimDynamicsSim measures in; AnimationBlueprintComponent.preUpdateAnimDynamics avoids the same mistake.
        context.poseStack().last().pose().mul(chainFrame(component, owner));
        for (AnimDynamicsNode node : instance.animDynamicsNodes()) {
            if (!all && focus != null && !focus.equals(node.rootBone())) {
                continue;
            }
            AnimDynamicsSim sim = node.sim(instance);
            AnimDynamicsChain chain = sim.chain();
            if (chain.isBuilt() && chain.bodyCount() > 0) {
                RenderBufferUtils.drawEdges(
                        context.poseStack(),
                        buffer,
                        chainEdges(chain, sim.simToModel()),
                        context.selected() ? SELECTED : IDLE);
            } else {
                // No simulation has run (the prefab editor's document does not play animation,
                // PrefabInstance.forEditor), so draw the bodies as authored: drawing nothing left the limit spheres
                // hanging beside an invisible chain. Unreal has the two views as a switch (bPreviewLive); we fall
                // back rather than ask, since a viewport that cannot simulate has only one to offer.
                RenderBufferUtils.drawEdges(
                        context.poseStack(),
                        buffer,
                        authoredEdges(component, node, sim.modelUnitsPerBlock()),
                        AUTHORED);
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
     * Nothing to click. Not a box on the rig root, as this used to be: the chain is where the simulation put it and
     * moves every frame, so a pick shape following it would run from the cursor, and a box at the rig's origin is an
     * invisible click target inside the model, which {@link ComponentGizmos} says a gizmo must not be. A blueprint is
     * selected from the Hierarchy.
     */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }

    /**
     * The transform the chain is drawn under, on top of the owner's own: the frame the solver's positions are in.
     * Identity, and a method so that a test can hold the picture to the pose: the chain's last body, put through this
     * and the owner's matrix, must land where the pose has the tip bone (see the frame note in {@link #draw}).
     */
    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {
        return new Matrix4f();
    }

    // ---- the outlines ----

    /** How many lines one body contributes: the twelve edges of its box, and the arm to its joint. */
    public static final int EDGES_PER_BODY = ChainOutline.LINES_PER_BODY;

    /**
     * Every body of the chain as its own box, plus the arm from each body to the joint it hangs off: what Unreal's
     * live preview draws ({@code FAnimDynamicsEditMode::Render}: the body's {@code FAnimPhysShape} as wireframe, and a
     * line along {@code LocalPinOffset}).
     *
     * <p>The box is the body's own ({@code Box Extents}, or what the import fitted to the bone when they are zero),
     * not a fixed marker: a link's thickness decides its inertia (how it resists twisting) and how far it stands off a
     * limit, and both have to be seen.
     *
     * @param simToModel the way back from the simulation's space into the model's: identity in Component space, a full
     *                   affine (scale included) in the others, which is why the corners go through it as positions
     *                   rather than being rotated by hand
     */
    public static List<Pair<Vector3f, Vector3f>> chainEdges(AnimDynamicsChain chain, Matrix4f simToModel) {
        // The geometry lives in core (ChainOutline) because the in-world debug view draws the same chain under F3+B,
        // and two copies is how ColliderGizmo and ColliderOutlines came to disagree about a circle's segment count.
        // This end keeps the pairs the editor's line drawer wants.
        List<float[]> segments = ChainOutline.edges(chain, simToModel);
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(segments.size());
        for (float[] segment : segments) {
            lines.add(new Pair<>(
                    new Vector3f(segment[0], segment[1], segment[2]),
                    new Vector3f(segment[3], segment[4], segment[5])));
        }
        return lines;
    }

    /**
     * The chain as the author wrote it, on the bones the pose currently has, for a viewport where nothing steps the
     * solver.
     *
     * <p>Built with {@code AnimDynamicsChain.build} rather than by fitting boxes to bones here: that method is the
     * fitting rule (zero extents mean "fit this bone", the joint offset is half a bone down, the long axis is
     * whichever way the rig runs), and a second copy in the editor would drift from what it describes. It is pure
     * arithmetic over the pose, no stepping, no state. The scratch chain is reused for every node in turn, because the
     * edges are collected immediately and nothing outlives the call.
     */
    public List<Pair<Vector3f, Vector3f>> authoredEdges(
            AnimationBlueprintComponent component, AnimDynamicsNode node, float unitsPerBlock) {
        Skeleton skeleton = component.poseSkeleton();
        ModelPose pose = component.modelPose();
        if (skeleton == null || pose == null || node.bodies().isEmpty()) {
            return List.of();
        }
        node.settings().copyScaledInto(scratchSettings, unitsPerBlock);
        scratchRows.clear();
        for (var row : node.bodies()) {
            scratchRows.add(row.scaled(unitsPerBlock));
        }
        if (!scratch.build(
                skeleton, pose, node.rootBone(), node.tipBone(), scratchSettings.chain, scratchSettings, scratchRows)) {
            return List.of();
        }
        return chainEdges(scratch, IDENTITY);
    }

    private final AnimDynamicsChain scratch = new AnimDynamicsChain();
    private final AnimDynamicsSettings scratchSettings = new AnimDynamicsSettings();
    private final List<AnimPhysBodyDefinition> scratchRows = new ArrayList<>();
    /** The authored chain is built straight into model space, so there is nothing to come back from. */
    private static final Matrix4f IDENTITY = new Matrix4f();

    /**
     * The limit spheres, where their bones currently have them, read out of the pose the way the solver reads them,
     * so a sphere drawn here is the one the chain is kept out of rather than a second description of it.
     */
    private static List<Pair<Vector3f, Vector3f>> limitEdges(
            AnimationBlueprintComponent component, List<AnimPhysSphericalLimit> limits, float scale) {
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>();
        Skeleton skeleton = component.poseSkeleton();
        ModelPose pose = component.modelPose();
        Vector3f at = new Vector3f();
        // `scale` is the one the runtime applies: drawn in authored blocks while the solver works in scaled model
        // units, the sphere shown would not be the one doing the work, and the setting would look wrong.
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
    private static List<Pair<Vector3f, Vector3f>> planeEdges(
            AnimationBlueprintComponent component, List<AnimPhysPlanarLimit> planes, float scale) {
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
    private static void circle(List<Pair<Vector3f, Vector3f>> lines, float radius, Vector3f at, int axisA, int axisB) {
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

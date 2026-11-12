package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ObserveBoneNode;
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
 * <b>Where the observed bone is</b>: a small axis triad on every bone an Observe Bone node in the
 * blueprint is watching — X red, Y green, Z blue, in the bone's own orientation.
 *
 * <p>Unreal parks its transform widget on the bone for the same reason
 * ({@code FObserveBoneEditMode::GetWidgetLocation}): the readout says where the bone is in numbers,
 * and the triad says it in the picture, so "which one is {@code Leg_L} again" is answered by
 * looking. Drawn from the <b>final</b> pose, as Unreal's widget is, rather than from the pose at
 * the node's own point in the graph — a node placed before an IK sees the bone where the animation
 * had it, and the triad shows where it ended up; the difference is the IK, which is what an
 * author put the node there to see.
 *
 * <p>Registered against the blueprint like {@link AnimDynamicsGizmo}, and sized to the bone — a
 * fraction of its length — because model units are not blocks on an imported rig and a fixed size
 * would be a dot on one rig and a fence post on another.
 */
public class ObserveBoneGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.observe_bone";

    private static final int X_AXIS = 0xFFFF5A5A;
    private static final int Y_AXIS = 0xFF6AFF6A;
    private static final int Z_AXIS = 0xFF6A8AFF;
    /** The triad's arm as a fraction of the bone's length. */
    private static final float ARM = 0.4f;
    /** For a bone with no length to measure (a root, a leaf): model units. */
    private static final float FALLBACK_ARM = 0.25f;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        Skeleton skeleton = component.poseSkeleton();
        ModelPose pose = component.modelPose();
        if (instance == null || skeleton == null || pose == null) {
            return;
        }
        List<ObserveBoneNode> nodes = instance.nodesOf(ObserveBoneNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> x = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> y = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> z = new ArrayList<>();
        for (ObserveBoneNode node : nodes) {
            var observed = node.observed(instance);
            int joint = observed.jointIndex();
            if (joint < 0 || joint >= pose.size()) {
                continue;
            }
            Matrix4f bone = pose.matrix(joint);
            float arm = armLength(skeleton, pose, joint);
            Vector3f origin = bone.transformPosition(new Vector3f());
            x.add(new Pair<>(
                    origin,
                    bone.transformDirection(new Vector3f(1f, 0f, 0f))
                            .normalize(arm)
                            .add(origin)));
            y.add(new Pair<>(
                    origin,
                    bone.transformDirection(new Vector3f(0f, 1f, 0f))
                            .normalize(arm)
                            .add(origin)));
            z.add(new Pair<>(
                    origin,
                    bone.transformDirection(new Vector3f(0f, 0f, 1f))
                            .normalize(arm)
                            .add(origin)));
        }
        if (x.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        // ⚠️ The owner's space, not the rig root's: the model pose already composes the root joint's
        // bind transform in — see AnimDynamicsGizmo.chainFrame for the mistake this avoids
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, x, X_AXIS);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, y, Y_AXIS);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, z, Z_AXIS);
        context.poseStack().popPose();
    }

    /** {@link #ARM} of the distance to the parent, or to the first child for a root, or a fixed length for a lone bone. */
    static float armLength(Skeleton skeleton, ModelPose pose, int joint) {
        Vector3f here = pose.matrix(joint).getTranslation(new Vector3f());
        int parent = skeleton.joint(joint).parent();
        if (parent >= 0) {
            float length = pose.matrix(parent).getTranslation(new Vector3f()).distance(here);
            if (length > 1e-4f) {
                return length * ARM;
            }
        }
        for (int i = joint + 1; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() == joint) {
                float length = pose.matrix(i).getTranslation(new Vector3f()).distance(here);
                if (length > 1e-4f) {
                    return length * ARM;
                }
            }
        }
        return FALLBACK_ARM;
    }

    /** Nothing to click — a blueprint is selected from the Hierarchy, as {@link AnimDynamicsGizmo} says. */
    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}

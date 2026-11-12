package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The previewed rig, drawn as lines through the body</b> — one segment per bone from its
 * parent's world position to its own, a small cross at every joint, x-ray.
 *
 * <p>The skeleton editor has always drawn this to show a weight table; the clip and montage
 * editors draw it while a bone is selected in their Skeleton tree, so "which bone did I click" is
 * answered on the model and not only in a list — Unreal's Skeleton Tree highlights the selected
 * bone in the viewport the same way. One drawer, three viewports; the colour rule is the caller's.
 *
 * <p>Mounted through {@code PrefabSceneAdapter.setOverlay}, which flushes what this queues with the
 * depth test <b>off</b>: a rig lives inside its mesh, and a depth-tested skeleton is drawn perfectly
 * and hidden completely. The lines shader reads the vertex normal as the line's direction.
 */
public final class PreviewSkeletonLines {

    /** A bone that is merely there — the skeleton editor's "weight 0" blue, legible against the viewport's dark grey. */
    public static final int BONE_COLOR = 0xFF7C90C8;
    /** The bone the tree is on. */
    public static final int FOCUS_COLOR = 0xFFFFFFFF;
    /** Half-length of a joint marker's arms, in world units. Small enough not to hide a short bone. */
    public static final float MARKER_SIZE = 0.03f;

    private PreviewSkeletonLines() {}

    /** The colour of a joint, by its index in the drawn rig and its name. */
    @FunctionalInterface
    public interface JointColour {
        int of(int joint, String name);
    }

    /** Every bone {@link #BONE_COLOR}, the focused one {@link #FOCUS_COLOR}. */
    public static JointColour focusing(@Nullable String focused) {
        return (joint, name) -> name.equals(focused) ? FOCUS_COLOR : BONE_COLOR;
    }

    /**
     * Draws {@code rig}, with the bones {@code emphasise} names in a heavier line.
     *
     * <p>{@code boneObject} answers the object a joint drives — the driver's baked {@code bones[]} by
     * <b>index</b>, which is the importer's own statement of which object is which joint; matching by
     * name would be a second, guessing answer that disagrees on any rig with two objects of one name.
     * A joint with no object is skipped, and so is the segment to a child of it.
     *
     * <p>⚠️ Colour alone was not enough. The selected bone is white against a blue rig, which reads
     * at a glance on a hand but not on a finger — a one-pixel white line inside a mesh is a
     * one-pixel white line. Unreal draws the selected bone thicker for the same reason, and it is
     * the one thing a viewport can say about a selection that a list cannot.
     */
    public static void draw(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Skeleton rig,
            IntFunction<@Nullable ESObject> boneObject,
            JointColour colour,
            Predicate<String> emphasise) {
        // ⚠️ TWO PASSES, and the second buffer is asked for only after the first one is finished
        // with. A MultiBufferSource.BufferSource has one builder: getBuffer for a second render type
        // ENDS the batch the first one was writing into, so holding both at once crashes the frame
        // with "Not building!" the moment the older consumer is written to again. It did.
        // Where each joint is, once for both passes: each is a child once and a parent many times
        int count = rig.jointCount();
        float[] at = new float[count * 3];
        boolean[] placed = new boolean[count];
        for (int joint = 0; joint < count; joint++) {
            ESObject object = boneObject.apply(joint);
            if (object != null) {
                Vector3f p = object.transform().worldPosition();
                at[joint * 3] = p.x;
                at[joint * 3 + 1] = p.y;
                at[joint * 3 + 2] = p.z;
                placed[joint] = true;
            }
        }
        pass(
                poseStack,
                buffers.getBuffer(com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes.noDepthLines()),
                rig,
                at,
                placed,
                colour,
                name -> !emphasise.test(name));
        pass(
                poseStack,
                buffers.getBuffer(com.lowdragmc.entitystudio.client.render.ESRenderTypes.thickNoDepthLines()),
                rig,
                at,
                placed,
                colour,
                emphasise);
    }

    /** One width's worth of the rig: every joint {@code include} accepts. */
    private static void pass(
            PoseStack poseStack,
            VertexConsumer consumer,
            Skeleton rig,
            float[] at,
            boolean[] placed,
            JointColour colour,
            Predicate<String> include) {
        PoseStack.Pose pose = poseStack.last();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int joint = 0; joint < rig.jointCount(); joint++) {
            if (!placed[joint]) {
                continue;
            }
            String name = rig.joint(joint).name();
            if (!include.test(name)) {
                continue;
            }
            int color = colour.of(joint, name);
            to.set(at[joint * 3], at[joint * 3 + 1], at[joint * 3 + 2]);
            // A marker at every joint, whether or not it has a segment leading to it. Without it the
            // root and every chain tip — the hand, the head, the toes — would have no colour of
            // their own on screen.
            marker(consumer, pose, to, color);
            int parent = rig.joint(joint).parent();
            if (parent < 0 || !placed[parent]) {
                continue; // a root joint has no segment of its own to draw
            }
            from.set(at[parent * 3], at[parent * 3 + 1], at[parent * 3 + 2]);
            // ⚠️ The segment belongs to the CHILD joint, which is what a bone is in the tree: the
            // row an author clicked is the row this segment leads to.
            segment(consumer, pose, from, to, color);
        }
    }

    /** Emphasises one bone by name — what the three Skeleton trees have selected. */
    public static Predicate<String> emphasising(@Nullable String focused) {
        return focused == null || focused.isEmpty() ? name -> false : focused::equals;
    }

    /** A three-axis cross at a joint, so a bone with no segment still has a visible colour. */
    public static void marker(VertexConsumer consumer, PoseStack.Pose pose, Vector3f at, int color) {
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            a.set(at);
            b.set(at);
            a.setComponent(axis, at.get(axis) - MARKER_SIZE);
            b.setComponent(axis, at.get(axis) + MARKER_SIZE);
            segment(consumer, pose, a, b, color);
        }
    }

    /** ⚠️ The lines shader reads the normal as the line DIRECTION — see {@code PreviewGrid.vertex}. */
    public static void segment(VertexConsumer consumer, PoseStack.Pose pose, Vector3f from, Vector3f to, int color) {
        Vector3f direction = new Vector3f(to).sub(from);
        if (direction.lengthSquared() < 1e-12f) {
            return; // two joints at the same place would hand the shader a zero normal
        }
        direction.normalize();
        consumer.addVertex(pose, from.x, from.y, from.z)
                .setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
        consumer.addVertex(pose, to.x, to.y, to.z)
                .setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
    }
}

package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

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

    private PreviewSkeletonLines() {
    }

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
     * Draws {@code rig}. {@code boneObject} answers the object a joint drives — the driver's baked
     * {@code bones[]} by <b>index</b>, which is the importer's own statement of which object is which
     * joint; matching by name would be a second, guessing answer that disagrees on any rig with two
     * objects of one name. A joint with no object is skipped, and so is the segment to a child of it.
     */
    public static void draw(PoseStack poseStack, MultiBufferSource buffers, Skeleton rig,
                            IntFunction<@Nullable ESObject> boneObject, JointColour colour) {
        VertexConsumer consumer = buffers.getBuffer(
                com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes.noDepthLines());
        PoseStack.Pose pose = poseStack.last();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int joint = 0; joint < rig.jointCount(); joint++) {
            ESObject object = boneObject.apply(joint);
            if (object == null) {
                continue;
            }
            int color = colour.of(joint, rig.joint(joint).name());
            to.set(object.transform().worldPosition());
            // A marker at every joint, whether or not it has a segment leading to it. Without it the
            // root and every chain tip — the hand, the head, the toes — would have no colour of
            // their own on screen.
            marker(consumer, pose, to, color);
            int parent = rig.joint(joint).parent();
            if (parent < 0) {
                continue;   // a root joint has no segment of its own to draw
            }
            ESObject parentObject = boneObject.apply(parent);
            if (parentObject == null) {
                continue;
            }
            from.set(parentObject.transform().worldPosition());
            segment(consumer, pose, from, to, color);
        }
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
            return;   // two joints at the same place would hand the shader a zero normal
        }
        direction.normalize();
        consumer.addVertex(pose, from.x, from.y, from.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
        consumer.addVertex(pose, to.x, to.y, to.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
    }

    /**
     * The viewport's "Bones" switch for the scene editor's top bar: on, the rig is drawn while a
     * bone is selected. Read back every tick, so a second control over the same setting would agree.
     */
    public static UIElement toggle(String id, BooleanSupplier shown, Consumer<Boolean> show) {
        Toggle toggle = new Toggle();
        toggle.setText("es.preview.skeleton").setOn(shown.getAsBoolean(), false)
                .setOnToggleChanged(show::accept)
                .setId(id)
                .layout(l -> l.height(14));
        toggle.addEventListener(UIEvents.TICK, e -> toggle.setOn(shown.getAsBoolean(), false));
        toggle.style(style -> style.tooltips(Component.translatable("es.preview.skeleton.tips")));
        return toggle;
    }
}

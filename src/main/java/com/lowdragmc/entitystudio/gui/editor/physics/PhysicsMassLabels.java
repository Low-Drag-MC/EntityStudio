package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * UE's Mass Values: each body's mass written at its centre of mass, facing the camera, readable through the mesh. Sized
 * by distance, so a label far off reads like one near.
 */
final class PhysicsMassLabels {

    /** World units a text pixel takes, per block of the view's half height where the label is */
    private static final float SCALE = 0.0024f;

    private PhysicsMassLabels() {}

    /** @param viewHalfHeight the view's half height in blocks at a point, under either projection */
    static void draw(
            PoseStack poseStack,
            MultiBufferSource buffers,
            PhysicsAsset asset,
            Function<String, Matrix4f> boneWorld,
            Function<Vector3f, Float> viewHalfHeight,
            Set<String> hidden) {
        Font font = Minecraft.getInstance().font;
        // the view's turn undone: text in the camera's plane
        Quaternionf facing = RenderSystem.getModelViewMatrix()
                .getNormalizedRotation(new Quaternionf())
                .conjugate();
        for (PhysicsBody body : asset.bodies) {
            Matrix4f world = hidden.contains(body.bone) ? null : boneWorld.apply(body.bone);
            if (world == null || body.shapes.isEmpty()) {
                continue;
            }
            Vector3f at = world.transformPosition(centerOfMass(body));
            String text = PhysicsMasses.format(PhysicsMasses.of(body));
            float scale = SCALE * viewHalfHeight.apply(at);
            poseStack.pushPose();
            poseStack.translate(at.x, at.y, at.z);
            poseStack.mulPose(facing);
            poseStack.scale(scale, -scale, scale);
            font.drawInBatch(
                    text,
                    -font.width(text) / 2f,
                    -font.lineHeight / 2f,
                    0xFFFFFFFF,
                    false,
                    poseStack.last().pose(),
                    buffers,
                    Font.DisplayMode.SEE_THROUGH,
                    0x80000000,
                    LightTexture.FULL_BRIGHT);
            poseStack.popPose();
        }
    }

    /**
     * Where the label goes: the shapes' middles weighed by their volumes, moved by the body's offset. Near enough to the
     * runtime's for a label — a hull counts at its frame's origin rather than its own centroid.
     */
    static Vector3f centerOfMass(PhysicsBody body) {
        Vector3f sum = new Vector3f();
        float total = 0;
        for (PhysicsShape shape : body.shapes) {
            if (!shape.contributeToMass) {
                continue;
            }
            float volume = shape.volume();
            sum.add(new Vector3f(shape.center).mul(volume));
            total += volume;
        }
        if (total <= 0) {
            sum.set(body.shapes.getFirst().center);
        } else {
            sum.div(total);
        }
        return sum.add(body.centerOfMassNudge);
    }
}

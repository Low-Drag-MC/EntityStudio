package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * The shadow a body on a wall or a ceiling casts on what it stands on (doc 43):
 * {@code EntityRenderDispatcher.renderShadow} with the body's down for its own. The same texture and the same fading
 * with height, drawn on the faces of the whole blocks under the feet along -up that face back up it.
 *
 * <p>Only for an up along one of the world's six axes, where the faces a body stands on are whole block faces and a
 * turned frame takes the block grid onto itself. A body part way through a turn, or standing some other way, casts
 * none, which is better than one in the wrong place.
 */
public final class TurnedShadow {

    private static final RenderType SHADOW =
            RenderType.entityShadow(ResourceLocation.withDefaultNamespace("textures/misc/shadow.png"));

    private TurnedShadow() {}

    /**
     * Vanilla's arguments, and the frame the body is drawn in.
     *
     * @return whether a shadow was cast; false for an up off the world's axes, and under a shader pack that casts its
     *     own (Iris turns vanilla's off inside {@code renderShadow}, which this takes the place of)
     */
    public static boolean render(
            PoseStack stack,
            MultiBufferSource buffers,
            Entity entity,
            float weight,
            float partialTicks,
            LevelReader level,
            float size,
            Quaternionfc frame) {
        if (IrisCompat.disablesVanillaEntityShadows()) {
            return false;
        }
        Vector3f up = gridAxis(frame.transform(new Vector3f(0f, 1f, 0f)));
        if (up == null) {
            return false;
        }
        Vector3f across = gridAxis(frame.transform(new Vector3f(1f, 0f, 0f)));
        Vector3f along = gridAxis(frame.transform(new Vector3f(0f, 0f, 1f)));
        double x = Mth.lerp(partialTicks, entity.xOld, entity.getX());
        double y = Mth.lerp(partialTicks, entity.yOld, entity.getY());
        double z = Mth.lerp(partialTicks, entity.zOld, entity.getZ());
        // how far down its down a shadow still reaches, as vanilla works it out
        float reach = Math.min(weight / 0.5F, size);

        // every block the square under the feet, down to that far, touches, and one block up from
        // them: feet on a face floor into the block on the far side of it whenever the up points
        // down an axis, and the block a shadow is looked for from is the one the feet stand in
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                for (int c = 0; c <= 1; c++) {
                    double depth = c == 0 ? -1.0 : reach + 1.0;
                    double cx = x + (across.x * a + along.x * b) * size - up.x * depth;
                    double cy = y + (across.y * a + along.y * b) * size - up.y * depth;
                    double cz = z + (across.z * a + along.z * b) * size - up.z * depth;
                    minX = Math.min(minX, Mth.floor(cx));
                    minY = Math.min(minY, Mth.floor(cy));
                    minZ = Math.min(minZ, Mth.floor(cz));
                    maxX = Math.max(maxX, Mth.floor(cx));
                    maxY = Math.max(maxY, Mth.floor(cy));
                    maxZ = Math.max(maxZ, Mth.floor(cz));
                }
            }
        }

        PoseStack.Pose pose = stack.last();
        VertexConsumer consumer = buffers.getBuffer(SHADOW);
        BlockPos.MutableBlockPos in = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos under = new BlockPos.MutableBlockPos();
        // the feet's height up the body's up; a face's is a whole number, the up being along an axis
        double feet = x * up.x + y * up.y + z * up.z;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    in.set(bx, by, bz);
                    // the face between this block and the one under it along -up
                    double faceX = bx + 0.5 - up.x * 0.5;
                    double faceY = by + 0.5 - up.y * 0.5;
                    double faceZ = bz + 0.5 - up.z * 0.5;
                    double face = faceX * up.x + faceY * up.y + faceZ * up.z;
                    if (!ShadowLayers.shades(feet, face, reach)) {
                        continue;
                    }
                    under.set(bx - (int) up.x, by - (int) up.y, bz - (int) up.z);
                    castOn(
                            pose,
                            consumer,
                            level,
                            in,
                            under,
                            faceX - x,
                            faceY - y,
                            faceZ - z,
                            across,
                            along,
                            up,
                            size,
                            weight - (float) ShadowLayers.height(feet, face) * 0.5F);
                }
            }
        }
        return true;
    }

    /**
     * One face: {@code renderBlockShadow}, turned. Only on a whole block with something to draw, in front of a lit
     * one, and only as dark as the light there allows.
     *
     * @param faceX where the face's centre is, from the body (as are the other two)
     */
    private static void castOn(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            LevelReader level,
            BlockPos in,
            BlockPos under,
            double faceX,
            double faceY,
            double faceZ,
            Vector3f across,
            Vector3f along,
            Vector3f up,
            float size,
            float weight) {
        BlockState state = level.getBlockState(under);
        int light = level.getMaxLocalRawBrightness(in);
        if (state.getRenderShape() == RenderShape.INVISIBLE
                || light <= 3
                || !state.isCollisionShapeFullBlock(level, under)) {
            return;
        }
        float alpha = weight * 0.5F * LightTexture.getBrightness(level.dimensionType(), light);
        if (alpha < 0.0F) {
            return;
        }
        int color = FastColor.ARGB32.color(Mth.floor(Math.min(alpha, 1.0F) * 255.0F), 255, 255, 255);
        // vanilla's corners in its order (its -x/-z corner first, round toward +z), with its x and z
        // the body's across and along, which keeps the face turned toward the body's up
        corner(pose, consumer, color, faceX, faceY, faceZ, across, along, up, -1, -1, size);
        corner(pose, consumer, color, faceX, faceY, faceZ, across, along, up, -1, 1, size);
        corner(pose, consumer, color, faceX, faceY, faceZ, across, along, up, 1, 1, size);
        corner(pose, consumer, color, faceX, faceY, faceZ, across, along, up, 1, -1, size);
    }

    private static void corner(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            int color,
            double faceX,
            double faceY,
            double faceZ,
            Vector3f across,
            Vector3f along,
            Vector3f up,
            int a,
            int b,
            float size) {
        float px = (float) (faceX + (across.x * a + along.x * b) * 0.5);
        float py = (float) (faceY + (across.y * a + along.y * b) * 0.5);
        float pz = (float) (faceZ + (across.z * a + along.z * b) * 0.5);
        // the texture is laid across the body's own two across axes, as vanilla lays it across x and z
        float onAcross = px * across.x + py * across.y + pz * across.z;
        float onAlong = px * along.x + py * along.y + pz * along.z;
        Vector3f at = pose.pose().transformPosition(px, py, pz, new Vector3f());
        consumer.addVertex(
                at.x,
                at.y,
                at.z,
                color,
                -onAcross / 2.0F / size + 0.5F,
                -onAlong / 2.0F / size + 0.5F,
                OverlayTexture.NO_OVERLAY,
                LightTexture.FULL_BRIGHT,
                up.x,
                up.y,
                up.z);
    }

    /** {@code v} as the world axis it lies along, signed, or null when it lies along none. */
    private static Vector3f gridAxis(Vector3f v) {
        float ax = Math.abs(v.x);
        float ay = Math.abs(v.y);
        float az = Math.abs(v.z);
        if (ax > 0.999f) {
            return v.set(Math.signum(v.x), 0f, 0f);
        }
        if (ay > 0.999f) {
            return v.set(0f, Math.signum(v.y), 0f);
        }
        if (az > 0.999f) {
            return v.set(0f, 0f, Math.signum(v.z));
        }
        return null;
    }
}

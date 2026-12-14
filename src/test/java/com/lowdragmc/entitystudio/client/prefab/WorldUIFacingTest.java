package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A World UI turned in a shader pack's shadow pass, whose pose has the sun's view in it: as it stands in the level, seen
 * from the sun — a billboard turned to the sun instead would cast the shadow of a panel nobody sees.
 */
class WorldUIFacingTest {

    @Test
    void inAShadowPassEachFacingIsTheLevelsSeenFromTheSun() {
        Matrix4f model = new Matrix4f()
                .translation(3f, 1.5f, -2f)
                .rotateXYZ(0.3f, -1.1f, 0.4f)
                .scale(2f);
        Matrix4f sun = new Matrix4f().rotationXYZ(-0.9f, 0.5f, 0.1f).translate(-4f, -60f, 7f);
        Quaternionf camera = new Quaternionf().rotationYXZ(0.8f, -0.3f, 0f);

        for (WorldUIFacing facing : WorldUIFacing.values()) {
            PoseStack level = new PoseStack();
            level.last().pose().set(model);
            level.last().normal().set(new Matrix3f(model).normal());
            WorldUIDrawer.applyFacing(facing, level, camera, null);

            PoseStack shadow = new PoseStack();
            shadow.last().pose().set(new Matrix4f(sun).mul(model));
            shadow.last().normal().set(new Matrix3f(sun).mul(new Matrix3f(model).normal()));
            WorldUIDrawer.applyFacing(facing, shadow, camera, sun);

            Matrix4f pose = new Matrix4f(sun).mul(level.last().pose());
            Matrix3f normal = new Matrix3f(sun).mul(level.last().normal());
            assertTrue(
                    pose.equals(shadow.last().pose(), 1e-4f),
                    facing + ": " + shadow.last().pose() + " not " + pose);
            assertTrue(
                    normal.equals(shadow.last().normal(), 1e-4f),
                    facing + " normal: " + shadow.last().normal() + " not " + normal);
        }
    }

    /**
     * A {@code component} panel reads from the side its object faces, {@code -z} (doc 84), and the right way round:
     * whoever stands there looking at it along {@code +z} has the object's {@code -x} on their right.
     */
    @Test
    void aComponentPanelFacesItsObjectsFront() {
        PoseStack stack = new PoseStack();
        WorldUIDrawer.applyFacing(WorldUIFacing.COMPONENT, stack, new Quaternionf(), null);
        Matrix4f pose = stack.last().pose();
        Vector3f front = pose.transformDirection(new Vector3f(0f, 0f, 1f));
        Vector3f right = pose.transformDirection(new Vector3f(1f, 0f, 0f));
        Vector3f down = pose.transformDirection(new Vector3f(0f, 1f, 0f));
        assertTrue(front.equals(new Vector3f(0f, 0f, -1f), 1e-5f), "front " + front);
        assertTrue(right.equals(new Vector3f(-1f, 0f, 0f), 1e-5f), "canvas right " + right);
        assertTrue(down.equals(new Vector3f(0f, -1f, 0f), 1e-5f), "canvas down " + down);
    }
}

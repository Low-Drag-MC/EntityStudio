package com.lowdragmc.entitystudio.runtime.animation;

import static com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary.directionOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>Which way a body is moving relative to where it is looking</b> — Unreal's
 * {@code UKismetAnimationLibrary::CalculateDirection}, whose answer feeds every directional blend
 * space.
 *
 * <h2>⚠️⚠️⚠️ Why this file exists</h2>
 *
 * <p>This arithmetic was hand-built out of four nodes in {@code CharacterExample} and again in
 * {@code WitheredExample}, and <b>both copies were wrong in the same way</b>: the facing vector was
 * {@code (+sin(yaw), cos(yaw))} where Minecraft's is {@code (−sin(yaw), cos(yaw))} — the same vector
 * mirrored across Z. Mirroring is invisible at yaw 0 and 180, an exact reversal at ±90, and a
 * ninety-degree error on a diagonal, so a player found it by walking east:
 *
 * <blockquote>面向 north 和 south 的时候按 a 和 d 是正常的…面向 west 和 east 就反了…面向斜 45
 * 都是 a 和 d 直接是正面行走的动画</blockquote>
 *
 * <p>Every check in the scenarios that reads {@code Direction} read it at <b>one</b> facing, so
 * none of them could see it. This file is the level it should have been caught at: the answer is a
 * pure function of two numbers, and the property — <i>the same relative direction reads the same
 * whichever way the body faces</i> — is one line to state.
 */
class CalculateDirectionTest {

    private static final float EPS = 1e-3f;
    /** Every facing that matters, including the two the mirrored version happened to get right. */
    private static final float[] FACINGS = {0f, 45f, 90f, 135f, 180f, -45f, -90f, -135f};

    /** Where a body facing {@code yaw} goes when it asks for {@code (forward, left)}. */
    private static Vector3f travel(float yaw, float forward, float left) {
        Vector3f ahead = Orientation.forward(yaw, 0f, new Vector3f()).mul(forward);
        // left is the forward vector turned a quarter turn: (x, z) → (z, −x)
        Vector3f side = Orientation.forward(yaw, 0f, new Vector3f());
        return ahead.add(side.z * left, 0f, -side.x * left);
    }

    private static float read(Vector3f velocity, float facing) {
        return directionOf(velocity.x, velocity.z, facing, 0.01f);
    }

    /**
     * ⭐ <b>The property the bug broke</b>, and the only one worth stating: what the body is doing
     * relative to itself does not depend on where it happens to be pointing.
     */
    @Test
    void theSameRelativeDirectionReadsTheSameWhicheverWayTheBodyFaces() {
        for (float facing : FACINGS) {
            assertEquals(
                    0f,
                    read(travel(facing, 4f, 0f), facing),
                    EPS,
                    () -> "straight ahead should read 0, facing " + facing);
            assertEquals(
                    -90f,
                    read(travel(facing, 0f, 4f), facing),
                    EPS,
                    () -> "strafing left should read -90, facing " + facing);
            assertEquals(
                    90f,
                    read(travel(facing, 0f, -4f), facing),
                    EPS,
                    () -> "strafing right should read +90, facing " + facing);
            assertEquals(
                    180f,
                    Math.abs(read(travel(facing, -4f, 0f), facing)),
                    EPS,
                    () -> "straight back should read ±180, facing " + facing);
            assertEquals(
                    -45f,
                    read(travel(facing, 4f, 4f), facing),
                    EPS,
                    () -> "forward and left should read -45, facing " + facing);
        }
    }

    /**
     * ⚠️ The mirrored version this replaces, written out, so the difference is a number rather than
     * an argument. It agrees at 0 and 180 — which is exactly why the fault survived every test and
     * had to be found by a person walking east.
     */
    @Test
    void theMirroredFacingItReplacesAgreesAtNorthAndSouthAndNowhereElse() {
        for (float facing : FACINGS) {
            Vector3f left = travel(facing, 0f, 4f);
            float right = read(left, facing);
            // (+sin, cos) instead of (-sin, cos)
            double yaw = Math.toRadians(facing);
            double mirroredX = Math.sin(yaw);
            double mirroredZ = Math.cos(yaw);
            float mirrored = (float) Math.toDegrees(
                    Math.atan2(mirroredX * left.z - mirroredZ * left.x, mirroredX * left.x + mirroredZ * left.z));
            boolean alongZ = Math.abs(Math.sin(yaw)) < 1e-4;
            if (alongZ) {
                assertEquals(
                        right, mirrored, EPS, () -> "facing " + facing + " is where the two agree, which is the trap");
            } else {
                assertEquals(
                        Math.abs(Math.abs(right - mirrored) - 0f) > EPS,
                        true,
                        "facing " + facing + " should disagree, and did not: " + right);
            }
        }
    }

    /**
     * ⭐ On a wall the same property holds about the wall's up (doc 43): the facing is an angle about
     * the body's up, so the travel is read in that frame — or a body running along a wall would read
     * as standing still, its whole velocity being "vertical" to the world.
     */
    @Test
    void onAWallTheDirectionIsReadAboutTheWallsUp() {
        Vector3f[] ups = {
            new Vector3f(1f, 0f, 0f),
            new Vector3f(0f, 0f, -1f),
            new Vector3f(0f, -1f, 0f),
            new Vector3f(1f, 1f, 0f).normalize()
        };
        for (Vector3f up : ups) {
            for (float facing : FACINGS) {
                Vector3f left =
                        com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, travel(facing, 0f, 4f));
                assertEquals(
                        -90f,
                        AnimationLibrary.directionAbout(left, up, facing, 0.01f),
                        EPS,
                        () -> "strafing left should read -90 on " + up + ", facing " + facing);
                Vector3f ahead =
                        com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up, travel(facing, 4f, 0f));
                assertEquals(
                        0f,
                        AnimationLibrary.directionAbout(ahead, up, facing, 0.01f),
                        EPS,
                        () -> "straight ahead should read 0 on " + up + ", facing " + facing);
            }
        }
        // on the +x wall a body at yaw 0 has its left along world -y: read about the world's up, that
        // is no travel at all
        Vector3f down = new Vector3f(0f, -4f, 0f);
        assertEquals(-90f, AnimationLibrary.directionAbout(down, new Vector3f(1f, 0f, 0f), 0f, 0.01f), EPS);
        assertEquals(
                0f, AnimationLibrary.directionAbout(down, new Vector3f(), 0f, 0.01f), EPS, "unwired is the world's up");
    }

    @Test
    void aBodyThatIsNotMovingHasNoDirectionRatherThanTheDirectionOfItsLastMillimetre() {
        assertEquals(0f, directionOf(0f, 0f, 37f, 0.01f), EPS);
        assertEquals(
                0f,
                directionOf(0.001f, -0.002f, 37f, 0.01f),
                EPS,
                "inside the dead zone is standing still, not strafing");
        // and just outside it is a real direction again
        assertEquals(-90f, read(travel(37f, 0f, 1f), 37f), EPS);
    }
}

package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect;
import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * <b>A body's angles are measured against its up</b> (doc 43, R9.2): what goes in from the world is
 * turned into that frame, and what comes out is turned back — so a mode that reasons in yaw, pitch
 * and roll reasons the same way standing on a wall.
 */
class GravityFrameTest {

    private static void assertVec(float x, float y, float z, Vector3f actual, String message) {
        assertEquals(x, actual.x, 1e-5f, message + " x: " + actual);
        assertEquals(y, actual.y, 1e-5f, message + " y: " + actual);
        assertEquals(z, actual.z, 1e-5f, message + " z: " + actual);
    }

    /** Standing on the +z wall: up is +z, and a body at yaw 0 faces down it. */
    private static MoveState onTheWall() {
        MoveState state = new MoveState();
        state.gravity.setUp(true, new Vector3f(0f, 0f, 1f));
        return state;
    }

    /** ⭐ The world orientation is the angles turned by the body's frame. */
    @Test
    void theWorldOrientationIsTurnedByTheFrame() {
        MoveState state = onTheWall();
        Quaternionf world = state.orientation(new Quaternionf());
        assertVec(0f, 0f, 1f, world.transform(new Vector3f(0f, 1f, 0f)), "its up is the wall's");
        assertVec(0f, -1f, 0f, world.transform(new Vector3f(0f, 0f, 1f)), "and yaw 0 faces down the wall");

        MoveState level = new MoveState();
        level.yaw = 30f;
        Quaternionf angles = Orientation.toQuaternion(30f, 0f, 0f, new Quaternionf());
        Quaternionf orientation = level.orientation(new Quaternionf());
        assertEquals(angles.x, orientation.x, 0f, "with the world's up, nothing turns");
        assertEquals(angles.y, orientation.y, 0f);
        assertEquals(angles.z, orientation.z, 0f);
        assertEquals(angles.w, orientation.w, 0f);
    }

    private static Vector3f forwardOf(MoveState state) {
        return state.orientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
    }

    /**
     * ⭐⭐⭐ <b>A body stepping onto the wall ahead ends up facing up it</b> — turned with its up by
     * the shortest arc, and still upright in its new frame. The case the rule exists for: Unreal's
     * would keep the world forward, which now points straight into the new floor.
     */
    @Test
    void steppingOntoTheWallAheadFacesUpIt() {
        MoveState state = new MoveState(); // facing +z, the wall's face looking back along -z

        SetUpDirectionEffect.of(0f, 0f, -1f).apply(state, null);

        assertVec(0f, 1f, 0f, forwardOf(state), "facing up the wall");
        assertVec(
                0f,
                0f,
                -1f,
                state.orientation(new Quaternionf()).transform(new Vector3f(0f, 1f, 0f)),
                "standing on it");
        assertEquals(0f, state.pitch, 1e-4f, "and upright in its frame");
        assertEquals(0f, state.roll, 1e-4f);
    }

    /**
     * ⭐ A flip onto the ceiling turns about the body's own forward: it keeps looking where it looked,
     * upside down — which is also what Unreal's projection leaves it doing.
     */
    @Test
    void aFlipOntoTheCeilingKeepsLookingWhereItLooked() {
        for (float yaw : new float[] {0f, 40f, -135f, 90f}) {
            MoveState state = new MoveState();
            state.yaw = yaw;
            Vector3f before = forwardOf(state);

            SetUpDirectionEffect.of(0f, -1f, 0f).apply(state, null);

            assertVec(before.x, before.y, before.z, forwardOf(state), "still facing the same way at " + yaw);
            assertVec(0f, -1f, 0f, state.up(new Vector3f()), "with the new up");
        }
    }

    /** From the world's up there is nothing to twist: the angles are simply the same numbers. */
    @Test
    void turningFromTheWorldsUpTwistsNothing() {
        Vector3f[] ups = {
            new Vector3f(1f, 0f, 0f),
            new Vector3f(0f, 0f, 1f),
            new Vector3f(-1f, 0f, 0f),
            new Vector3f(1f, 1f, 1f).normalize(),
            new Vector3f(0.3f, -0.9f, 0.1f).normalize()
        };
        for (Vector3f up : ups) {
            assertEquals(0f, MovementUtils.twistDegrees(new Vector3f(0f, 1f, 0f), up, 25f), 1e-3f, "onto " + up);
        }
    }

    /** Turning back undoes the twist — between two turned ups, where it is not zero. */
    @Test
    void turningBackUndoesTheTwist() {
        Vector3f a = new Vector3f(1f, 0f, 0f);
        Vector3f b = new Vector3f(0f, 0f, 1f);
        float there = MovementUtils.twistDegrees(a, b, 10f);
        float back = MovementUtils.twistDegrees(b, a, 10f + there);
        assertTrue(Math.abs(there) > 1f, "a real twist between two walls: " + there);
        assertEquals(0f, MovementUtils.wrapDegrees(there + back), 1e-3f);

        // and the body is carried the shortest way: its forward turns by the arc, no further
        MoveState state = new MoveState();
        state.gravity.setUp(true, a);
        state.yaw = 10f;
        Vector3f before = forwardOf(state);
        SetUpDirectionEffect.of(b.x, b.y, b.z).apply(state, null);
        Vector3f carried = MovementUtils.shortestArc(a, b, new Vector3f(), new Quaternionf())
                .transform(new Vector3f(before));
        assertVec(carried.x, carried.y, carried.z, forwardOf(state), "turned by the arc from one wall to the other");
    }

    /**
     * ⭐⭐ <b>Walking over the bottom of a planet does not spin the body.</b> The frame the angles
     * are measured in is the shortest arc from the world's up, which whirls round as the up passes
     * under straight down; a body carried by the twist is carried smoothly through it. Here the
     * forward is along the axis the up turns about, so it must not move at all.
     */
    @Test
    void walkingOverTheBottomOfAPlanetDoesNotSpin() {
        MoveState state = new MoveState();
        state.gravity.setUp(true, new Vector3f(1f, 0f, 0f));
        state.yaw = MovementUtils.wrapDegrees(yawFacing(state, new Vector3f(0f, 0f, 1f)));
        assertVec(0f, 0f, 1f, forwardOf(state), "set up facing +z");
        for (int i = 1; i <= 180; i++) {
            // round the z axis from +x, under -y, to -x
            double angle = -Math.PI * i / 180.0;
            Vector3f up = new Vector3f((float) Math.cos(angle), (float) Math.sin(angle), 0f);
            SetUpDirectionEffect.of(up.x, up.y, up.z).apply(state, null);
            Vector3f forward = forwardOf(state);
            assertEquals(1f, forward.z, 1e-3f, "still facing +z at step " + i + ": " + forward);
        }
    }

    /** The yaw a body with the state's up needs to face {@code world}, which lies across that up. */
    private static float yawFacing(MoveState state, Vector3f world) {
        Vector3f local = MovementUtils.worldToLocal(state.up(new Vector3f()), new Vector3f(world));
        return Orientation.yawOf(local.x, local.z);
    }

    /** Gravity turning the up turns the body the same way — twist and all, from one wall to the next. */
    @Test
    void gravityTurningTheUpTurnsTheBodyToo() {
        MoveState state = new MoveState();
        com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect.of(0f, 0f, 20f)
                .apply(state, null);
        assertVec(0f, 0f, -1f, state.up(new Vector3f()), "gravity's up");
        assertVec(0f, 1f, 0f, forwardOf(state), "and facing up the wall it fell onto");

        state.yaw = 30f;
        Vector3f before = forwardOf(state);
        com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect.of(20f, 0f, 0f)
                .apply(state, null);
        Vector3f carried = MovementUtils.shortestArc(
                        new Vector3f(0f, 0f, -1f), new Vector3f(-1f, 0f, 0f), new Vector3f(), new Quaternionf())
                .transform(new Vector3f(before));
        assertVec(carried.x, carried.y, carried.z, forwardOf(state), "carried by the arc onto the next wall");
    }

    /**
     * The facing asked for is a world direction, turned into the body's frame before it becomes a
     * yaw: on the +x wall, facing world +y is a yaw of 90.
     */
    @Test
    void theIntentIsTurnedIntoTheFrame() {
        MoveState state = new MoveState();
        MoveInput input = new MoveInput();
        input.orientationIntent.set(0f, 1f, 0f);
        Vector3f up = new Vector3f(1f, 0f, 0f);

        Vector3f target =
                MovementUtils.intendedOrientation(state, input, SharedSettings.defaults(), up, new Vector3f());

        assertEquals(90f, target.y, 1e-4f, "yaw");
        assertEquals(0f, target.x, 1e-4f, "pitch");
    }

    /** A request's directions are the body's, and go out into the world by its frame. */
    @Test
    void aRequestsDirectionsAreTurnedIntoTheWorld() {
        List<Vector3f> pushes = new ArrayList<>();
        Vector3f[] facing = new Vector3f[1];
        Vector3f[] velocity = new Vector3f[1];
        MoveIntent.MoveTarget onTheWall = new MoveIntent.MoveTarget() {
            @Override
            public void setControlRotation(float yaw, float pitch) {}

            @Override
            public void setOrientationIntent(Vector3fc direction) {
                facing[0] = new Vector3f(direction);
            }

            @Override
            public void setIntentFlags(int flags) {}

            @Override
            public void addInputVector(Vector3fc push) {
                pushes.add(new Vector3f(push));
            }

            @Override
            public void setVelocityInput(Vector3fc asked) {
                velocity[0] = new Vector3f(asked);
            }

            @Override
            public void setSuggestedMovementMode(String modeId) {}

            @Override
            public float movementBaseYaw(int baseKind, long baseKey, int basePart) {
                return Float.NaN;
            }

            @Override
            public void receiveIntentBlocks(MoveIntent intent) {}

            @Override
            public Vector3f upDirection(Vector3f dest) {
                return dest.set(0f, 0f, 1f);
            }
        };
        MoveIntent request = new MoveIntent(1);
        CharacterIntentBlock character = request.block(CharacterIntentBlock.TYPE);
        character.forward = 1f;
        character.orientationIntent.set(0f, 0f, 1f);

        request.applyTo(onTheWall);

        assertVec(0f, -1f, 0f, pushes.get(0), "forward is down the wall");
        assertVec(0f, -1f, 0f, facing[0], "and so is facing forward");

        MoveIntent asVelocity = new MoveIntent(2);
        CharacterIntentBlock velocityBlock = asVelocity.block(CharacterIntentBlock.TYPE);
        velocityBlock.moveInputType = MoveInputType.VELOCITY;
        velocityBlock.velocity.set(0f, 0f, 3f);
        asVelocity.applyTo(onTheWall);
        assertVec(0f, -3f, 0f, velocity[0], "and a velocity asked for");
    }

    /**
     * A move graph reads the body's frame, as every mode does inside the solver: forward is the
     * body's forward there, whichever way it stands in the world.
     */
    @Test
    void aGraphReadsTheBodysFrame() {
        MoveState state = onTheWall();
        MoveEnv env = new MoveEnv();
        env.resolveGravity(state.gravity);
        float[] ctx = MoveGraphContext.newBlock();

        MoveGraphContext.fillFrame(ctx, state, new MoveInput(), env, SharedSettings.defaults(), new Vector3f());

        assertVec(
                0f,
                0f,
                1f,
                new Vector3f(
                        ctx[MoveGraphContext.FORWARD_X],
                        ctx[MoveGraphContext.FORWARD_X + 1],
                        ctx[MoveGraphContext.FORWARD_X + 2]),
                "forward");
    }
}

package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    /**
     * ⭐ Turning up keeps the body facing where it faced: the angles are re-expressed in the new
     * frame, and the world orientation does not jump.
     */
    @Test
    void turningUpKeepsTheFacing() {
        MoveState state = new MoveState();
        state.yaw = 40f;
        Vector3f before = state.orientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));

        SetUpDirectionEffect.of(0f, -1f, 0f).apply(state, null);   // onto the ceiling

        Vector3f after = state.orientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
        assertVec(before.x, before.y, before.z, after, "still facing the same way");
        assertVec(0f, -1f, 0f, state.up(new Vector3f()), "with the new up");

        // and gravity turning it does the same: pulled toward +x, up is -x
        com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect.cleared().apply(state, null);
        before = state.orientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
        com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect.of(20f, 0f, 0f).apply(state, null);
        after = state.orientation(new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
        assertVec(before.x, before.y, before.z, after, "still facing the same way after gravity turned");
        assertVec(-1f, 0f, 0f, state.up(new Vector3f()), "with gravity's up");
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

        Vector3f target = MovementUtils.intendedOrientation(state, input, SharedSettings.defaults(),
                up, new Vector3f());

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
            public void setControlRotation(float yaw, float pitch) {
            }

            @Override
            public void setOrientationIntent(Vector3fc direction) {
                facing[0] = new Vector3f(direction);
            }

            @Override
            public void setIntentFlags(int flags) {
            }

            @Override
            public void addInputVector(Vector3fc push) {
                pushes.add(new Vector3f(push));
            }

            @Override
            public void setVelocityInput(Vector3fc asked) {
                velocity[0] = new Vector3f(asked);
            }

            @Override
            public void setSuggestedMovementMode(String modeId) {
            }

            @Override
            public float movementBaseYaw(int baseId) {
                return Float.NaN;
            }

            @Override
            public void receiveIntentBlocks(MoveIntent intent) {
            }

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

        MoveGraphContext.fillFrame(ctx, state, new MoveInput(), env, SharedSettings.defaults(),
                new Vector3f());

        assertVec(0f, 0f, 1f, new Vector3f(ctx[MoveGraphContext.FORWARD_X],
                ctx[MoveGraphContext.FORWARD_X + 1], ctx[MoveGraphContext.FORWARD_X + 2]), "forward");
    }
}

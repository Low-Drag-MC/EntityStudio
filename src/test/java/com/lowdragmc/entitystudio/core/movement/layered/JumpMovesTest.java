package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The two launch moves, with no world and no Minecraft: {@link JumpImpulseMove} and {@link JumpToMove}.
 *
 * <p>Most of these integrate the proposed velocity over the whole move rather than reading one tick, because what a
 * {@code JumpTo} promises is about the whole path: that it arrives where it was aimed and peaks where it was told to.
 * A per-tick assertion can be green for every tick of an arc that goes to the wrong place.
 */
class JumpMovesTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private MoveMixMode generate(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        return group.generate(state, input, env, settings, new MovementMixer(), out) ? out.mixMode : null;
    }

    // ---- JumpImpulseMove ----

    /**
     * The horizontal survives. A launch taken at a run should carry the run: Unreal keeps the part of the prior
     * velocity not along up for exactly this, and a move that zeroed it would stop a sprinting body dead in the air.
     */
    @Test
    void aJumpImpulseReplacesTheVerticalAndKeepsTheHorizontal() {
        state.velocity.set(3f, -12f, -4f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpImpulseMove.of(9f, 0f));

        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group, 0.05f));
        assertEquals(3f, out.velocity.x, 1e-6f);
        assertEquals(9f, out.velocity.y, 1e-6f, "the fall it was in is replaced, not added to");
        assertEquals(-4f, out.velocity.z, 1e-6f);
    }

    /**
     * "Over duration" is the whole of the difference from a one-tick shove. The upward speed is re-asserted every
     * tick, so the climb is a fixed rate for that long whatever gravity is doing, which a {@code LinearVelocityMove}
     * impulse cannot express: after its one tick the mode owns the vertical again.
     */
    @Test
    void aJumpImpulseHoldsTheClimbForItsWholeDuration() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpImpulseMove.of(6f, 0.2f));

        for (int tick = 0; tick < 4; tick++) {
            // the mode would have eaten into this by now; the move does not care what it left
            state.velocity.set(0f, -20f, 0f);
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group, 0.05f), "tick " + tick);
            assertEquals(6f, out.velocity.y, 1e-6f, "tick " + tick + " still climbs at the same rate");
        }
        assertEquals(null, generate(group, 0.05f), "and then it is over");
    }

    /**
     * Refused rather than reinterpreted. Adding an upward speed on top of what the mode proposed is a different move,
     * and a body whose vertical is both integrated by gravity and added to by this climbs at a rate nobody chose.
     * Unreal refuses it too, with an {@code ensureMsgf}.
     */
    @Test
    void aJumpImpulseWithTheWrongMixModeContributesNothing() {
        JumpImpulseMove move = JumpImpulseMove.of(9f, 0f);
        move.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        assertEquals(null, generate(group, 0.05f), "nothing contributed");
        assertEquals(0f, out.velocity.y, 1e-6f);
    }

    /**
     * A launch off a moving platform keeps the platform's velocity, as Unreal's
     * {@code FLayeredMove_JumpImpulseOverDuration::GenerateMove} does.
     */
    @Test
    void aJumpImpulseKeepsThePlatformsVelocity() {
        state.velocity.set(3f, 0f, 0f);
        env.baseVelocity.set(6f, 0f, -1f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpImpulseMove.of(9f, 0f));

        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group, 0.05f));
        assertEquals(9f, out.velocity.x, 1e-6f, "its own run and the deck's");
        assertEquals(9f, out.velocity.y, 1e-6f);
        assertEquals(-1f, out.velocity.z, 1e-6f);
    }

    // ---- JumpToMove ----

    /**
     * It lands where it was aimed: the sum of what it proposes over the whole duration is the displacement it was
     * given, exactly, which says this is a path rather than a force. A move that got the fraction arithmetic wrong
     * (Unreal's own does; see {@link JumpToMove}'s class note) still produces a plausible arc every tick and never
     * arrives.
     */
    @Test
    void aJumpToArrivesExactlyWhereItWasAimed() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpToMove.of(5f, 2f, 0.5f));

        Vector3f travelled = integrate(group, 0.05f);
        assertEquals(5f, travelled.z, 1e-4f, "yaw 0 faces +Z, so the whole distance is along z");
        assertEquals(0f, travelled.x, 1e-4f);
        assertEquals(0f, travelled.y, 1e-4f, "an arc ends at the height it started");
    }

    /**
     * Any duration, not only one second. Unreal advances the arc by {@code DeltaSeconds} rather than by
     * {@code DeltaSeconds / Duration}, the same number only when the duration is exactly one second, so a half-second
     * jump there covers half of what it was asked for. This is the one place we knowingly differ, and the test that
     * would go red if somebody "restored" Unreal's line.
     */
    @Test
    void aJumpToOfAnyDurationArrives() {
        for (float seconds : new float[] {0.25f, 0.5f, 1f, 2f}) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(JumpToMove.of(4f, 1.5f, seconds));
            assertEquals(4f, integrate(group, 0.05f).z, 1e-3f, "a " + seconds + "s jump must still cover its distance");
        }
    }

    /** Curves of no keys are no curves: Unreal's parabola at an even pace, tick for tick. */
    @Test
    void aJumpToWithEmptyCurvesIsTheParabola() {
        JumpToMove empty = JumpToMove.of(2f, 3f, 0.5f);
        empty.pathOffset = new VectorCurve();
        empty.timeMapping = new RichCurve();
        LayeredMoveGroup withEmpty = new LayeredMoveGroup();
        withEmpty.add(empty);
        LayeredMoveGroup plain = new LayeredMoveGroup();
        plain.add(JumpToMove.of(2f, 3f, 0.5f));
        for (int tick = 0; tick < 10; tick++) {
            generate(plain, 0.05f);
            Vector3f expected = new Vector3f(out.velocity);
            generate(withEmpty, 0.05f);
            assertEquals(expected, out.velocity, "tick " + tick);
        }
    }

    /** The peak is the height it was given, and it happens in the middle. */
    @Test
    void aJumpToPeaksAtTheHeightItWasGiven() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpToMove.of(0f, 3f, 0.5f));

        float highest = 0f;
        float height = 0f;
        for (int tick = 0; tick < 10; tick++) {
            generate(group, 0.05f);
            height += out.velocity.y * 0.05f;
            highest = Math.max(highest, height);
        }
        assertEquals(3f, highest, 1e-3f);
    }

    /**
     * Hang time, and the time-mapping curve does it: a curve flat across the middle holds the body at the same point
     * of the arc for that stretch, so it sits at the top and then drops. Nothing suspends gravity; for the whole
     * duration this move is the answer, so there is none to suspend and no special case anywhere in the solver.
     *
     * <p>Against the same jump with no curve, because "the vertical speed was small" is true of the plain parabola at
     * its apex too, for one tick. The difference is how long it stays small.
     */
    @Test
    void aFlatTimeMappingCurveMakesTheBodyHangAtTheTop() {
        JumpToMove hanging = JumpToMove.of(0f, 3f, 1f);
        hanging.timeMapping = linear(new float[] {0f, 0.3f, 0.7f, 1f}, new float[] {0f, 0.5f, 0.5f, 1f});

        assertTrue(
                hangTicks(hanging) > 4 * hangTicks(JumpToMove.of(0f, 3f, 1f)),
                "a flat middle has to hold the body up for far longer than a parabola's apex does");
    }

    /** How many ticks of a one-second jump are spent moving vertically slower than half a block a second. */
    private int hangTicks(JumpToMove move) {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        int slow = 0;
        for (int tick = 0; tick < 20; tick++) {
            if (generate(group, 0.05f) == null) {
                break;
            }
            if (Math.abs(out.velocity.y) < 0.5f) {
                slow++;
            }
        }
        return slow;
    }

    /**
     * An up already in blocks is read as drawn (a negative height says so, Unreal's rule), so a three-block hump peaks
     * at three blocks.
     */
    @Test
    void aPathOffsetUpInBlocksIsReadAsDrawn() {
        JumpToMove move = JumpToMove.of(0f, -1f, 0.5f);
        move.pathOffset = new VectorCurve();
        move.pathOffset.y.set(linear(new float[] {0f, 0.5f, 1f}, new float[] {0f, 3f, 0f}));
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        float highest = 0f;
        float height = 0f;
        for (int tick = 0; tick < 10; tick++) {
            generate(group, 0.05f);
            height += out.velocity.y * 0.05f;
            highest = Math.max(highest, height);
        }
        assertEquals(3f, highest, 1e-3f);
    }

    /**
     * Unreal's {@code PathOffsetCurve} is three components: a sideways one bends the arc to the facing's left and still lands
     * where it was aimed, the up is scaled by the height, and the whole offset turns with the facing.
     */
    @Test
    void aSidewaysPathOffsetBendsTheArcAndStillLands() {
        for (float yaw : new float[] {0f, 90f}) {
            state.yaw = yaw;
            JumpToMove move = JumpToMove.of(4f, 2f, 1f);
            move.pathOffset = vector(
                    new float[] {0f, 0.5f, 1f}, new float[] {0f, 1.5f, 0f}, new float[] {0f, 1f, 0f}, new float[] {
                        0f, 0f, 0f
                    });
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(move);

            Vector3f at = new Vector3f();
            float widest = 0f;
            float highest = 0f;
            for (int tick = 0; tick < 200 && generate(group, 0.05f) != null; tick++) {
                at.add(out.velocity.x * 0.05f, out.velocity.y * 0.05f, out.velocity.z * 0.05f);
                widest = Math.max(widest, yaw == 0f ? at.x : at.z);
                highest = Math.max(highest, at.y);
            }
            assertEquals(1.5f, widest, 1e-3f, "to the facing's left at " + yaw);
            assertEquals(2f, highest, 1e-3f, "the up scaled by the height at " + yaw);
            Vector3f expected = yaw == 0f ? new Vector3f(0f, 0f, 4f) : new Vector3f(-4f, 0f, 0f);
            assertEquals(expected.x, at.x, 1e-3f, "lands where it was aimed at " + yaw);
            assertEquals(expected.y, at.y, 1e-3f);
            assertEquals(expected.z, at.z, 1e-3f);
        }
    }

    /** A forward offset that dips below zero draws the body back first, then lands where it was aimed. */
    @Test
    void aForwardPathOffsetDrawsTheBodyBackAndStillLands() {
        JumpToMove move = JumpToMove.of(4f, 1f, 1f);
        move.pathOffset =
                vector(new float[] {0f, 0.2f, 1f}, new float[] {0f, 0f, 0f}, new float[] {0f, 0f, 0f}, new float[] {
                    0f, -1.5f, 0f
                });
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        float travelled = 0f;
        for (int tick = 0; tick < 4; tick++) {
            generate(group, 0.05f);
            travelled += out.velocity.z * 0.05f;
        }
        assertTrue(travelled < -0.5f, "back before forward: " + travelled);
        for (int tick = 0; tick < 200 && generate(group, 0.05f) != null; tick++) {
            travelled += out.velocity.z * 0.05f;
        }
        assertEquals(4f, travelled, 1e-3f);
    }

    /** A pace that dips below the start — a wind-up — draws the body back first, as drawn. */
    @Test
    void aPaceThatDipsDrawsTheBodyBackFirst() {
        JumpToMove move = JumpToMove.of(4f, 1f, 1f);
        move.timeMapping = linear(new float[] {0f, 0.2f, 1f}, new float[] {0f, -0.2f, 1f});
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        float travelled = 0f;
        for (int tick = 0; tick < 4; tick++) {
            generate(group, 0.05f);
            travelled += out.velocity.z * 0.05f;
        }
        assertTrue(travelled < -0.5f, "back before forward: " + travelled);
    }

    /** It goes where the body is facing, unless it was told otherwise. */
    @Test
    void aJumpToFollowsTheBodyYawOrItsOwn() {
        state.yaw = 90f; // yaw turns toward -X, so 90 faces west
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpToMove.of(4f, 1f, 0.5f));
        Vector3f followed = integrate(group, 0.05f);
        assertEquals(-4f, followed.x, 1e-3f);
        assertEquals(0f, followed.z, 1e-3f);

        JumpToMove fixed = JumpToMove.of(4f, 1f, 0.5f);
        fixed.useBodyYaw = false;
        fixed.jumpYaw = 0f;
        LayeredMoveGroup other = new LayeredMoveGroup();
        other.add(fixed);
        Vector3f aimed = integrate(other, 0.05f);
        assertEquals(4f, aimed.z, 1e-3f, "its own yaw wins over the body's");
    }

    /**
     * The facing it starts with, not the one it has: the landing point is decided as the move starts, so a body turned
     * in the air (a camera swung, a lock-on) lands where it was aimed. Read every tick, the arc bent after the facing
     * and came down a quarter turn round.
     */
    @Test
    void aJumpToKeepsTheFacingItStartedWith() {
        state.yaw = 0f;
        JumpToMove move = JumpToMove.of(4f, 1f, 0.5f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        Vector3f travelled = new Vector3f();
        for (int tick = 0; tick < 200 && generate(group, 0.05f) != null; tick++) {
            travelled.add(out.velocity.x * 0.05f, out.velocity.y * 0.05f, out.velocity.z * 0.05f);
            state.yaw = 90f; // turned after the first tick
        }
        assertEquals(4f, travelled.z, 1e-3f, "along the facing it took off with");
        assertEquals(0f, travelled.x, 1e-3f, "and not bent toward the one it turned to");
    }

    /** Taken into its own fields, which travel: a replay from a snapshot mid-arc keeps the facing it took off with. */
    @Test
    void theFacingItStartedWithSurvivesTheWire() {
        state.yaw = 30f;
        JumpToMove move = JumpToMove.of(4f, 1f, 0.5f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        generate(group, 0.05f);
        ESStateBytes wire = new ESStateBytes(64);
        move.write(wire);
        JumpToMove back = new JumpToMove();
        back.read(ESStateBytes.reading(wire.toByteArray()));
        assertFalse(back.useBodyYaw, "resolved, not to be read again");
        assertEquals(30f, back.jumpYaw, 0f);
    }

    /** It asks to be airborne, which is Unreal's {@code PreferredMode}. */
    @Test
    void aJumpToAsksForTheAirMode() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(JumpToMove.of(2f, 1f, 0.5f));
        generate(group, 0.05f);
        assertEquals(MovementModes.FALLING, out.requestedMode);
    }

    /** A path travelled over time has no instant form; it says so rather than dividing by zero. */
    @Test
    void aJumpToWithNoDurationContributesNothing() {
        JumpToMove move = JumpToMove.of(4f, 2f, 0f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        assertEquals(null, generate(group, 0.05f));
        assertTrue(Float.isFinite(out.velocity.x) && Float.isFinite(out.velocity.y));
    }

    /**
     * {@code elapsed} included, and the curves with it. A move that serialises its parameters and forgets where along
     * the arc it was restarts the jump on every correction, which on a path move teleports the body back to the launch
     * point.
     */
    @Test
    void aJumpToSurvivesTheWire() {
        JumpToMove move = JumpToMove.of(5f, 2f, 0.75f);
        move.useBodyYaw = false;
        move.jumpYaw = 45f;
        move.elapsed = 0.3f;
        move.priority = 4;
        move.timeMapping = linear(new float[] {0f, 0.5f, 1f}, new float[] {0f, 0.5f, 1f});

        ESStateBytes bytes = new ESStateBytes(64);
        move.write(bytes);
        JumpToMove read = new JumpToMove();
        read.read(ESStateBytes.reading(bytes.toByteArray()));

        assertEquals(5f, read.jumpDistance, 1e-6f);
        assertEquals(2f, read.jumpHeight, 1e-6f);
        assertFalse(read.useBodyYaw);
        assertEquals(45f, read.jumpYaw, 1e-6f);
        assertEquals(0.3f, read.elapsed, 1e-6f);
        assertEquals(4, read.priority);
        assertEquals(MovementModes.FALLING, read.airMode);
        assertNotNull(read.timeMapping);
        assertEquals(move.timeMapping, read.timeMapping, "the curve key for key");
        assertEquals(null, read.pathOffset, "and an absent curve stays absent");

        move.pathOffset =
                vector(new float[] {0f, 0.5f, 1f}, new float[] {0f, 1f, 0f}, new float[] {0f, 2f, 0f}, new float[] {
                    0f, -0.5f, 0f
                });
        move.timeMapping = null;
        ESStateBytes again = new ESStateBytes(64);
        move.write(again);
        JumpToMove offset = new JumpToMove();
        offset.read(ESStateBytes.reading(again.toByteArray()));
        assertEquals(move.pathOffset, offset.pathOffset, "all three components key for key");
        assertEquals(null, offset.timeMapping);
    }

    static RichCurve linear(float[] times, float[] values) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < times.length; i++) {
            curve.addKey(times[i], values[i]);
        }
        return curve;
    }

    static VectorCurve vector(float[] times, float[] xs, float[] ys, float[] zs) {
        VectorCurve curve = new VectorCurve();
        curve.x.set(linear(times, xs));
        curve.y.set(linear(times, ys));
        curve.z.set(linear(times, zs));
        return curve;
    }

    /** Sums what the group proposes until the move is done, which is where the body ends up. */
    private Vector3f integrate(LayeredMoveGroup group, float dt) {
        Vector3f travelled = new Vector3f();
        for (int tick = 0; tick < 200 && generate(group, dt) != null; tick++) {
            travelled.add(out.velocity.x * dt, out.velocity.y * dt, out.velocity.z * dt);
        }
        assertTrue(group.isEmpty(), "the move must end on its own");
        return travelled;
    }
}

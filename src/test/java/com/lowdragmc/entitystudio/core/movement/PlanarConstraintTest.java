package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The arithmetic a plane constraint is made of</b> — the half that lives in the solver.
 *
 * <p>Both operations look trivial and both have a case that is not: a normal nobody normalised, and
 * a position far enough from the origin that subtracting it in float loses the answer.
 */
class PlanarConstraintTest {

    private static final float EPS = 1e-4f;

    @Test
    void projectionTakesOutWhatPointsOffThePlane() {
        Vector3f v = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(v, new Vector3f(0f, 0f, 1f));
        assertEquals(3f, v.x, EPS);
        assertEquals(4f, v.y, EPS);
        assertEquals(0f, v.z, EPS, "the component along the normal is gone");
    }

    /**
     * ⚠️ A normal nobody normalised. Dividing by its length squared is what makes {@code (0,0,2)}
     * the same plane as {@code (0,0,1)}; without it the projection over-corrects by the square of
     * the length and sends the vector out the other side.
     */
    @Test
    void aNormalThatIsNotUnitLengthNamesTheSamePlane() {
        Vector3f loose = new Vector3f(3f, 4f, 5f);
        Vector3f unit = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(loose, new Vector3f(0f, 0f, 7f));
        MovementUtils.projectOntoPlane(unit, new Vector3f(0f, 0f, 1f));
        assertEquals(unit.x, loose.x, EPS);
        assertEquals(unit.y, loose.y, EPS);
        assertEquals(unit.z, loose.z, EPS);
    }

    /** ⚠️ A zero normal names no plane, and leaves the body free rather than freezing it. */
    @Test
    void aZeroNormalLeavesTheVectorAlone() {
        Vector3f v = new Vector3f(3f, 4f, 5f);
        MovementUtils.projectOntoPlane(v, new Vector3f());
        assertEquals(3f, v.x, EPS);
        assertEquals(4f, v.y, EPS);
        assertEquals(5f, v.z, EPS);
    }

    /** A diagonal plane, so the projection is doing something an axis test could not tell apart. */
    @Test
    void aDiagonalPlaneIsProjectedOnto() {
        Vector3f normal = new Vector3f(1f, 0f, 1f);
        Vector3f v = new Vector3f(2f, 5f, 0f);
        MovementUtils.projectOntoPlane(v, normal);
        assertEquals(0f, v.dot(normal), EPS, "what is left lies in the plane");
        assertEquals(5f, v.y, EPS, "and the part that was already in it is untouched");
    }

    @Test
    void offPlaneMeasuresTheDistanceInUnitsOfTheNormal() {
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double plane = 64.5;
        assertEquals(0f, MovementUtils.offPlane(10, 70, 64.5, normal, plane), EPS);
        assertEquals(1.5f, MovementUtils.offPlane(10, 70, 66.0, normal, plane), EPS);
        assertEquals(-2f, MovementUtils.offPlane(10, 70, 62.5, normal, plane), EPS);
    }

    /**
     * ⚠️ The number is <b>in units of the normal</b>, not in blocks — a longer normal gives a
     * smaller number for the same drift. What has to be the same either way is the correction the
     * caller builds from it, {@code normal × off}, and that is what this asserts.
     *
     * <p>Worth stating as its own test because the obvious version of it ("a loose normal measures
     * the same distance") is false, and was written that way first.
     */
    @Test
    void theCorrectionIsUnaffectedByTheNormalsLength() {
        Vector3f unit = new Vector3f(0f, 0f, 1f);
        Vector3f loose = new Vector3f(0f, 0f, 9f);

        Vector3f fromUnit = new Vector3f(unit)
                .mul(MovementUtils.offPlane(10, 70, 66.0, unit, MovementUtils.planeOffset(10, 70, 64.5, unit)));
        Vector3f fromLoose = new Vector3f(loose)
                .mul(MovementUtils.offPlane(10, 70, 66.0, loose, MovementUtils.planeOffset(10, 70, 64.5, loose)));

        assertEquals(fromUnit.z, fromLoose.z, EPS);
        assertEquals(1.5f, fromUnit.z, EPS, "and it is the drift, in blocks");
    }

    /**
     * ⚠️⚠️⚠️ <b>Out where a float cannot name a coordinate at all.</b>
     *
     * <p>A Minecraft coordinate runs to 30,000,000 and a float has 24 bits of mantissa: one float
     * step out there is 2 blocks. The first version of this feature stored the plane as a
     * {@code Vector3f} origin, and every game test failed by half a block — GameTest places its
     * structures at coordinates like 10,875,603, which is how it was caught.
     *
     * <p>⭐ The <b>position along the plane</b> is large as well as the offset, so this is not just
     * about the subtraction: it is why the dot product is taken in doubles too.
     */
    @Test
    void theDistanceSurvivesFarFromSpawn() {
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double far = 29_000_000.0;
        double plane = MovementUtils.planeOffset(far, 70, 10_875_603.5, normal);
        assertEquals(0.2f, MovementUtils.offPlane(far, 70, 10_875_603.7, normal, plane), 1e-3f);
        assertEquals(0f, MovementUtils.offPlane(far, 70, 10_875_603.5, normal, plane), 1e-4f);
    }

    /** ⚠️ Zero is zero: a body exactly on its plane is not nudged. */
    @Test
    void aZeroNormalMeasuresNoDistance() {
        assertEquals(0f, MovementUtils.offPlane(10, 20, 30, new Vector3f(), 0), EPS);
    }

    /** {@code planeOffset} names the plane a point is already on, which is the caller's usual start. */
    @Test
    void planeOffsetNamesThePlaneAPointIsOn() {
        Vector3f normal = new Vector3f(1f, 0f, 1f);
        double plane = MovementUtils.planeOffset(3, 70, 5, normal);
        assertEquals(0f, MovementUtils.offPlane(3, 70, 5, normal, plane), EPS);
        assertEquals(
                0f,
                MovementUtils.offPlane(4, 70, 4, normal, plane),
                EPS,
                "and every other point on the same plane reads zero too");
    }

    // ---- the other half: a body that has drifted off is pulled back ----
    //
    // ⭐ This used to be untestable here. It needs a position, MoveState had none, so the pull-back
    // lived in a MoveExecutor wrapper in the runtime and only a game test could reach it.

    /** Records what the solver asked the world to do, and grants it. */
    private static final class Recording implements MoveExecutor {

        final Vector3f asked = new Vector3f();
        int sweeps;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            asked.add(delta);
            sweeps++;
        }
    }

    /** A mode that proposes nothing and sweeps whatever it was given. */
    private record Still(String id) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that proposes a step pointing diagonally across the plane. */
    private record Walker(String id) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(4f, 0f, 4f);
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that sweeps, then hands half the tick to {@code other}. */
    private record HalfWay(String id, String other) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            proposed.requestMode(other, input.dt * 0.5f);
        }
    }

    private static SharedSettings heldAt(double planeZ) {
        SharedSettings settings = SharedSettings.defaults();
        PlanarConstraintSettings plane = settings.get(PlanarConstraintSettings.TYPE);
        plane.constrainToPlane = true;
        plane.planeConstraintNormal.set(0f, 0f, 1f);
        plane.planeConstraintOffset = planeZ;
        return settings;
    }

    private static MoveState standingAt(double x, double y, double z) {
        MoveState state = new MoveState();
        state.modeId = "test:still";
        state.setLocationWorld(x, y, z);
        return state;
    }

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = 1f / 20f;
        return input;
    }

    /**
     * ⭐⭐⭐ <b>A body that has drifted off its plane is pulled back.</b>
     *
     * <p>And something always has moved it: vanilla's collision slides a body along a wall, a boat
     * or another entity shoves it, a piston pushes it, an instant effect teleports it — none of
     * which goes through a proposal, so taking the off-plane part out of the proposal is only half
     * a constraint. Without this half the constraint is a slow leak that holds for a minute and then
     * quietly stops being true.
     */
    @Test
    void aBodyOffItsPlaneIsPulledBack() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(
                standingAt(0, 64, 64.8), tick(), new MoveEnv(), heldAt(64.5), table, world, new MoveSolver.Scratch());

        assertEquals(-0.3f, world.asked.z, EPS, "back toward the plane, through the sweep");
    }

    /** A body already on its plane is not nudged — the ordinary case, every tick, for ever. */
    @Test
    void aBodyOnItsPlaneIsLeftAlone() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(
                standingAt(0, 64, 64.5), tick(), new MoveEnv(), heldAt(64.5), table, world, new MoveSolver.Scratch());

        assertEquals(0f, world.asked.z, EPS);
    }

    /**
     * ⚠️ <b>And a step that points across the plane never happens.</b>
     *
     * <p>The other half of the direction rule, and the half the pull-back hides: without it the body
     * walks off the plane and is dragged back on the <i>next</i> tick, which is a body that shivers
     * against its own constraint rather than one held by it.
     */
    @Test
    void aStepAcrossThePlaneIsNotTaken() {
        ModeTable table = new ModeTable().put(new Walker("test:still")).starting("test:still");
        MoveState state = standingAt(0, 64, 64.5);
        Recording world = new Recording();

        MoveSolver.step(state, tick(), new MoveEnv(), heldAt(64.5), table, world, new MoveSolver.Scratch());

        assertEquals(0f, world.asked.z, EPS, "nothing was asked across the plane");
        assertEquals(64.5, state.locationZ(), 1e-4, "so the body is still on it");
        assertTrue(world.asked.x > 0f, "and it did travel along the plane");
    }

    /**
     * ⚠️⚠️⚠️ <b>A tick sliced in two does not correct twice.</b>
     *
     * <p>The pull-back is computed per slice, which is right — but only because the state's location
     * follows the body through every sweep. Were it not tracked, the second slice would read the
     * position the tick started at, find the same drift again, and ask for the whole correction a
     * second time: a body that overshoots its plane on exactly the ticks a mode changed.
     */
    @Test
    void aSlicedTickDoesNotCorrectTwice() {
        ModeTable table = new ModeTable()
                .put(new HalfWay("test:first", "test:still"))
                .put(new Still("test:still"))
                .starting("test:first");
        MoveState state = standingAt(0, 64, 64.8);
        state.modeId = "test:first";
        Recording world = new Recording();

        MoveSolver.step(state, tick(), new MoveEnv(), heldAt(64.5), table, world, new MoveSolver.Scratch());

        assertEquals(2, world.sweeps, "the tick really was sliced in two");
        assertEquals(-0.3f, world.asked.z, EPS, "and the drift was corrected once");
        assertEquals(64.5, state.locationZ(), 1e-4, "leaving the body on its plane");
    }

    /**
     * ⚠️ <b>The velocity is projected as well as the step.</b> The velocity becomes
     * {@code state.velocity}, so an off-plane component left in it is speed the body may never use
     * — and spends all at once the instant the constraint is lifted.
     */
    @Test
    void theVelocityIsFlattenedOntoThePlaneToo() {
        MoveState state = standingAt(0, 64, 64.5);
        state.velocity.set(3f, 0f, 9f);
        SharedSettings settings = heldAt(64.5);
        // a mode that simply re-proposes the body's own velocity, which is what a real one does
        ModeTable moving = new ModeTable()
                .put(new MovementMode() {
                    @Override
                    public String id() {
                        return "test:still";
                    }

                    @Override
                    public void generateMove(
                            MoveState s, MoveInput input, MoveEnv env, SharedSettings set, ProposedMove out) {
                        out.velocity.set(s.velocity);
                        out.delta.set(s.velocity).mul(input.dt);
                    }

                    @Override
                    public void simulate(
                            MoveState s,
                            MoveInput input,
                            MoveEnv env,
                            SharedSettings set,
                            ProposedMove proposed,
                            MoveExecutor executor,
                            MoveExecutor.SweepResult scratch) {
                        scratch.reset();
                        executor.sweep(proposed.delta, scratch);
                        s.velocity.set(proposed.velocity);
                    }
                })
                .starting("test:still");

        MoveSolver.step(state, tick(), new MoveEnv(), settings, moving, new Recording(), new MoveSolver.Scratch());

        assertEquals(3f, state.velocity.x, EPS, "along the plane, untouched");
        assertEquals(0f, state.velocity.z, EPS, "across it, gone");
    }

    /**
     * ⚠️⚠️⚠️ <b>Far from spawn, which is where the first version of this feature died.</b>
     *
     * <p>It stored the plane as a {@code Vector3f} origin and every game test failed by half a
     * block, because GameTest places its structures at coordinates like 10,875,603 where one float
     * step is a whole block. The solver's half now reads the position out of the state, so this
     * asserts that the state's doubles survive all the way to the correction the sweep is asked for.
     */
    @Test
    void thePullBackWorksFarFromSpawn() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();
        double far = 10_875_603.5;

        MoveSolver.step(
                standingAt(29_000_000.0, 64, far + 0.2),
                tick(),
                new MoveEnv(),
                heldAt(far),
                table,
                world,
                new MoveSolver.Scratch());

        assertEquals(-0.2f, world.asked.z, 1e-3f);
    }
}

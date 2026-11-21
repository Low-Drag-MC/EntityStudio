package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The nodes that go on from frame to frame, each called as the method it is, time after time, with a clock the test
 * sets. What is expected is worked out here by hand, frame by frame.
 */
class RigSimulationUnitsTest {

    private static final float EPS = 1e-5f;
    private static final float QUARTER = (float) (Math.PI / 2);
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    private static final Vector3fc Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc Z = new Vector3f(0f, 0f, 1f);

    /** A clock a test sets. */
    private static final class Clock implements RigClock {
        float delta;

        Clock(float delta) {
            this.delta = delta;
        }

        @Override
        public float deltaTime() {
            return delta;
        }

        @Override
        public float absoluteTime() {
            return 0f;
        }
    }

    private static Vector3f v(float x, float y, float z) {
        return new Vector3f(x, y, z);
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static Vector3f turned(Quaternionf rotation, Vector3fc vector) {
        return rotation.transform(new Vector3f(vector));
    }

    // ---------------------------------------------------------------------------------------------- accumulate

    @Test
    void aSumKeptRunning() {
        Clock clock = new Clock(0.5f);
        RigSimulationUnits.FloatState state = new RigSimulationUnits.FloatState();
        assertEquals(
                11f, RigSimulationUnits.accumulateAdd(1f, 10f, false, state, clock), EPS, "the start and one more");
        assertEquals(12f, RigSimulationUnits.accumulateAdd(1f, 10f, false, state, clock), EPS);
        assertEquals(12.5f, RigSimulationUnits.accumulateAdd(1f, 10f, true, state, clock), EPS, "one a second");

        RigSimulationUnits.VectorState vectors = new RigSimulationUnits.VectorState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.accumulateAddVector(v(1f, 0f, -2f), v(0f, 5f, 0f), false, r, vectors, clock);
        near(1f, 5f, -2f, r);
        RigSimulationUnits.accumulateAddVector(v(1f, 0f, -2f), v(0f, 5f, 0f), true, r, vectors, clock);
        near(1.5f, 5f, -3f, r);
    }

    @Test
    void aProductKeptRunning() {
        Clock clock = new Clock(0.5f);
        RigSimulationUnits.FloatState state = new RigSimulationUnits.FloatState();
        assertEquals(2f, RigSimulationUnits.accumulateMul(2f, 1f, false, state, clock), EPS);
        assertEquals(4f, RigSimulationUnits.accumulateMul(2f, 1f, false, state, clock), EPS);
        // doubling in a second is half as much again in half of one
        assertEquals(6f, RigSimulationUnits.accumulateMul(2f, 1f, true, state, clock), EPS);

        RigSimulationUnits.VectorState vectors = new RigSimulationUnits.VectorState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.accumulateMulVector(v(2f, 1f, 0.5f), v(1f, 3f, 8f), false, r, vectors, clock);
        near(2f, 3f, 4f, r);
        RigSimulationUnits.accumulateMulVector(v(2f, 1f, 0.5f), v(1f, 3f, 8f), true, r, vectors, clock);
        near(3f, 3f, 3f, r);
    }

    @Test
    void aRotationKeptTurningEitherWayRound() {
        Clock clock = new Clock(0.5f);
        Quaternionf quarterX = new Quaternionf().rotationX(QUARTER);
        Quaternionf quarterY = new Quaternionf().rotationY(QUARTER);
        Quaternionf r = new Quaternionf();
        // what is there, then... no: the multiplier is done first, in the space of what is there
        RigSimulationUnits.QuatState state = new RigSimulationUnits.QuatState();
        RigSimulationUnits.accumulateMulQuat(quarterY, quarterX, false, false, r, state, clock);
        // z goes to x by the quarter about y, and x stays under the quarter about x
        near(1f, 0f, 0f, turned(r, Z));
        // the other way round the multiplier turns what is there: z goes to minus y, which a quarter about y leaves
        state = new RigSimulationUnits.QuatState();
        RigSimulationUnits.accumulateMulQuat(quarterY, quarterX, true, false, r, state, clock);
        near(0f, -1f, 0f, turned(r, Z));
        // a quarter turn a second, for two halves of one
        state = new RigSimulationUnits.QuatState();
        RigSimulationUnits.accumulateMulQuat(quarterY, new Quaternionf(), false, true, r, state, clock);
        RigSimulationUnits.accumulateMulQuat(quarterY, new Quaternionf(), false, true, r, state, clock);
        near(0f, 0f, -1f, turned(r, X));
    }

    @Test
    void aTransformKeptMovingEitherWayRound() {
        Clock clock = new Clock(0.5f);
        Trs step = new Trs();
        step.translation.set(1f, 0f, 0f);
        Trs turnedStart = new Trs();
        turnedStart.rotation.rotationY(QUARTER);
        Trs r = new Trs();
        RigSimulationUnits.TransformState state = new RigSimulationUnits.TransformState();
        RigSimulationUnits.accumulateMulTransform(step, new Trs(), false, false, r, state, clock);
        RigSimulationUnits.accumulateMulTransform(step, new Trs(), false, false, r, state, clock);
        near(2f, 0f, 0f, r.translation);
        // what is there first and then the step: moved along x whatever way it faces
        state = new RigSimulationUnits.TransformState();
        RigSimulationUnits.accumulateMulTransform(step, turnedStart, false, false, r, state, clock);
        near(1f, 0f, 0f, r.translation);
        // the step first and then what is there: the step is taken the way it faces
        state = new RigSimulationUnits.TransformState();
        RigSimulationUnits.accumulateMulTransform(step, turnedStart, true, false, r, state, clock);
        near(0f, 0f, -1f, r.translation);
        // one along x a second, for half of one: and a thing that is not growing does not grow
        state = new RigSimulationUnits.TransformState();
        RigSimulationUnits.accumulateMulTransform(step, new Trs(), false, true, r, state, clock);
        near(0.5f, 0f, 0f, r.translation);
        near(1f, 1f, 1f, r.scale);
    }

    @Test
    void closingOnATargetByAShareEachTime() {
        Clock clock = new Clock(0.5f);
        RigSimulationUnits.FloatState state = new RigSimulationUnits.FloatState();
        assertEquals(5f, RigSimulationUnits.accumulateLerp(10f, 0f, 0.5f, false, state, clock), EPS);
        assertEquals(7.5f, RigSimulationUnits.accumulateLerp(10f, 0f, 0.5f, false, state, clock), EPS);
        // half a second of a half a second: a quarter of what is left
        assertEquals(8.125f, RigSimulationUnits.accumulateLerp(10f, 0f, 0.5f, true, state, clock), EPS);
        assertEquals(10f, RigSimulationUnits.accumulateLerp(10f, 0f, 7f, false, state, clock), EPS, "no more than all");

        RigSimulationUnits.VectorState vectors = new RigSimulationUnits.VectorState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.accumulateLerpVector(v(10f, 0f, -4f), v(0f, 0f, 0f), 0.5f, false, r, vectors, clock);
        near(5f, 0f, -2f, r);

        RigSimulationUnits.QuatState quats = new RigSimulationUnits.QuatState();
        Quaternionf q = new Quaternionf();
        RigSimulationUnits.accumulateLerpQuat(
                new Quaternionf().rotationY(QUARTER), new Quaternionf(), 0.5f, false, q, quats, clock);
        float half = (float) Math.sqrt(0.5);
        near(half, 0f, -half, turned(q, X));

        RigSimulationUnits.TransformState transforms = new RigSimulationUnits.TransformState();
        Trs target = new Trs();
        target.translation.set(4f, 0f, 0f);
        target.scale.set(3f);
        Trs t = new Trs();
        RigSimulationUnits.accumulateLerpTransform(target, new Trs(), 0.5f, false, t, transforms, clock);
        near(2f, 0f, 0f, t.translation);
        near(2f, 2f, 2f, t.scale);
    }

    @Test
    void theLeastAndTheMostAValueHasBeen() {
        RigSimulationUnits.RangeState state = new RigSimulationUnits.RangeState();
        FloatRef min = new FloatRef();
        FloatRef max = new FloatRef();
        RigSimulationUnits.accumulateRange(3f, min, max, state);
        assertEquals(3f, min.value);
        assertEquals(3f, max.value);
        RigSimulationUnits.accumulateRange(1f, min, max, state);
        RigSimulationUnits.accumulateRange(5f, min, max, state);
        RigSimulationUnits.accumulateRange(4f, min, max, state);
        assertEquals(1f, min.value);
        assertEquals(5f, max.value);

        RigSimulationUnits.VectorRangeState vectors = new RigSimulationUnits.VectorRangeState();
        Vector3f least = new Vector3f();
        Vector3f most = new Vector3f();
        RigSimulationUnits.accumulateRangeVector(v(1f, 5f, 0f), least, most, vectors);
        RigSimulationUnits.accumulateRangeVector(v(2f, 4f, -1f), least, most, vectors);
        near(1f, 4f, -1f, least);
        near(2f, 5f, 0f, most);
    }

    // --------------------------------------------------------------------------------------- from the last time

    @Test
    void howAValueHasChangedSinceItWasLastRead() {
        Clock clock = new Clock(0.1f);
        RigSimulationUnits.FloatState state = new RigSimulationUnits.FloatState();
        FloatRef delta = new FloatRef();
        FloatRef previous = new FloatRef();
        RigSimulationUnits.deltaFromPrevious(3f, delta, previous, state, clock);
        assertEquals(0f, delta.value);
        assertEquals(3f, previous.value);
        RigSimulationUnits.deltaFromPrevious(5f, delta, previous, state, clock);
        assertEquals(-2f, delta.value, EPS, "what it was less what it is");
        assertEquals(3f, previous.value);
        // a frame that takes no time does not count as a time it was read
        clock.delta = 0f;
        RigSimulationUnits.deltaFromPrevious(9f, delta, previous, state, clock);
        assertEquals(5f, previous.value);
        clock.delta = 0.1f;
        RigSimulationUnits.deltaFromPrevious(9f, delta, previous, state, clock);
        assertEquals(5f, previous.value);
        assertEquals(-4f, delta.value, EPS);

        RigSimulationUnits.VectorState vectors = new RigSimulationUnits.VectorState();
        Vector3f d = new Vector3f();
        Vector3f p = new Vector3f();
        RigSimulationUnits.deltaFromPreviousVector(v(1f, 1f, 1f), d, p, vectors, clock);
        RigSimulationUnits.deltaFromPreviousVector(v(4f, 1f, 0f), d, p, vectors, clock);
        near(-3f, 0f, 1f, d);
        near(1f, 1f, 1f, p);

        RigSimulationUnits.QuatState quats = new RigSimulationUnits.QuatState();
        Quaternionf dq = new Quaternionf();
        Quaternionf pq = new Quaternionf();
        RigSimulationUnits.deltaFromPreviousQuat(new Quaternionf().rotationY(0.2f), dq, pq, quats, clock);
        RigSimulationUnits.deltaFromPreviousQuat(new Quaternionf().rotationY(0.5f), dq, pq, quats, clock);
        // the turn from what it was to what it is: three tenths about y
        near((float) Math.cos(0.3), 0f, (float) -Math.sin(0.3), turned(dq, X));
        near((float) Math.cos(0.2), 0f, (float) -Math.sin(0.2), turned(pq, X));

        RigSimulationUnits.TransformState transforms = new RigSimulationUnits.TransformState();
        Trs was = new Trs();
        was.translation.set(1f, 0f, 0f);
        Trs is = new Trs();
        is.translation.set(4f, 2f, 0f);
        Trs dt = new Trs();
        Trs pt = new Trs();
        RigSimulationUnits.deltaFromPreviousTransform(was, dt, pt, transforms, clock);
        RigSimulationUnits.deltaFromPreviousTransform(is, dt, pt, transforms, clock);
        near(3f, 2f, 0f, dt.translation);
        near(1f, 0f, 0f, pt.translation);
    }

    // ---------------------------------------------------------------------------------------- alpha interpolate

    private static float alpha(
            RigSimulationUnits.AlphaState state,
            Clock clock,
            float value,
            float scale,
            float bias,
            boolean map,
            boolean clamp,
            boolean interp,
            float up,
            float down) {
        return RigSimulationUnits.alphaInterp(
                value, scale, bias, map, 0f, 10f, 0f, 1f, clamp, 0f, 1f, interp, up, down, state, clock);
    }

    @Test
    void aNumberMadeReadyToBeAWeight() {
        Clock clock = new Clock(0.05f);
        RigSimulationUnits.AlphaState state = new RigSimulationUnits.AlphaState();
        assertEquals(1.1f, alpha(state, clock, 0.5f, 2f, 0.1f, false, false, false, 10f, 10f), EPS);
        // from a range of nothing to ten into one of nothing to one, then scaled and offset
        assertEquals(1.1f, alpha(state, clock, 5f, 2f, 0.1f, true, false, false, 10f, 10f), EPS);
        assertEquals(1f, alpha(state, clock, 5f, 2f, 0.1f, true, true, false, 10f, 10f), EPS, "kept in bounds");
        // below the range it is moved from, it comes out below the range it is moved to: minus two tenths, and the
        // tenth
        assertEquals(-0.1f, alpha(state, clock, -2f, 1f, 0.1f, true, false, false, 10f, 10f), EPS, "not kept in");

        // eased: it starts where it is first asked to be, and then covers a share of what is left
        RigSimulationUnits.AlphaState eased = new RigSimulationUnits.AlphaState();
        assertEquals(1f, alpha(eased, clock, 1f, 1f, 0f, false, false, true, 4f, 10f), EPS);
        // down at ten a second for a twentieth of one: half of what is left
        assertEquals(0.5f, alpha(eased, clock, 0f, 1f, 0f, false, false, true, 4f, 10f), EPS);
        assertEquals(0.25f, alpha(eased, clock, 0f, 1f, 0f, false, false, true, 4f, 10f), EPS);
        // up at four a second: a fifth of what is left
        assertEquals(0.4f, alpha(eased, clock, 1f, 1f, 0f, false, false, true, 4f, 10f), EPS);
    }

    @Test
    void theSameForAVectorAndForARotation() {
        Clock clock = new Clock(0.05f);
        RigSimulationUnits.AlphaVectorState state = new RigSimulationUnits.AlphaVectorState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.alphaInterpVector(
                v(1f, 2f, 3f), 2f, 1f, false, 0f, 1f, 0f, 1f, false, 0f, 1f, true, 10f, 10f, r, state, clock);
        near(3f, 5f, 7f, r);
        // each number eases on its own: half of what is left of each
        RigSimulationUnits.alphaInterpVector(
                v(0f, 2f, 5f), 2f, 1f, false, 0f, 1f, 0f, 1f, false, 0f, 1f, true, 10f, 10f, r, state, clock);
        near(2f, 5f, 9f, r);

        RigSimulationUnits.AlphaState quat = new RigSimulationUnits.AlphaState();
        Quaternionf q = new Quaternionf();
        Quaternionf quarter = new Quaternionf().rotationY(QUARTER);
        RigSimulationUnits.alphaInterpQuat(
                quarter, 1f, 0f, false, 0f, 1f, 0f, 1f, false, 0f, 1f, false, 10f, 10f, q, quat, clock);
        near(0f, 0f, -1f, turned(q, X));
        RigSimulationUnits.alphaInterpQuat(
                quarter, 0.5f, 0f, false, 0f, 1f, 0f, 1f, false, 0f, 1f, false, 10f, 10f, q, quat, clock);
        float half = (float) Math.sqrt(0.5);
        near(half, 0f, -half, turned(q, X));
        RigSimulationUnits.alphaInterpQuat(
                quarter, 0f, 0f, false, 0f, 1f, 0f, 1f, false, 0f, 1f, false, 10f, 10f, q, quat, clock);
        near(1f, 0f, 0f, turned(q, X));
    }

    // ------------------------------------------------------------------------------------------------- history

    @Test
    void theMeanOfTheLastSoManyValues() {
        RigSimulationUnits.AverageState state = new RigSimulationUnits.AverageState();
        assertEquals(1f, RigSimulationUnits.averageOverTime(1f, 4, state), EPS);
        assertEquals(1f, RigSimulationUnits.averageOverTime(1f, 4, state), EPS);
        assertEquals(2f, RigSimulationUnits.averageOverTime(4f, 4, state), EPS);
        assertEquals(3f, RigSimulationUnits.averageOverTime(6f, 4, state), EPS);
        // the fifth takes the place of the first: five, one, four and six
        assertEquals(4f, RigSimulationUnits.averageOverTime(5f, 4, state), EPS);
        assertEquals(7f, RigSimulationUnits.averageOverTime(7f, 0, state), EPS, "of none, the value itself");

        RigSimulationUnits.VectorAverageState vectors = new RigSimulationUnits.VectorAverageState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.averageOverTimeVector(v(1f, 0f, 0f), 2, r, vectors);
        RigSimulationUnits.averageOverTimeVector(v(3f, 4f, 0f), 2, r, vectors);
        near(2f, 2f, 0f, r);
        RigSimulationUnits.averageOverTimeVector(v(5f, 0f, 0f), 2, r, vectors);
        near(4f, 2f, 0f, r);

        RigSimulationUnits.TransformAverageState transforms = new RigSimulationUnits.TransformAverageState();
        Trs a = new Trs();
        a.translation.set(2f, 0f, 0f);
        Trs b = new Trs();
        b.translation.set(4f, 2f, 0f);
        b.rotation.rotationY(QUARTER);
        b.scale.set(3f);
        Trs t = new Trs();
        RigSimulationUnits.averageOverTimeTransform(a, 2, t, transforms);
        RigSimulationUnits.averageOverTimeTransform(b, 2, t, transforms);
        near(3f, 1f, 0f, t.translation);
        near(2f, 2f, 2f, t.scale);
        // halfway between no turn and a quarter about y
        float half = (float) Math.sqrt(0.5);
        near(half, 0f, -half, turned(t.rotation, X));
        near(0f, 1f, 0f, turned(t.rotation, Y));
    }

    @Test
    void whatAValueWasAWhileAgo() {
        Clock clock = new Clock(0.1f);
        RigSimulationUnits.FloatHistoryState state = new RigSimulationUnits.FloatHistoryState();
        // a value that goes up by one each tenth of a second; a quarter of a second ago it was two and a half less
        float[] expected = {0f, 0f, 0f, 0.5f, 1.5f, 2.5f};
        for (int frame = 0; frame < expected.length; frame++) {
            assertEquals(
                    expected[frame],
                    RigSimulationUnits.valueOverTime(frame, 0.25f, 16, 1.5f, state, clock),
                    EPS,
                    "frame " + frame);
        }
        // nearer than the newest it remembers: between that and now
        assertEquals(5.5f, RigSimulationUnits.valueOverTime(6f, 0.05f, 16, 1.5f, state, clock), EPS);
        assertEquals(7f, RigSimulationUnits.valueOverTime(7f, 0f, 16, 1.5f, state, clock), EPS);
        assertEquals(9f, RigSimulationUnits.valueOverTime(9f, 0.25f, 0, 1.5f, state, clock), EPS, "nothing kept");

        RigSimulationUnits.VectorHistoryState vectors = new RigSimulationUnits.VectorHistoryState();
        Vector3f r = new Vector3f();
        for (int frame = 0; frame < 5; frame++) {
            RigSimulationUnits.valueOverTimeVector(v(frame, 0f, -frame), 0.25f, 16, 1.5f, r, vectors, clock);
        }
        near(1.5f, 0f, -1.5f, r);

        RigSimulationUnits.TransformHistoryState transforms = new RigSimulationUnits.TransformHistoryState();
        Trs t = new Trs();
        Trs now = new Trs();
        for (int frame = 0; frame < 5; frame++) {
            now.translation.set(frame, 0f, 0f);
            RigSimulationUnits.valueOverTimeTransform(now, 0.25f, 16, 1.5f, t, transforms, clock);
        }
        near(1.5f, 0f, 0f, t.translation);
    }

    @Test
    void whatAValueWasAWhileAgoGoesByTheTimeTheFramesTook() {
        // the numbers of Unreal's own test: a second a frame, the value two more each frame, asked half a second back
        Clock clock = new Clock(1f);
        RigSimulationUnits.FloatHistoryState state = new RigSimulationUnits.FloatHistoryState();
        float[] expected = {2f, 3f, 5f, 7f, 9f, 11f};
        for (int frame = 0; frame < expected.length; frame++) {
            assertEquals(
                    expected[frame],
                    RigSimulationUnits.valueOverTime(2f * (frame + 1), 0.5f, 16, 5f, state, clock),
                    EPS,
                    "frame " + frame);
        }
        // no time going by: the newest it remembers is now, and each one before it a second further back
        clock.delta = 0f;
        assertEquals(9f, RigSimulationUnits.valueOverTime(12f, 1.5f, 16, 5f, state, clock), EPS);
        assertEquals(7f, RigSimulationUnits.valueOverTime(12f, 2.5f, 16, 5f, state, clock), EPS);
        assertEquals(5f, RigSimulationUnits.valueOverTime(12f, 3.5f, 16, 5f, state, clock), EPS);
        // a frame of three seconds, in which the value went from 12 to 18: a second ago is two thirds of the way
        clock.delta = 3f;
        assertEquals(16f, RigSimulationUnits.valueOverTime(18f, 1f, 16, 5f, state, clock), EPS);
        // and what was a second and a half back before that frame is four and a half back after it
        clock.delta = 0f;
        assertEquals(9f, RigSimulationUnits.valueOverTime(18f, 4.5f, 16, 5f, state, clock), EPS);

        // fewer values remembered than there are frames: one every third frame here, and the times still hold
        Clock fine = new Clock(0.1f);
        RigSimulationUnits.FloatHistoryState few = new RigSimulationUnits.FloatHistoryState();
        for (int frame = 0; frame < 8; frame++) {
            RigSimulationUnits.valueOverTime(frame, 0.35f, 4, 0.9f, few, fine);
        }
        assertEquals(4.5f, RigSimulationUnits.valueOverTime(8f, 0.35f, 4, 0.9f, few, fine), EPS);
    }

    // --------------------------------------------------------------------------------------------------- clocks

    @Test
    void timeAddedUpAndTimeGoingRound() {
        Clock clock = new Clock(0.5f);
        RigSimulationUnits.FloatState state = new RigSimulationUnits.FloatState();
        assertEquals(0.5f, RigSimulationUnits.accumulatedTime(1f, state, clock), EPS);
        assertEquals(1f, RigSimulationUnits.accumulatedTime(1f, state, clock), EPS);
        assertEquals(2f, RigSimulationUnits.accumulatedTime(2f, state, clock), EPS);

        clock.delta = 0.4f;
        RigSimulationUnits.LoopState loop = new RigSimulationUnits.LoopState();
        FloatRef absolute = new FloatRef();
        FloatRef relative = new FloatRef();
        FloatRef flipFlop = new FloatRef();
        BoolRef even = new BoolRef();
        RigSimulationUnits.timeLoop(1f, 1f, false, absolute, relative, flipFlop, even, loop, clock);
        RigSimulationUnits.timeLoop(1f, 1f, false, absolute, relative, flipFlop, even, loop, clock);
        assertEquals(0.8f, relative.value, EPS);
        assertEquals(0.8f, flipFlop.value, EPS);
        assertTrue(even.value);
        // round once: two tenths into the second round, which counts back down
        RigSimulationUnits.timeLoop(1f, 1f, false, absolute, relative, flipFlop, even, loop, clock);
        assertEquals(1.2f, absolute.value, EPS);
        assertEquals(0.2f, relative.value, EPS);
        assertEquals(0.8f, flipFlop.value, EPS);
        assertFalse(even.value);
        // as a share of a round twice as long
        loop = new RigSimulationUnits.LoopState();
        RigSimulationUnits.timeLoop(1f, 2f, true, absolute, relative, flipFlop, even, loop, clock);
        assertEquals(0.2f, relative.value, EPS);
        assertEquals(0.4f, absolute.value, EPS);
    }

    @Test
    void aTimerSaysWhenItStartsWhileItRunsAndWhenItIsDone() {
        Clock clock = new Clock(0.4f);
        RigSimulationUnits.TimerState state = new RigSimulationUnits.TimerState();
        BoolRef started = new BoolRef();
        BoolRef running = new BoolRef();
        BoolRef finished = new BoolRef();
        FloatRef time = new FloatRef();
        FloatRef ratio = new FloatRef();
        RigSimulationUnits.timerValue(false, 1f, 1f, false, started, running, finished, time, ratio, state, clock);
        assertTrue(started.value && running.value && !finished.value);
        assertEquals(0.4f, time.value, EPS);
        assertEquals(0.4f, ratio.value, EPS);
        RigSimulationUnits.timerValue(false, 1f, 1f, false, started, running, finished, time, ratio, state, clock);
        assertTrue(!started.value && running.value && !finished.value);
        RigSimulationUnits.timerValue(false, 1f, 1f, false, started, running, finished, time, ratio, state, clock);
        assertTrue(!started.value && !running.value && finished.value, "past a second on its third reading");
        assertEquals(1f, time.value, EPS);
        assertEquals(1f, ratio.value, EPS);
        RigSimulationUnits.timerValue(false, 1f, 1f, false, started, running, finished, time, ratio, state, clock);
        assertTrue(!started.value && !running.value && !finished.value, "done, and says so once");
        RigSimulationUnits.timerValue(true, 1f, 1f, false, started, running, finished, time, ratio, state, clock);
        assertTrue(started.value && running.value, "started again");

        // one that repeats starts again the reading after it is done
        RigSimulationUnits.TimerState again = new RigSimulationUnits.TimerState();
        for (int k = 0; k < 3; k++) {
            RigSimulationUnits.timerValue(false, 1f, 1f, true, started, running, finished, time, ratio, again, clock);
        }
        assertTrue(finished.value && running.value);
        RigSimulationUnits.timerValue(false, 1f, 1f, true, started, running, finished, time, ratio, again, clock);
        assertTrue(started.value && running.value && !finished.value);
        assertEquals(0.4f, time.value, EPS);
    }

    // ------------------------------------------------------------------------------------ springs and damping

    @Test
    void aPointDrawnToATargetWithASpeedOfItsOwn() {
        Clock clock = new Clock(0.1f);
        RigSimulationUnits.PointState state = new RigSimulationUnits.PointState();
        Vector3f position = new Vector3f();
        Vector3f velocity = new Vector3f();
        Vector3f acceleration = new Vector3f();
        RigSimulationUnits.verlet(
                v(1f, 0f, 0f), 64f, 0f, 5f, v(0f, 0f, 0f), position, velocity, acceleration, state, clock);
        near(1f, 0f, 0f, position);
        near(0f, 0f, 0f, velocity);
        // the target one further on: pulled at 64, of which half is taken up in a tenth of a second at 5
        RigSimulationUnits.verlet(
                v(2f, 0f, 0f), 64f, 0f, 5f, v(0f, 0f, 0f), position, velocity, acceleration, state, clock);
        near(32f, 0f, 0f, velocity);
        near(4.2f, 0f, 0f, position);
        near(320f, 0f, 0f, acceleration);
        // damped: a quarter of its speed lost each time
        RigSimulationUnits.PointState damped = new RigSimulationUnits.PointState();
        RigSimulationUnits.verlet(
                v(1f, 0f, 0f), 64f, 0.25f, 5f, v(0f, 0f, 0f), position, velocity, acceleration, damped, clock);
        RigSimulationUnits.verlet(
                v(2f, 0f, 0f), 64f, 0.25f, 5f, v(0f, 0f, 0f), position, velocity, acceleration, damped, clock);
        near(24f, 0f, 0f, velocity);
    }

    @Test
    void movingTowardsATargetByWhatAFrameCovers() {
        Clock clock = new Clock(0.1f);
        // a tenth of a second at a lag of two tenths leaves what e to minus a half does, near enough
        float left = (float) Math.exp(-0.5);
        assertEquals(10f * left, RigSimulationUnits.damp(10f, 0f, 0.2f, clock), 0.01f);
        assertEquals(4f + 6f * left, RigSimulationUnits.damp(10f, 4f, 0.2f, clock), 0.01f);
        assertEquals(4f, RigSimulationUnits.damp(10f, 4f, 0f, clock), "with no lag it is the target");
        Vector3f r = new Vector3f();
        RigSimulationUnits.dampVector(v(10f, 0f, -10f), v(0f, 0f, 0f), 0.2f, r, clock);
        assertTrue(r.distance(10f * left, 0f, -10f * left) < 0.02f, r.toString());
        Quaternionf q = new Quaternionf();
        RigSimulationUnits.dampQuat(new Quaternionf().rotationY(1f), new Quaternionf(), 0.2f, q, clock);
        Vector3f x = turned(q, X);
        assertTrue(x.distance((float) Math.cos(left), 0f, (float) -Math.sin(left)) < 0.002f, x.toString());
    }

    @Test
    void aSpringThatNeverOvershoots() {
        Clock clock = new Clock(0.1f);
        // from one towards nothing at a lag of two tenths: the spring's own answer is (1 + 10 t) e to minus 10 t
        float decay = (float) Math.exp(-1.0);
        FloatRef velocity = new FloatRef();
        float value = RigSimulationUnits.springDamp(1f, 0f, 0f, 0.2f, velocity, clock);
        assertEquals(2f * decay, value, 0.005f);
        assertEquals(-10f * decay, velocity.value, 0.02f);
        assertEquals(7f, RigSimulationUnits.springDamp(1f, 3f, 7f, 0f, velocity, clock), "with no lag, the target");
        assertEquals(0f, velocity.value);
        // carried on from frame to frame it gets there and stops
        float at = 1f;
        float speed = 0f;
        for (int frame = 0; frame < 60; frame++) {
            at = RigSimulationUnits.springDamp(at, speed, 0f, 0.2f, velocity, clock);
            speed = velocity.value;
            assertTrue(at >= -1e-4f, "and never goes past: " + at);
        }
        assertEquals(0f, at, 1e-3f);

        Vector3f r = new Vector3f();
        Vector3f v = new Vector3f();
        RigSimulationUnits.springDampVector(v(1f, 0f, -1f), v(0f, 0f, 0f), v(0f, 0f, 0f), 0.2f, r, v, clock);
        assertTrue(r.distance(2f * decay, 0f, -2f * decay) < 0.01f, r.toString());
        assertTrue(v.distance(-10f * decay, 0f, 10f * decay) < 0.04f, v.toString());

        // a rotation one radian about y from its target: the same numbers, as an angle
        Quaternionf q = new Quaternionf();
        RigSimulationUnits.springDampQuat(
                new Quaternionf().rotationY(1f), v(0f, 0f, 0f), new Quaternionf(), 0.2f, q, v, clock);
        float angle = 2f * decay;
        Vector3f x = turned(q, X);
        assertTrue(x.distance((float) Math.cos(angle), 0f, (float) -Math.sin(angle)) < 0.01f, x.toString());
        assertTrue(v.distance(0f, -10f * decay, 0f) < 0.04f, v.toString());
    }

    // ---------------------------------------------------------------------------------------- noise and chance

    @Test
    void noiseIsTheSameAtTheSamePlaceAndMovesOnWithTime() {
        // worked out by hand from the table: halfway between 0 and 1, and a quarter of the way from 1 to 2
        assertEquals(0f, RigSimulationUnits.perlin(0f), EPS);
        assertEquals(0f, RigSimulationUnits.perlin(7f), EPS);
        assertEquals(0.375f, RigSimulationUnits.perlin(0.5f), EPS);
        assertEquals(0.18969727f, RigSimulationUnits.perlin(1.25f), EPS);

        Clock clock = new Clock(0.5f);
        RigSimulationUnits.NoiseState state = new RigSimulationUnits.NoiseState();
        // standing still it is the same number, moved into the range asked for
        assertEquals(18.75f, RigSimulationUnits.noise(0.5f, 0f, 1f, 10f, 20f, state, clock), 1e-4f);
        assertEquals(18.75f, RigSimulationUnits.noise(0.5f, 0f, 1f, 10f, 20f, state, clock), 1e-4f);
        assertEquals(0.68969727f, RigSimulationUnits.noise(0.5f, 0f, 2.5f, 0f, 1f, state, clock), EPS);
        // moving on at a half a second: the second reading is three quarters of a unit along
        RigSimulationUnits.NoiseState moving = new RigSimulationUnits.NoiseState();
        RigSimulationUnits.noise(0.5f, 0.5f, 1f, 0f, 1f, moving, clock);
        assertEquals(
                RigSimulationUnits.perlin(0.75f) + 0.5f,
                RigSimulationUnits.noise(0.5f, 0.5f, 1f, 0f, 1f, moving, clock),
                EPS);

        RigSimulationUnits.VectorState vectors = new RigSimulationUnits.VectorState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.noiseVector(v(0.5f, 1.25f, 3f), v(0f, 0f, 0f), v(1f, 1f, 1f), 0f, 1f, r, vectors, clock);
        near(0.875f, 0.68969727f, 0.5f, r);
    }

    /** The first number the run from a seed gives, worked out here without the node. */
    private static float firstOfRun(int seed) {
        int next = (int) (seed * 196314165L + 907633515L);
        return Float.intBitsToFloat(0x3f800000 | (next & 0x007fffff)) - 1f;
    }

    @Test
    void chanceIsTheSameRunFromTheSameSeed() {
        Clock clock = new Clock(0.4f);
        RigSimulationUnits.RandomState a = new RigSimulationUnits.RandomState();
        RigSimulationUnits.RandomState b = new RigSimulationUnits.RandomState();
        float first = RigSimulationUnits.randomFloat(217, 0f, 1f, 0f, a, clock);
        assertEquals(firstOfRun(217), first, 0f);
        assertTrue(first >= 0f && first < 1f);
        float second = RigSimulationUnits.randomFloat(217, 0f, 1f, 0f, a, clock);
        assertNotEquals(first, second, "with no duration, another each time");
        assertEquals(first, RigSimulationUnits.randomFloat(217, 0f, 1f, 0f, b, clock), 0f);
        assertEquals(second, RigSimulationUnits.randomFloat(217, 0f, 1f, 0f, b, clock), 0f);
        // another seed is another run, and starts it over
        assertEquals(firstOfRun(5), RigSimulationUnits.randomFloat(5, 0f, 1f, 0f, a, clock), 0f);
        assertEquals(10f + 5f * firstOfRun(9), RigSimulationUnits.randomFloat(9, 10f, 15f, 0f, a, clock), 1e-5f);

        // a number stands for its duration: a second, at four tenths a reading, is three readings
        RigSimulationUnits.RandomState held = new RigSimulationUnits.RandomState();
        float stands = RigSimulationUnits.randomFloat(217, 0f, 1f, 1f, held, clock);
        assertEquals(stands, RigSimulationUnits.randomFloat(217, 0f, 1f, 1f, held, clock), 0f);
        assertEquals(stands, RigSimulationUnits.randomFloat(217, 0f, 1f, 1f, held, clock), 0f);
        assertNotEquals(stands, RigSimulationUnits.randomFloat(217, 0f, 1f, 1f, held, clock));
        // and below nothing, for ever
        RigSimulationUnits.RandomState forEver = new RigSimulationUnits.RandomState();
        float only = RigSimulationUnits.randomFloat(217, 0f, 1f, -1f, forEver, clock);
        for (int k = 0; k < 20; k++) {
            assertEquals(only, RigSimulationUnits.randomFloat(217, 0f, 1f, -1f, forEver, clock), 0f);
        }
    }

    @Test
    void wholeNumbersAndVectorsByChanceStayInTheirRange() {
        Clock clock = new Clock(0.1f);
        RigSimulationUnits.RandomState state = new RigSimulationUnits.RandomState();
        boolean[] seen = new boolean[4];
        for (int k = 0; k < 200; k++) {
            int drawn = RigSimulationUnits.randomInt(217, 3, 6, 0f, state, clock);
            assertTrue(drawn >= 3 && drawn <= 6, "drawn " + drawn);
            seen[drawn - 3] = true;
        }
        assertTrue(seen[0] && seen[1] && seen[2] && seen[3], "the least and the most included");
        assertEquals(8, RigSimulationUnits.randomInt(217, 8, 2, 0f, state, clock), "a most below the least");

        RigSimulationUnits.RandomState vectors = new RigSimulationUnits.RandomState();
        Vector3f r = new Vector3f();
        RigSimulationUnits.randomVector(217, -1f, 1f, 0f, r, vectors, clock);
        assertTrue(Math.abs(r.x) <= 1f && Math.abs(r.y) <= 1f && Math.abs(r.z) <= 1f, r.toString());
        // its three numbers are the next three of the run
        RigSimulationUnits.RandomState run = new RigSimulationUnits.RandomState();
        float x = RigSimulationUnits.randomFloat(217, -1f, 1f, 0f, run, clock);
        float y = RigSimulationUnits.randomFloat(217, -1f, 1f, 0f, run, clock);
        float z = RigSimulationUnits.randomFloat(217, -1f, 1f, 0f, run, clock);
        near(x, y, z, r);
    }

    // ------------------------------------------------------------------------------------ spring interpolate

    /** One frame of a spring that keeps its own place. */
    private static float spring(
            float target,
            float strength,
            float damping,
            float force,
            RigSimulationUnits.FloatSpringState state,
            Clock clock,
            FloatRef velocity) {
        FloatRef result = new FloatRef();
        RigSimulationUnits.springInterpFloat(
                target, strength, damping, force, false, 0f, 0f, false, result, velocity, state, clock);
        return result.value;
    }

    @Test
    void aNumberOnASpringFollowsItsTarget() {
        Clock clock = new Clock(0.01f);
        FloatRef velocity = new FloatRef();
        RigSimulationUnits.FloatSpringState state = new RigSimulationUnits.FloatSpringState();
        // it starts out on its target, at rest
        assertEquals(0f, spring(0f, 4f, 1f, 0f, state, clock, velocity));
        assertEquals(0f, velocity.value);
        // the target jumps to one. Damped just enough not to swing, it is at 1 - (1 + wt)e^-wt after a time t,
        // with w the four swings a second as an angle: 8 pi
        float w = (float) (8.0 * Math.PI);
        float first = spring(1f, 4f, 1f, 0f, state, clock, velocity);
        assertEquals(1.0 - (1.0 + w * 0.01) * Math.exp(-w * 0.01), first, 1e-3);
        assertTrue(velocity.value > 0f);
        float last = first;
        for (int frame = 2; frame <= 200; frame++) {
            float now = spring(1f, 4f, 1f, 0f, state, clock, velocity);
            assertTrue(now >= last - 1e-5f && now <= 1f + 1e-4f, "it comes on and does not swing past: " + now);
            last = now;
        }
        assertEquals(1f, last, 1e-3f);
        assertEquals(0f, velocity.value, 1e-2f);
        // no time passing, nothing moves
        clock.delta = 0f;
        assertEquals(last, spring(5f, 4f, 1f, 0f, state, clock, velocity));

        // damped less, it swings past
        clock.delta = 0.01f;
        state = new RigSimulationUnits.FloatSpringState();
        spring(0f, 4f, 0.2f, 0f, state, clock, velocity);
        float most = 0f;
        for (int frame = 0; frame < 100; frame++) {
            most = Math.max(most, spring(1f, 4f, 0.2f, 0f, state, clock, velocity));
        }
        assertTrue(most > 1.2f, "swung past to " + most);
    }

    @Test
    void aSpringIsPushedAndItsPlaceCanBeKeptOutside() {
        Clock clock = new Clock(0.01f);
        FloatRef velocity = new FloatRef();
        RigSimulationUnits.FloatSpringState state = new RigSimulationUnits.FloatSpringState();
        // a steady push holds it off its target by the push over the spring's stiffness
        float stiffness = (float) Math.pow(8.0 * Math.PI, 2.0);
        float value = 0f;
        for (int frame = 0; frame < 300; frame++) {
            value = spring(0f, 4f, 1f, 2f * stiffness, state, clock, velocity);
        }
        assertEquals(2f, value, 1e-2f);
        // with no spring at all the push is all there is: it gathers speed
        state = new RigSimulationUnits.FloatSpringState();
        for (int frame = 0; frame < 10; frame++) {
            value = spring(0f, 0f, 1f, 3f, state, clock, velocity);
        }
        assertEquals(0.3f, velocity.value, 1e-4f);
        assertTrue(value > 0f);

        // kept outside: each frame starts from what it is handed, here always five, and so never gets far
        state = new RigSimulationUnits.FloatSpringState();
        FloatRef result = new FloatRef();
        RigSimulationUnits.springInterpFloat(0f, 4f, 1f, 0f, true, 5f, 0f, false, result, velocity, state, clock);
        float once = result.value;
        assertTrue(once < 5f && once > 4.5f, "one frame from five towards nothing: " + once);
        RigSimulationUnits.springInterpFloat(0f, 4f, 1f, 0f, true, 5f, 0f, false, result, velocity, state, clock);
        assertTrue(result.value < once && result.value > 4f, "from five again, with the speed it had: " + result.value);
        // and told to start on its target, it does
        state = new RigSimulationUnits.FloatSpringState();
        RigSimulationUnits.springInterpFloat(0f, 4f, 1f, 0f, true, 5f, 0f, true, result, velocity, state, clock);
        assertEquals(0f, result.value);
    }

    @Test
    void aVectorAndARotationOnSprings() {
        Clock clock = new Clock(0.01f);
        // a vector is three numbers on three springs, and gives its speed
        RigSimulationUnits.VectorSpringState vectorState = new RigSimulationUnits.VectorSpringState();
        RigSimulationUnits.FloatSpringState[] each = {
            new RigSimulationUnits.FloatSpringState(),
            new RigSimulationUnits.FloatSpringState(),
            new RigSimulationUnits.FloatSpringState()
        };
        Vector3f result = new Vector3f();
        Vector3f velocity = new Vector3f();
        FloatRef speed = new FloatRef();
        Vector3f target = new Vector3f();
        for (int frame = 0; frame < 20; frame++) {
            if (frame == 1) {
                target.set(1f, -2f, 3f);
            }
            RigSimulationUnits.springInterpVector(
                    target,
                    4f,
                    0.5f,
                    v(0f, 0f, 0f),
                    false,
                    v(0f, 0f, 0f),
                    0f,
                    false,
                    result,
                    velocity,
                    vectorState,
                    clock);
            float x = spring(target.x, 4f, 0.5f, 0f, each[0], clock, speed);
            float vx = speed.value;
            float y = spring(target.y, 4f, 0.5f, 0f, each[1], clock, speed);
            float z = spring(target.z, 4f, 0.5f, 0f, each[2], clock, speed);
            near(x, y, z, result);
            assertEquals(vx, velocity.x, 1e-4f);
        }
        assertTrue(velocity.length() > 0.1f, "still moving, and saying so");

        // a rotation goes to its target the short way and comes to rest on it
        RigSimulationUnits.QuatSpringState quatState = new RigSimulationUnits.QuatSpringState();
        Quaternionf turned = new Quaternionf();
        Vector3f turning = new Vector3f();
        Quaternionf goal = new Quaternionf();
        RigSimulationUnits.springInterpQuat(
                goal, 4f, 1f, v(0f, 0f, 0f), false, new Quaternionf(), 0f, false, turned, turning, quatState, clock);
        near(1f, 0f, 0f, turned(turned, X));
        goal.rotationY(QUARTER);
        float lastAngle = 0f;
        for (int frame = 0; frame < 200; frame++) {
            RigSimulationUnits.springInterpQuat(
                    goal,
                    4f,
                    1f,
                    v(0f, 0f, 0f),
                    false,
                    new Quaternionf(),
                    0f,
                    false,
                    turned,
                    turning,
                    quatState,
                    clock);
            Vector3f x = turned(turned, X);
            float angle = (float) Math.atan2(-x.z, x.x);
            assertTrue(angle >= lastAngle - 1e-4f && angle <= QUARTER + 1e-3f, "turning steadily on: " + angle);
            if (frame == 5) {
                assertTrue(turning.y > 0.1f, "turning about y: " + turning);
            }
            lastAngle = angle;
        }
        assertEquals(QUARTER, lastAngle, 1e-2f);
        assertEquals(0f, turning.length(), 1e-2f);
    }
}

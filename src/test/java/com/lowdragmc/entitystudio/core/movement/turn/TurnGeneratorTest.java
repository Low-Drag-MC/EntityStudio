package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The two turn generators Unreal ships, held to <b>Unreal's own arithmetic</b> rather than to this
 * repository's implementation of it — see {@code ModularMovement.cpp:11-81}, from which every
 * expected number below is computed independently.
 */
class TurnGeneratorTest {

    private static final float EPS = 1e-3f;
    private static final float DT = 0.05f;   // one tick

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final com.lowdragmc.entitystudio.core.movement.MoveEnv env =
            new com.lowdragmc.entitystudio.core.movement.MoveEnv();
    private final MoveSettings settings = new MoveSettings();
    private final ProposedMove proposed = new ProposedMove();
    private final Vector3f out = new Vector3f();

    private Vector3f turn(TurnGenerator generator, float targetYaw) {
        return generator.getTurn(targetYaw, state.pitch, state.roll, state, input, env, settings,
                DT, proposed, out);
    }

    @Test
    void theLinearGeneratorTurnsAtItsRateWhenTheTurnIsLongerThanOneStep() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 500f;
        state.yaw = 0f;

        // 170 degrees away, and 500 deg/s covers 25 of them in a tick: rate-limited.
        assertEquals(500f, turn(linear, 170f).y, EPS);
        // the other way round is the same magnitude, negated — the shortest arc, not the raw delta
        assertEquals(-500f, turn(linear, -170f).y, EPS);
    }

    /**
     * ⚠️⚠️ <b>Exactly 180° is a tie, and we break it the opposite way from Unreal.</b> Both
     * directions are the same length, so the sign is a convention: Unreal's
     * {@code FRotator::GetWindingAndRemainder} yields {@code (-180, 180]} and turns <i>left</i>,
     * while {@code wrapDegrees} yields {@code [-180, 180)} and turns <i>right</i>.
     *
     * <p>It is written down rather than fixed because {@code wrapDegrees} is deliberately
     * {@code Mth.wrapDegrees} term for term — every angle in this mover shares a range with
     * vanilla's, and moving the seam to match Unreal here would move it everywhere. The visible
     * consequence is one frame of a body spinning the other way on a perfect about-face, and only
     * when the target is 180.000° away.
     */
    @Test
    void anExactAboutFaceTurnsTheWayVanillasWrapPointsRatherThanUnreals() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 500f;
        state.yaw = 0f;
        assertEquals(-500f, turn(linear, 180f).y, EPS);
    }

    @Test
    void theLinearGeneratorArrivesExactlyRatherThanOvershooting() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 500f;
        state.yaw = 0f;

        // 10 degrees away: a full step would be 25, so this slice is exactly the 10 that remain.
        // ⚠️ The property that matters is `remaining / dt`, not the literal: a generator that
        // returned its rate here would overshoot and then come back, every tick, for ever — which
        // reads as a shiver and is invisible to any test that only asks whether it turned.
        assertEquals(10f / DT, turn(linear, 10f).y, EPS);
    }

    @Test
    void aNegativeRateSnaps() {
        // Unreal: "Negative numbers will cause rotation to snap instantly to desired orientation."
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = -1f;
        state.yaw = 0f;
        // the whole 90 degrees inside one slice, however long the slice is
        assertEquals(90f / DT, turn(linear, 90f).y, EPS);
    }

    @Test
    void theLinearGeneratorsAxesAreIndependent() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 100f;
        linear.pitchRate = 10f;
        linear.rollRate = -1f;
        state.yaw = 0f;
        state.pitch = 0f;
        state.roll = 0f;

        Vector3f turn = linear.getTurn(90f, 90f, 90f, state, input, env, settings, DT, proposed, out);
        assertEquals(100f, turn.y, EPS, "heading is capped at its own rate");
        assertEquals(10f, turn.x, EPS, "pitch at its own, which is different");
        assertEquals(90f / DT, turn.z, EPS, "and roll snaps, because its rate is negative");
    }

    @Test
    void theDampedGeneratorCoversTheHalfLifeFractionOfWhatIsLeft() {
        ExactDampedTurnGenerator damped = new ExactDampedTurnGenerator();
        damped.halfLifeSeconds = 0.15f;
        state.yaw = 0f;

        // Unreal: lerp(0, remainder, 1 - 2^(-dt/halfLife)) / dt
        float covered = 1f - (float) Math.pow(2.0, -DT / 0.15);
        assertEquals(90f * covered / DT, turn(damped, 90f).y, EPS);
    }

    /**
     * ⭐⭐⭐ The property "exact" is the name of: the same elapsed time leaves the body in the same
     * place however it was sliced. A {@code value += (target - value) * k} spring fails this, and
     * that is the whole reason Unreal spells the formula with a power of two.
     */
    @Test
    void theDampedGeneratorReachesTheSamePlaceHoweverTheTickIsSliced() {
        ExactDampedTurnGenerator damped = new ExactDampedTurnGenerator();
        damped.halfLifeSeconds = 0.15f;

        state.yaw = 0f;
        float oneStep = damped.getTurn(90f, 0f, 0f, state, input, env, settings, 0.1f, proposed, out).y;
        float afterOneStep = oneStep * 0.1f;

        state.yaw = 0f;
        float first = damped.getTurn(90f, 0f, 0f, state, input, env, settings, 0.05f, proposed, out).y;
        state.yaw = first * 0.05f;
        float second = damped.getTurn(90f, 0f, 0f, state, input, env, settings, 0.05f, proposed, out).y;
        float afterTwoSteps = state.yaw + second * 0.05f;

        assertEquals(afterOneStep, afterTwoSteps, 1e-2f,
                "0.1s in one slice and in two must land on the same heading");
    }

    @Test
    void anUnusableHalfLifeTurnsNothingRatherThanTeleportingTheFacing() {
        ExactDampedTurnGenerator damped = new ExactDampedTurnGenerator();
        damped.halfLifeSeconds = 0f;
        state.yaw = 0f;
        assertEquals(0f, turn(damped, 90f).y, EPS);
    }

    @Test
    void bothTakeTheShortestArcAcrossTheSeam() {
        state.yaw = 179f;
        // 179 -> -179 is two degrees the short way, not 358 the long way
        assertTrue(turn(new LinearTurnGenerator(), -179f).y > 0f, "linear turns the short way");
        assertTrue(turn(new ExactDampedTurnGenerator(), -179f).y > 0f, "damped turns the short way");
    }

    @Test
    void aCopyIsIndependent() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 123f;
        TurnGenerator copy = linear.copy();
        linear.headingRate = 456f;
        assertEquals(123f, ((LinearTurnGenerator) copy).headingRate, EPS);
    }

    /**
     * <b>The saved form, round trip.</b> Every registered kind, through its own string and back,
     * with a dial moved off its default so a generator that wrote nothing and rebuilt itself from
     * defaults could not pass.
     *
     * <p>⚠️ It is a string and not a codec because {@code core/movement} may not name
     * {@code com/mojang} — see {@link TurnGenerator#write()}. The {@code Codec} the game actually
     * persists through is assembled out of these two methods in {@code ESAccessors}, so testing
     * them is testing it.
     */
    @Test
    void everyKindSurvivesBeingWrittenAndReadBack() {
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 42f;
        linear.pitchRate = 7f;
        linear.rollRate = 3f;
        LinearTurnGenerator readLinear = (LinearTurnGenerator) TurnGenerators.parse(linear.write());
        assertNotNull(readLinear);
        assertEquals(42f, readLinear.headingRate, EPS);
        assertEquals(7f, readLinear.pitchRate, EPS);
        assertEquals(3f, readLinear.rollRate, EPS);

        ExactDampedTurnGenerator damped = new ExactDampedTurnGenerator();
        damped.halfLifeSeconds = 0.42f;
        ExactDampedTurnGenerator readDamped =
                (ExactDampedTurnGenerator) TurnGenerators.parse(damped.write());
        assertNotNull(readDamped);
        assertEquals(0.42f, readDamped.halfLifeSeconds, EPS);

        // ⚠️ An asset reference with a space in it, because that is the case the naive split breaks
        // and paths really do contain them.
        GraphTurnGenerator graph = new GraphTurnGenerator();
        graph.graphRef = "file(./ldlib2/my turn.es_move_graph.nbt)";
        GraphTurnGenerator readGraph = (GraphTurnGenerator) TurnGenerators.parse(graph.write());
        assertNotNull(readGraph);
        assertEquals(graph.graphRef, readGraph.graphRef);
    }

    /**
     * ⚠️ Absent, blank and unknown all read back as <b>no generator</b>, which is "turn the way the
     * mode turns by default". A prefab authored against a mod that is not installed must behave
     * like one that never named a generator, not like one that named a different one.
     */
    @Test
    void nothingAndSomethingUnknownBothReadBackAsNoGenerator() {
        assertNull(TurnGenerators.parse(""));
        assertNull(TurnGenerators.parse("   "));
        assertNull(TurnGenerators.parse(null));
        assertNull(TurnGenerators.parse("nosuchmod:whatever 1 2 3"));
        assertEquals("", TurnGenerators.write(null));
    }

    /** ⚠️ A short or malformed field list leaves the rest at their defaults rather than at zero. */
    @Test
    void aFieldThatIsNotThereKeepsItsDefault() {
        LinearTurnGenerator linear = (LinearTurnGenerator) TurnGenerators.parse("es:linear 42");
        assertNotNull(linear);
        assertEquals(42f, linear.headingRate, EPS);
        assertEquals(-1f, linear.pitchRate, EPS, "a missing field is the default, not zero");

        LinearTurnGenerator malformed =
                (LinearTurnGenerator) TurnGenerators.parse("es:linear notanumber");
        assertNotNull(malformed);
        assertEquals(500f, malformed.headingRate, EPS, "and neither is a field that will not parse");
    }

    @Test
    void theRegistryMakesEveryKindItLists() {
        assertTrue(TurnGenerators.ids().contains(LinearTurnGenerator.ID));
        assertTrue(TurnGenerators.ids().contains(ExactDampedTurnGenerator.ID));
        for (String id : TurnGenerators.ids()) {
            TurnGenerator made = TurnGenerators.create(id);
            assertNotNull(made, id);
            assertEquals(id, made.id(), "a generator must answer with the id it was made from");
        }
        assertNull(TurnGenerators.create("nosuchmod:whatever"),
                "an unknown kind is null, so the mode falls back to its default rule");
    }
}

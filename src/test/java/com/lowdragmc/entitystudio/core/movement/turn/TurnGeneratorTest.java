package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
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
    private final SharedSettings settings = SharedSettings.defaults();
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

    // ---- the leash, which is Minecraft's rule and not Unreal's ----

    /**
     * ⭐⭐⭐ <b>Within the leash the camera does not drag the body at all</b>; past it, the body ends
     * up exactly on the edge. 50° is vanilla, to the degree.
     */
    @Test
    void aLeashedBodyIsDraggedOnlyOnceTheCameraIsFurtherAwayThanTheLeash() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 50f;
        leashed.headingRate = 0f;      // ⚠️ nothing but the leash may turn it, or this proves nothing
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;

        state.yaw = 0f;
        input.controlYaw = 40f;
        assertEquals(0f, turn(leashed, 0f).y, EPS, "40 degrees away is inside the leash");

        input.controlYaw = 90f;
        // 90 away, leash 50: the body has to end at 40, so it turns 40 over one tick
        assertEquals(40f / DT, turn(leashed, 0f).y, EPS);

        input.controlYaw = -90f;
        assertEquals(-40f / DT, turn(leashed, 0f).y, EPS, "and the same the other way round");
    }

    /**
     * ⚠️ <b>The leash outranks the rate.</b> A rate governs the approach to a target; the leash
     * governs where the body is allowed to <i>be</i>. Without this a camera spun faster than the
     * rate outruns the body for as long as it keeps spinning — which is the bug the leash exists to
     * prevent, reproduced by the thing meant to prevent it.
     */
    @Test
    void theLeashWinsAgainstASlowTurnRate() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 50f;
        leashed.headingRate = 10f;   // 0.5 degrees in a tick, nowhere near enough
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        state.yaw = 0f;
        input.controlYaw = 170f;

        // the rate would have moved it to 0.5; the leash puts it at 170 − 50 = 120
        assertEquals(120f / DT, turn(leashed, 180f).y, EPS);
    }

    /**
     * ⚠️⚠️ <b>The leash asks about where the turn ENDS UP, not where it started.</b>
     *
     * <p>A body 60° from the camera with a 50° leash is outside it — but a rate that moves it 25°
     * this tick lands it at 35°, inside. Measuring from the start clamps it anyway, and the clamp
     * <i>slows it down</i>: 10°/tick instead of the 25 it was already managing. A body that catches
     * up more slowly the closer it gets, which reads as sluggishness and not as a leash.
     *
     * <p>Found by a mutation surviving — every other case here has the two readings agreeing.
     */
    @Test
    void theLeashDoesNotFireWhenTheTurnItselfGetsInside() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 50f;
        leashed.headingRate = 500f;      // 25 degrees in a tick
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        state.yaw = 0f;
        input.controlYaw = 60f;          // outside the leash now, inside it after the turn

        assertEquals(500f, turn(leashed, 60f).y, EPS,
                "the rate gets there on its own, so the leash has nothing to add");
    }

    /**
     * ⚠️ <b>180 is "no leash", and it has to behave exactly like the linear one</b> — the limiting
     * case of one rule rather than a second rule, the same shape as a negative rate meaning snap.
     */
    @Test
    void aLeashOfAHalfTurnIsJustTheRate() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 180f;
        leashed.headingRate = 500f;
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = 500f;
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        state.yaw = 0f;
        input.controlYaw = 179f;

        float leashedTurn = turn(leashed, 90f).y;
        assertEquals(turn(linear, 90f).y, leashedTurn, EPS);
        assertNotEquals(0f, leashedTurn, "and it really did turn, or both could be doing nothing");
    }

    /**
     * ⚠️⚠️ <b>Nothing is looking, nothing is leashed.</b> A request with no {@code LOOK} carries the
     * body's own facing where a controller's would go, so a leash read from it would be a body
     * leashed to itself — a clamp that can never fire, quietly turning this into the linear
     * generator for every mover nobody is steering.
     */
    @Test
    void aBodyNobodyIsLookingThroughIsNotLeashedToItself() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 0f;       // would pin the body to the look direction, if there were one
        leashed.headingRate = 500f;
        state.yaw = 0f;
        input.controlYaw = 0f;           // the seed: the body's own facing, with no LOOK flag

        assertEquals(500f, turn(leashed, 90f).y, EPS, "the rate, untouched");
    }

    /**
     * ⭐⭐⭐ <b>What an author filled in for a graph's variables survives a save.</b>
     *
     * <p>Without it the drawing runs on its own authored defaults forever, and "a leash of 50" is a
     * number only the person who drew the graph can change — which is the difference between a
     * blueprint turn generator and a hard-coded one.
     *
     * <p>⚠️ <b>The reference is written last and read whole</b>, because it is an arbitrary string
     * that may contain spaces ({@code file(./ldlib2/… my graph.nbt)}). Everything of known length
     * has to come before it, which is what the count is for — and this is the case that says so.
     */
    @Test
    void aGraphGeneratorRemembersTheValuesAnAuthorTypedInAndTheRefTheyPointedAt() {
        GraphTurnGenerator drawn = new GraphTurnGenerator();
        drawn.graphRef = "file(./ldlib2/move graph/Leash.nbt)";
        drawn.setValue("leash", 0, 1, 30f);
        drawn.setValue("heading_rate", 0, 1, 250f);
        // ⚠️ a vector variable, whose three components are what the single-float version of this
        // could hold exactly one of
        drawn.setValue("push", 0, 3, 1f);
        drawn.setValue("push", 1, 3, 2f);
        drawn.setValue("push", 2, 3, 3f);

        GraphTurnGenerator read = (GraphTurnGenerator) TurnGenerators.parse(drawn.write());
        assertNotNull(read);
        assertEquals("file(./ldlib2/move graph/Leash.nbt)", read.graphRef,
                "the whole tail, spaces and all");
        assertEquals(30f, read.value("leash", 0, 999f), EPS);
        assertEquals(250f, read.value("heading_rate", 0, 999f), EPS);
        assertEquals(1f, read.value("push", 0, 999f), EPS);
        assertEquals(2f, read.value("push", 1, 999f), EPS);
        assertEquals(3f, read.value("push", 2, 999f), EPS);
        assertEquals(999f, read.value("never_authored", 0, 999f), EPS,
                "and a name nobody set falls back to the graph's own default");
    }

    /**
     * ⚠️ <b>A variable name with a space in it does not eat the reference.</b> Nothing stops an
     * author calling a graph variable {@code hang time}, and one space misaligns every field after
     * it — the symptom being a turn generator that points at no graph, produced by a rename.
     */
    @Test
    void aVariableNameWithASpaceInItSurvivesTheRoundTrip() {
        GraphTurnGenerator drawn = new GraphTurnGenerator();
        drawn.graphRef = "file(./graphs/Turn.nbt)";
        drawn.setValue("hang time", 0, 1, 0.75f);
        drawn.setValue("100% power", 0, 1, 2f);

        GraphTurnGenerator read = (GraphTurnGenerator) TurnGenerators.parse(drawn.write());
        assertNotNull(read);
        assertEquals("file(./graphs/Turn.nbt)", read.graphRef, "the reference is still whole");
        assertEquals(0.75f, read.value("hang time", 0, 999f), EPS);
        assertEquals(2f, read.value("100% power", 0, 999f), EPS);
    }

    /** ⚠️ A reference saved before values existed is still a reference, not a count. */
    @Test
    void aGraphGeneratorSavedBeforeValuesExistedStillFindsItsGraph() {
        GraphTurnGenerator read =
                (GraphTurnGenerator) TurnGenerators.parse("es:graph file(./old/Turn.nbt)");
        assertNotNull(read);
        assertEquals("file(./old/Turn.nbt)", read.graphRef);
    }

    /**
     * ⚠️ <b>A negative leash is zero, not a mirror.</b> The range on the annotation is the
     * Inspector's; the field is public and a saved value is read back unchecked. Without the clamp
     * the "is it inside" test can never fire and the body is pinned to the <i>far</i> side of the
     * camera — a character that spins on the spot, from a number somebody typed.
     */
    @Test
    void aNegativeLeashPinsTheBodyToTheCameraRatherThanAwayFromIt() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = -50f;
        leashed.headingRate = 0f;
        input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        state.yaw = 0f;
        input.controlYaw = 90f;

        // clamped to 0, so the body is dragged all the way onto the camera — the same answer a
        // leash of 0 gives, and the opposite of being pushed 90 degrees past it
        assertEquals(90f / DT, turn(leashed, 0f).y, EPS);
    }

    /**
     * <b>A generator is handed the levelled target</b>, as Unreal's is — the modes apply
     * {@code ApplyGravityToOrientationIntent} before {@code GetTurn} sees it
     * ({@code WalkingMode.cpp:74, 119}). So a tipped body under a generator that snaps pitch and
     * roll is put upright, and one that was handed its own pitch would stay tipped for ever.
     */
    @Test
    void aGeneratorIsHandedTheLevelledTarget() {
        WalkingMode walking = new WalkingMode();
        walking.setTurnGenerator(new LinearTurnGenerator());   // pitch and roll snap by default
        ModeTable modes = new ModeTable().put(walking).starting(MovementModes.WALKING);

        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.yaw = 30f;
        state.pitch = 20f;
        state.roll = -10f;
        MoveInput nothing = new MoveInput();
        nothing.dt = DT;

        MoveSolver.step(state, nothing, env, SharedSettings.defaults(), modes, new OpenAir(),
                new MoveSolver.Scratch());
        assertEquals(30f, state.yaw, EPS, "no intent: the heading is kept");
        assertEquals(0f, state.pitch, EPS, "and the body is stood up");
        assertEquals(0f, state.roll, EPS);
    }

    /**
     * ⚠️⚠️⚠️ <b>A generator is asked whether or not a facing was asked for</b> — Unreal has no gate
     * in front of {@code GetTurn} ({@code WalkingMode.cpp:117}), and hands it the current facing as
     * the target when the intent is zero.
     *
     * <p>There was a gate here: a settings flag ("Movement Turns The Body") that stopped the solver
     * asking the generator at all, because a leash handed its own facing as the target still drags
     * the body after the camera. That is the leash working — vanilla drags a standing body after its
     * head too — and the flag was ours. So a body with no facing asked for and a leash of zero is
     * pinned to the camera, standing still.
     */
    @Test
    void aGeneratorIsAskedEvenWhenNoFacingIsAskedFor() {
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = 0f;       // "pin me to the camera", the most insistent setting there is
        WalkingMode walking = new WalkingMode();
        walking.setTurnGenerator(leashed);
        ModeTable modes = new ModeTable().put(walking).starting(MovementModes.WALKING);

        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        MoveInput asked = new MoveInput();   // no orientation intent, no push
        asked.dt = DT;
        asked.controlYaw = 90f;
        asked.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;

        MoveSolver.step(state, asked, env, SharedSettings.defaults(), modes, new OpenAir(),
                new MoveSolver.Scratch());
        assertEquals(90f, state.yaw, EPS, "dragged onto the camera by the leash alone");

        // ⚠️ and the control: without the generator, the same request turns nothing
        MoveState plain = new MoveState();
        plain.modeId = MovementModes.WALKING;
        ModeTable bare = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        MoveSolver.step(plain, asked, env, SharedSettings.defaults(), bare, new OpenAir(),
                new MoveSolver.Scratch());
        assertEquals(0f, plain.yaw, EPS, "or this proves nothing");
    }

    /** Nothing in the way: the turn is all these cases are about. */
    private static final class OpenAir
            implements com.lowdragmc.entitystudio.core.movement.MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
        }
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

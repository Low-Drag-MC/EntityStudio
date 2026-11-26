package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Crouching and sprinting are state, not keys.
 *
 * <p>{@code WalkingMode} once read {@code MoveFlags.SNEAK} out of the input to scale a speed and threw it away:
 * nothing outside the solver could ask whether a body was crouching, no watcher was told, and a rollback had nothing
 * to restore. An animation graph cannot have a crouch state it cannot ask about — and a locomotion blueprint is
 * mostly made of those.
 *
 * <p>Unreal splits the same pair for the same reasons: {@code bWantsToCrouch} rides in the compressed input flags,
 * {@code bIsCrouched} is a replicated property on {@code ACharacter}.
 */
class StanceTest {

    private static final class FlatWorld implements MoveExecutor {
        float y;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            if (y + delta.y <= 0f) {
                out.moved.y = -y;
                y = 0f;
                out.onGround = true;
                out.verticalCollision = true;
            } else {
                y += delta.y;
            }
        }
    }

    private static ModeTable humanoid() {
        return new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
    }

    private static MoveState grounded() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        return state;
    }

    private static MoveInput input(float forward, int flags) {
        MoveInput in = new MoveInput();
        in.intent.set(0f, 0f, forward);
        in.flags = flags;
        return in;
    }

    /** Runs {@code ticks} of one input and hands back the state it produced. */
    private static MoveState run(MoveInput in, int ticks) {
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        SharedSettings settings = SharedSettings.defaults();
        ModeTable modes = humanoid();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, in, new MoveEnv(), settings, modes, world, scratch);
        }
        return state;
    }

    private static CharacterMoveBlock legs(MoveState state) {
        return state.block(CharacterMoveBlock.TYPE);
    }

    @Test
    void askingToSneakMakesTheBodyCrouch() {
        assertTrue(legs(run(input(1f, MoveFlags.SNEAK), 1)).crouching);
        assertFalse(legs(run(input(1f, MoveFlags.NONE), 1)).crouching);
    }

    /**
     * A sprint key held while standing still is not a sprint.
     *
     * <p>The only thing that reads this is a locomotion graph, and one that took the key would blend
     * a run over a body at zero speed. Vanilla draws the line in the same place — it clears
     * {@code isSprinting} when the forward impulse stops.
     */
    @Test
    void sprintingNeedsSomethingToSprintWith() {
        assertTrue(legs(run(input(1f, MoveFlags.SPRINT), 1)).sprinting);
        assertFalse(
                legs(run(input(0f, MoveFlags.SPRINT), 1)).sprinting, "a key held while standing still is not a sprint");
    }

    /** Sneak beats sprint, once, rather than in each mode's own speed arithmetic. */
    @Test
    void sneakBeatsSprint() {
        CharacterMoveBlock stance = legs(run(input(1f, MoveFlags.SPRINT | MoveFlags.SNEAK), 1));
        assertTrue(stance.crouching);
        assertFalse(stance.sprinting);
    }

    /**
     * The third stance — the character block's Prone button, the one of its buttons vanilla has no
     * key for, so nothing but an author's binding ever raises it.
     */
    @Test
    void askingToGoProneMakesTheBodyProne() {
        assertTrue(legs(run(input(1f, MoveFlags.PRONE), 1)).prone);
        assertFalse(legs(run(input(1f, MoveFlags.NONE), 1)).prone);
    }

    /**
     * Prone beats crouch beats sprint, decided once — the same single-place rule sneak and sprint
     * already follow.
     *
     * <p>All three at once is not a silly input: it is shift plus control plus the crawl key, which
     * a player will hold by accident within a minute of being given all three. Two of the three
     * booleans being true is a locomotion graph blending a crouch over a crawl.
     */
    @Test
    void proneBeatsEverythingElse() {
        CharacterMoveBlock stance = legs(run(input(1f, MoveFlags.SPRINT | MoveFlags.SNEAK | MoveFlags.PRONE), 1));
        assertTrue(stance.prone);
        assertFalse(stance.crouching, "a body lying down is not also crouching");
        assertFalse(stance.sprinting);
    }

    /**
     * And it is slower than a crouch, which is the whole reason for having a third stance.
     *
     * <p>Asserted as a ratio against the walk, like the other two, so the numbers say what an author typed rather than
     * what the acceleration curve happened to reach. The comparison against the crouch is the load-bearing one: a
     * prone that merely differs from walking would be satisfied by the sneak multiplier, and "hold C to crouch again"
     * is not a feature.
     */
    @Test
    void proneIsSlowerThanACrouch() {
        float walk = run(input(1f, MoveFlags.NONE), 40).horizontalSpeed();
        float crouched = run(input(1f, MoveFlags.SNEAK), 40).horizontalSpeed();
        float crawling = run(input(1f, MoveFlags.PRONE), 40).horizontalSpeed();

        assertTrue(crawling > 0f, "a crawl is still movement");
        assertTrue(crawling < crouched, "crawling is slower than crouching: " + crawling + " vs " + crouched);
        assertEquals(0.15f, crawling / walk, 0.02f, "WalkingMode's authored prone multiplier");
    }

    /**
     * The stance is what scales the speed, so the number and the boolean cannot disagree.
     *
     * <p>Walking used to read the flags a second time: two readings of the same request free to drift, and the
     * symptom a character running at a crouch speed, visible only to somebody watching the animation next to the
     * movement.
     */
    @Test
    void theStanceIsWhatScalesTheSpeed() {
        // long enough to reach the ceiling of each, so what is compared is the target speed rather
        // than where the acceleration curve happened to be
        float walk = run(input(1f, MoveFlags.NONE), 40).horizontalSpeed();
        float crouched = run(input(1f, MoveFlags.SNEAK), 40).horizontalSpeed();
        float sprinted = run(input(1f, MoveFlags.SPRINT), 40).horizontalSpeed();

        assertTrue(crouched < walk, "crouching is slower: " + crouched + " vs " + walk);
        assertTrue(sprinted > walk, "sprinting is faster: " + sprinted + " vs " + walk);
        // vanilla's own multipliers, which is what the defaults are
        assertEquals(0.3f, crouched / walk, 0.02f);
        assertEquals(1.3f, sprinted / walk, 0.02f);
    }

    /**
     * And in the air. A sprint holds off the ground, and vanilla steers an airborne sprinter toward the sprint
     * ({@code Player.getFlyingSpeed}, 0.026 against 0.02) and scales a crouch's keys wherever the body is. Steered toward
     * the walk, a sprint jump was pulled back to walking pace mid-air.
     */
    @Test
    void inTheAirTheStanceStillScalesTheSpeed() {
        float walk = airborne(input(1f, MoveFlags.NONE));
        float crouched = airborne(input(1f, MoveFlags.SNEAK));
        float sprinted = airborne(input(1f, MoveFlags.SPRINT));

        assertEquals(1.3f, sprinted / walk, 0.02f, "sprinting: " + sprinted + " vs " + walk);
        assertEquals(0.3f, crouched / walk, 0.02f, "crouching: " + crouched + " vs " + walk);
        assertEquals(sprinted, run(input(1f, MoveFlags.SPRINT), 40).horizontalSpeed(), 0.05f, "the sprint's own speed");
    }

    /** Two seconds in the air, long enough for air control to reach its target from standing. */
    private static float airborne(MoveInput in) {
        MoveState state = Worlds.in(MovementModes.FALLING);
        Worlds.run(state, in, new MoveEnv(), humanoid(), Worlds.NOWHERE, 40);
        assertEquals(MovementModes.FALLING, state.modeId, "still in the air");
        return state.horizontalSpeed();
    }

    /**
     * It survives a rollback, which is the whole reason it is in the block rather than on the
     * component.
     *
     * <p>{@code copyFrom} and {@code matches} are the block's contract, and a field missing from
     * either is a replay that silently diverges — no exception, no log, just a body that is
     * occasionally crouching on one machine and not on the other.
     */
    @Test
    void aRollbackRestoresTheStance() {
        CharacterMoveBlock saved = new CharacterMoveBlock();
        saved.copyFrom(legs(run(input(1f, MoveFlags.SNEAK), 3)));
        assertTrue(saved.crouching, "captured while crouching");

        CharacterMoveBlock live = legs(run(input(1f, MoveFlags.SPRINT), 3));
        assertTrue(live.sprinting);
        assertFalse(saved.matches(live), "the two states differ, so matches must say so");

        live.copyFrom(saved);
        assertTrue(live.crouching, "restored");
        assertFalse(live.sprinting);
        assertTrue(saved.matches(live));
    }

    /**
     * …and so does the third one, a separate assertion because it is a separate line in {@code copyFrom} and another
     * in {@code matches}.
     *
     * <p>A stance missing from {@code matches} is the worst shape of this failure: the replay produces a body that is
     * not prone, the comparison says the two agree, and nothing corrects. A player sees standing up at random on a bad
     * connection, once, with no log line anywhere.
     */
    @Test
    void aRollbackRestoresTheProneStanceToo() {
        CharacterMoveBlock saved = new CharacterMoveBlock();
        saved.copyFrom(legs(run(input(1f, MoveFlags.PRONE), 3)));
        assertTrue(saved.prone, "captured while prone");

        CharacterMoveBlock live = legs(run(input(1f, MoveFlags.NONE), 3));
        assertFalse(live.prone);
        assertFalse(saved.matches(live), "prone against upright is a difference matches must see");

        live.copyFrom(saved);
        assertTrue(live.prone, "restored");
        assertTrue(saved.matches(live));
    }

    /**
     * A watcher is told both — they are the two stance bits a locomotion graph blends on.
     *
     * <p>Read out of the declared schema rather than from a packet, because what is being asserted
     * is the declaration: a field with {@code NET} off is not merely late on another client, it is
     * permanently absent, and the animation there settles on whatever the default was.
     */
    @Test
    void aWatcherIsToldTheStance() {
        long net = CharacterMoveBlock.SCHEMA.netMask();
        assertTrue((net & bit("crouching")) != 0, "crouching must be replicated");
        assertTrue((net & bit("sprinting")) != 0, "sprinting must be replicated");
        // and the third, which has nothing to be derived from: a watcher cannot infer a crawl from
        // a speed, because a crawl and a slow walk are the same number
        assertTrue((net & bit("prone")) != 0, "prone must be replicated");
        assertTrue((net & bit("swimming")) != 0, "and so must the swimming stroke");
    }

    // ---- a flying body neither crouches nor lies down ----

    private static MoveState flying() {
        MoveState state = Worlds.in(MovementModes.FLYING);
        legs(state).flying = true;
        return state;
    }

    private static MoveEnv creative() {
        MoveEnv env = new MoveEnv();
        env.mayFly = true;
        return env;
    }

    /**
     * Shift is flight's Descend as well as the crouch, so every descent crouched the body: its box, its speed, its tag
     * and vanilla's sneaking flag. Vanilla will not crouch a flying player ({@code LocalPlayer.aiStep},
     * {@code Player.updatePlayerPose}).
     */
    @Test
    void aFlyingBodyDescendingDoesNotCrouch() {
        MoveState state = flying();
        MoveEnv env = creative();
        Worlds.run(
                state,
                new MoveInput().set(MoveFlags.SNEAK, true).set(MoveFlags.DESCEND, true),
                env,
                Worlds.characterTable(),
                Worlds.NOWHERE,
                3);
        assertEquals(MovementModes.FLYING, state.modeId, "still flying");
        assertTrue(state.velocity.y < 0f, "and going down: " + state.velocity.y);
        assertFalse(legs(state).crouching, "not crouching");
        assertFalse(env.tags.heldBySimulation(state, MoverTags.IS_CROUCHING, false), "nor tagged so");

        Worlds.run(state, new MoveInput().set(MoveFlags.PRONE, true), env, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertFalse(legs(state).prone, "nor lying down");
    }

    /** Flight is the mode's, not only the toggle's: a body a game put in flight (Queue Next Mode) is flying too. */
    @Test
    void aBodyAGamePutInFlightDoesNotCrouchEither() {
        MoveState state = Worlds.in(MovementModes.FLYING);
        state.modeRequested = true;
        Worlds.run(
                state,
                new MoveInput().set(MoveFlags.SNEAK, true),
                new MoveEnv(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                2);
        assertEquals(MovementModes.FLYING, state.modeId);
        assertFalse(legs(state).flying, "never toggled");
        assertFalse(legs(state).crouching, "and still not crouching");
    }

    /** Out of the air, the same key crouches again. */
    @Test
    void landedTheKeyCrouchesAgain() {
        MoveState state = flying();
        MoveEnv env = creative();
        Worlds.run(state, new MoveInput().set(MoveFlags.SNEAK, true), env, Worlds.characterTable(), Worlds.FLOOR, 3);
        assertEquals(MovementModes.WALKING, state.modeId, "touched down");
        assertTrue(legs(state).crouching);
    }

    // ---- the stance there is room for ----

    /** A ceiling at crouching height: standing does not fit, anything lower does. */
    private static final StanceRoom CROUCH_HIGH =
            (state, wanted) -> wanted == Stance.STANDING ? Stance.CROUCHING : wanted;

    /** A crawl space: only lying down fits. */
    private static final StanceRoom CRAWL_HIGH = (state, wanted) -> Stance.PRONE;

    private static MoveState runIn(MoveState state, MoveEnv env, MoveInput in, int ticks) {
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, in, env, SharedSettings.defaults(), humanoid(), world, scratch);
        }
        return state;
    }

    /**
     * Letting go of Crouch with no room to stand keeps the body crouched — the stance the box is held in is the one
     * its speed and its tags follow, decided in the simulation so every copy and every replay agree. The box alone
     * stayed low while the body walked at full speed, drawn standing.
     */
    @Test
    void lettingGoUnderACeilingStaysCrouchedAndSlow() {
        MoveEnv env = new MoveEnv();
        env.stanceRoom = CROUCH_HIGH;
        MoveState state = runIn(grounded(), env, input(1f, MoveFlags.SNEAK), 3);
        assertTrue(legs(state).crouching);

        runIn(state, env, input(1f, MoveFlags.NONE), 40);
        assertTrue(legs(state).crouching, "let go of under the ceiling: still crouched");
        assertTrue(env.tags.heldBySimulation(state, MoverTags.IS_CROUCHING, true), "and tagged so");
        float walk = run(input(1f, MoveFlags.NONE), 40).horizontalSpeed();
        assertEquals(0.3f, state.horizontalSpeed() / walk, 0.02f, "at the crouch's speed");

        MoveState copy = state.copy();
        runIn(state, env, input(1f, MoveFlags.NONE), 1);
        runIn(copy, env, input(1f, MoveFlags.NONE), 1);
        assertTrue(copy.matches(state), "a replay of the same tick holds the same stance");

        env.stanceRoom = null; // the ceiling gone
        runIn(state, env, input(1f, MoveFlags.NONE), 1);
        assertFalse(legs(state).crouching, "with room, it stands");
    }

    /** Prone let go of under a crawl space stays prone, as vanilla keeps a player crawling under a one-block gap. */
    @Test
    void lettingGoOfProneUnderACrawlSpaceStaysProne() {
        MoveEnv env = new MoveEnv();
        env.stanceRoom = CRAWL_HIGH;
        MoveState state = runIn(grounded(), env, input(1f, MoveFlags.PRONE), 2);
        runIn(state, env, input(1f, MoveFlags.SNEAK), 2);
        assertTrue(legs(state).prone, "no room to crouch either");
        assertFalse(legs(state).crouching);
        runIn(state, env, input(1f, MoveFlags.NONE), 2);
        assertTrue(legs(state).prone);
        assertTrue(env.tags.heldBySimulation(state, MoverTags.IS_PRONE, true));
    }

    // ---- the swimming stroke, which is not the swimming mode ----

    private static MoveState swimming() {
        MoveState state = Worlds.in(MovementModes.SWIMMING);
        return state;
    }

    /**
     * Water deep enough to swim in is not a stroke: wading and treading water stand, as vanilla's player does. The
     * stroke starts on a sprint with the head under ({@code Entity.updateSwimming}) and holds while the sprint does and
     * the body is in water, surfacing included.
     */
    @Test
    void onlyASprintUnderWaterLiesTheBodyDownToSwim() {
        MoveState state = swimming();
        MoveEnv env = Worlds.deepWater();
        MoveInput forward = new MoveInput();
        forward.intent.set(0f, 0f, 1f);
        Worlds.run(state, forward, env, Worlds.characterTable(), Worlds.NOWHERE, 5);
        assertEquals(MovementModes.SWIMMING, state.modeId, "in the swimming mode");
        assertFalse(legs(state).swimming, "and upright: wading is not swimming");
        assertFalse(env.tags.heldBySimulation(state, MoverTags.IS_SWIMMING_STANCE, true));

        env.underWater = true;
        MoveInput stroke = new MoveInput().set(MoveFlags.SPRINT, true);
        stroke.intent.set(0f, 0f, 1f);
        Worlds.run(state, stroke, env, Worlds.characterTable(), Worlds.NOWHERE, 3);
        assertTrue(legs(state).sprinting, "sprinting under water");
        assertTrue(legs(state).swimming, "lies down to swim");
        assertTrue(env.tags.heldBySimulation(state, MoverTags.IS_SWIMMING_STANCE, true), "and is tagged so");

        env.underWater = false;
        Worlds.run(state, forward, env, Worlds.characterTable(), Worlds.NOWHERE, 3);
        assertTrue(legs(state).swimming, "surfaced, the stroke goes on");

        Worlds.run(state, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 2);
        assertFalse(legs(state).sprinting, "pushing nothing ends the sprint");
        assertFalse(legs(state).swimming, "and the stroke with it");
    }

    /** A sprint carried in from the bank ends at the surface, as vanilla's does when the body is not yet swimming. */
    @Test
    void aSprintRunIntoTheWaterEndsAtTheSurface() {
        MoveState state = swimming();
        legs(state).sprinting = true;
        MoveEnv env = Worlds.deepWater();
        MoveInput forward = new MoveInput();
        forward.intent.set(0f, 0f, 1f);
        Worlds.run(state, forward, env, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertFalse(legs(state).sprinting, "in the water with the head out, a sprint not yet a stroke ends");
        assertFalse(legs(state).swimming);
    }

    private static long bit(String field) {
        for (int i = 0; i < CharacterMoveBlock.SCHEMA.size(); i++) {
            if (CharacterMoveBlock.SCHEMA.field(i).name().equals(field)) {
                return 1L << i;
            }
        }
        throw new AssertionError("no field called " + field + " in the character block");
    }
}

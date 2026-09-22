package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Crouching and sprinting are state, not keys.</b>
 *
 * <p>They were neither until this: {@code WalkingMode} read {@code MoveFlags.SNEAK} out of the input
 * to scale a speed and threw it away, so nothing outside the solver could ask whether a body was
 * crouching, no watcher was ever told, and a rollback had nothing to restore. An animation graph
 * cannot have a crouch state it cannot ask about — which is what a locomotion blueprint is mostly
 * made of.
 *
 * <p>Unreal splits the same pair and for the same reasons: {@code bWantsToCrouch} rides in the
 * compressed input flags, {@code bIsCrouched} is a replicated property on {@code ACharacter}.
 */
class StanceTest {

    /**
     * ⚠️ The third stance's bit is <b>claimed</b> rather than declared, so nothing here can name it
     * as a constant. This is the production call, made for the production reason: which bit
     * {@code es:prone} gets depends on which names are registered, so both ends have to register the
     * same set before anything decodes a request.
     */
    @BeforeAll
    static void registerFlags() {
        MoveFlags.bootstrap();
    }

    private static int prone() {
        return MoveFlags.bit(MoveFlags.PRONE_ID);
    }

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
        return new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .starting(MovementModes.WALKING);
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
        assertFalse(legs(run(input(0f, MoveFlags.SPRINT), 1)).sprinting,
                "a key held while standing still is not a sprint");
    }

    /** Sneak beats sprint, once, rather than in each mode's own speed arithmetic. */
    @Test
    void sneakBeatsSprint() {
        CharacterMoveBlock stance = legs(run(input(1f, MoveFlags.SPRINT | MoveFlags.SNEAK), 1));
        assertTrue(stance.crouching);
        assertFalse(stance.sprinting);
    }

    /**
     * ⚠️ <b>The stance a bit nothing in this package hard-codes produces.</b>
     *
     * <p>{@code es:prone} claims one of the spare sixteen at bootstrap, and this block reads
     * whichever one it got. That indirection is the point of the whole input refactor — a button
     * nobody anticipated reaching the simulation — and it is also the thing that can break without
     * anybody noticing: if the bit shifts because something else registered first, or if the
     * registration never happens on one side, {@link #prone()} answers {@code NONE} and
     * {@code has(flags, 0)} is quietly false. So the request is built from the registry rather than
     * from a literal, exactly as production builds it.
     */
    @Test
    void askingToGoProneMakesTheBodyProne() {
        assertTrue(legs(run(input(1f, prone()), 1)).prone);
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
        CharacterMoveBlock stance =
                legs(run(input(1f, MoveFlags.SPRINT | MoveFlags.SNEAK | prone()), 1));
        assertTrue(stance.prone);
        assertFalse(stance.crouching, "a body lying down is not also crouching");
        assertFalse(stance.sprinting);
    }

    /**
     * And it is slower than a crouch, which is the whole reason for having a third stance.
     *
     * <p>Asserted as a ratio against the walk, like the other two, so the numbers say what an author
     * typed rather than what the acceleration curve happened to reach. ⚠️ The comparison against the
     * <i>crouch</i> is the load-bearing one: a prone that merely differs from walking would be
     * satisfied by the sneak multiplier, and "hold C to crouch again" is not a feature.
     */
    @Test
    void proneIsSlowerThanACrouch() {
        float walk = run(input(1f, MoveFlags.NONE), 40).horizontalSpeed();
        float crouched = run(input(1f, MoveFlags.SNEAK), 40).horizontalSpeed();
        float crawling = run(input(1f, prone()), 40).horizontalSpeed();

        assertTrue(crawling > 0f, "a crawl is still movement");
        assertTrue(crawling < crouched, "crawling is slower than crouching: "
                + crawling + " vs " + crouched);
        assertEquals(0.15f, crawling / walk, 0.02f, "WalkingMode's authored prone multiplier");
    }

    /**
     * The stance is what scales the speed, so the number and the boolean cannot disagree.
     *
     * <p>Walking used to read the flags a second time. Two readings of the same request is one place
     * for them to drift, and the symptom would be a character running at a crouch speed — visible
     * only to somebody watching the animation next to the movement.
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
     * ⚠️ …and so does the third one, which is a separate assertion because it is a separate line in
     * {@code copyFrom} and another in {@code matches}.
     *
     * <p>A stance missing from {@code matches} is the worst shape of this failure: the replay
     * produces a body that is not prone, the comparison says the two agree, and nothing corrects.
     * What a player sees is standing up at random on a bad connection, once, with no log line
     * anywhere.
     */
    @Test
    void aRollbackRestoresTheProneStanceToo() {
        CharacterMoveBlock saved = new CharacterMoveBlock();
        saved.copyFrom(legs(run(input(1f, prone()), 3)));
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

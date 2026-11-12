package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The group's own rules, with no world and no Minecraft.
 *
 * <p>Duration, mixing and copying. The two rules that decide <i>which</i> of several moves is heard
 * and <i>what</i> one leaves behind have a file each — {@link LayeredMovePriorityTest} and
 * {@link FinishVelocityTest} — because both are order-dependent in ways that want exhausting rather
 * than sampling.
 */
class LayeredMoveTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private MoveMixMode generate(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        return group.generate(
                        state, input, env, settings, new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out)
                ? out.mixMode
                : null;
    }

    /**
     * <b>A zero-duration move runs exactly once.</b>
     *
     * <p>The knockback case, and the one boundary the ordering inside {@code generate} exists for:
     * finished moves are dropped <i>before</i> generating and {@code elapsed} advances <i>after</i>,
     * so a move that asked for no time still gets the tick it was queued on. Swap those two and a
     * knockback does nothing at all, silently.
     */
    @Test
    void aZeroDurationMoveRunsExactlyOnce() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(LinearVelocityMove.impulse(0f, 0f, 10f));

        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group, 0.05f));
        assertEquals(10f, out.velocity.z, 1e-6f);

        assertEquals(null, generate(group, 0.05f), "and never again");
        assertTrue(group.isEmpty(), "and it is gone rather than lingering at zero");
    }

    @Test
    void aDurationMoveRunsForThatLong() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 4f), 0.2f, MoveMixMode.ADDITIVE_VELOCITY));

        for (int tick = 0; tick < 4; tick++) {
            assertEquals(
                    MoveMixMode.ADDITIVE_VELOCITY,
                    generate(group, 0.05f),
                    "tick " + tick + " is still inside the duration");
            assertEquals(4f, out.velocity.z, 1e-6f);
        }
        assertEquals(null, generate(group, 0.05f), "0.25s is past a 0.2s move");
    }

    @Test
    void fadeOutScalesWithWhatIsLeft() {
        LinearVelocityMove move =
                LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 10f), 1f, MoveMixMode.ADDITIVE_VELOCITY);
        move.fadeOut = true;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        generate(group, 0.5f);
        assertEquals(10f, out.velocity.z, 1e-6f, "full at the start");
        generate(group, 0.5f);
        assertEquals(5f, out.velocity.z, 1e-6f, "half way through, half the push");
    }

    /**
     * <b>An override beats an add whatever order they were queued in.</b>
     *
     * <p>Both orders are checked because the natural implementation — fold each contribution into a
     * running total — gets one of them right and the other wrong, and which one you get depends on
     * the order two unrelated systems happened to queue their moves. That is a bug that works for a
     * year.
     */
    @Test
    void anOverrideBeatsAnAddInEitherOrder() {
        for (boolean overrideFirst : new boolean[] {true, false}) {
            LayeredMoveGroup group = new LayeredMoveGroup();
            LayeredMove add =
                    LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 3f), 1f, MoveMixMode.ADDITIVE_VELOCITY);
            LayeredMove override =
                    LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 9f), 1f, MoveMixMode.OVERRIDE_VELOCITY);
            group.add(overrideFirst ? override : add);
            group.add(overrideFirst ? add : override);

            MoveMixMode mix = generate(group, 0.05f);
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, mix, "override first = " + overrideFirst);
            assertEquals(9f, out.velocity.z, 1e-6f, "the override wins, override first = " + overrideFirst);
        }
    }

    @Test
    void twoAddsAddUp() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 3f), 1f, MoveMixMode.ADDITIVE_VELOCITY));
        group.add(LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 4f), 1f, MoveMixMode.ADDITIVE_VELOCITY));

        assertEquals(MoveMixMode.ADDITIVE_VELOCITY, generate(group, 0.05f));
        assertEquals(7f, out.velocity.z, 1e-6f);
    }

    /**
     * <b>⚠️ The property the whole type exists for.</b>
     *
     * <p>A rollback restores a snapshot into the live state and then replays. If the copy shared
     * move objects, the replay would advance the {@code elapsed} of the very snapshot it may have to
     * restore from again — so the second correction would resume a move from a time that has already
     * been replayed, and a knockback would come out shorter every time it was corrected.
     *
     * <p>Unreal requires the same and says so on {@code FLayeredMoveBase::Clone}. The failure is
     * silent either way, which is why this is asserted on object identity rather than on a
     * behaviour.
     */
    @Test
    void copyingAStateDeepCopiesItsMoves() {
        MoveState original = new MoveState();
        original.layered.add(
                LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 5f), 1f, MoveMixMode.ADDITIVE_VELOCITY));

        MoveState snapshot = new MoveState();
        snapshot.copyFrom(original);

        assertEquals(1, snapshot.layered.size());
        assertNotSame(
                original.layered.moves().getFirst(),
                snapshot.layered.moves().getFirst(),
                "a snapshot must not share move objects with the state it was taken from");

        // advancing the original must leave the snapshot where it was
        original.layered.moves().getFirst().elapsed = 0.75f;
        assertEquals(0f, snapshot.layered.moves().getFirst().elapsed, 1e-6f);
    }

    /** A restore has to be able to remove moves, not only add them. */
    @Test
    void copyingAnEmptyStateClearsTheMoves() {
        MoveState live = new MoveState();
        live.layered.add(LinearVelocityMove.impulse(0f, 0f, 5f));

        live.copyFrom(new MoveState());

        assertTrue(live.layered.isEmpty(), "restoring a snapshot taken before the shove must undo the shove");
    }

    @Test
    void theGroupRoundTripsThroughTheWire() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove move =
                LinearVelocityMove.push(new org.joml.Vector3f(1f, 2f, 3f), 0.4f, MoveMixMode.OVERRIDE_ALL);
        move.fadeOut = true;
        move.elapsed = 0.15f;
        move.tagged(GameplayTag.of("test.dash"));
        group.add(move);

        ESStateBytes bytes = new ESStateBytes(64);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));

        assertEquals(1, decoded.size());
        LinearVelocityMove back = (LinearVelocityMove) decoded.moves().getFirst();
        assertEquals(MoveMixMode.OVERRIDE_ALL, back.mixMode);
        assertEquals(0.4f, back.duration, 1e-6f);
        assertEquals(
                0.15f,
                back.elapsed,
                1e-6f,
                "⚠️ elapsed too — a move that forgets its progress restarts on every correction");
        assertTrue(back.fadeOut);
        assertEquals(3f, back.velocity.z, 1e-6f);
        assertEquals(
                move.gameplayTags,
                back.gameplayTags,
                "and its tags — a watcher asks a move it was sent what it carries");
    }

    /**
     * ⭐ On disk a kind is named, not numbered — the numbering is whichever mods are loaded, and the
     * next load may have one more. It is the state's own writer that picks, so this goes through
     * {@code write} as a save does rather than through a method only a test would call.
     */
    @Test
    void theSaveFormRoundTripsByIdInstead() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(LinearVelocityMove.impulse(0f, 6f, 0f));

        ESStateBytes bytes = new ESStateBytes(64).forDisk();
        group.write(bytes);
        assertTrue(
                new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
                        .contains(LinearVelocityMove.TYPE.id()),
                "the kind is written by its id");
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));

        assertEquals(1, decoded.size());
        assertSame(LinearVelocityMove.TYPE, decoded.moves().getFirst().type());
        assertEquals(6f, ((LinearVelocityMove) decoded.moves().getFirst()).velocity.y, 1e-6f);
    }

    /**
     * ⚠️ A saved move's tags are named, not numbered by this session's table — the next load numbers
     * its own. The flag that decides it is on the buffer a move writes into, and the group used to
     * hand every move its one wire buffer, so the save form numbered them anyway.
     */
    @Test
    void aSavedMovesTagsComeBackUnderAnotherSessionsTable() {
        GameplayTags.resetForTests();
        try {
            GameplayTags.define("test.dash");
            GameplayTags.define("test.other");
            GameplayTags.buildNetTable();
            GameplayTag dash = GameplayTag.of("test.dash");
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(LinearVelocityMove.impulse(0f, 6f, 0f).tagged(dash));

            ESStateBytes bytes = new ESStateBytes(64).forDisk();
            group.write(bytes);
            // the next session's table, where every number this one could have given the dash —
            // the parent `test` is in the table too — names another tag
            GameplayTags.applyNetTable(List.of("test.other", "test.other2", "test.other3", "test.dash"));
            LayeredMoveGroup decoded = new LayeredMoveGroup();
            decoded.read(ESStateBytes.reading(bytes.toByteArray()));

            assertEquals(GameplayTagContainer.of(dash), decoded.moves().getFirst().gameplayTags);
        } finally {
            GameplayTags.resetForTests();
        }
    }

    /**
     * The bound is a refusal, not an eviction.
     *
     * <p>Evicting the oldest would cancel a move whose effect is already visible, which is a teleport
     * on somebody's screen; refusing the newest loses a shove that never started, which is not.
     */
    @Test
    void theGroupIsBoundedAndRefusesRatherThanEvicts() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LayeredMove first =
                LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 1f), 10f, MoveMixMode.ADDITIVE_VELOCITY);
        assertTrue(group.add(first));
        for (int i = 1; i < LayeredMoveGroup.MAX_MOVES; i++) {
            assertTrue(group.add(
                    LinearVelocityMove.push(new org.joml.Vector3f(0, 0, 1f), 10f, MoveMixMode.ADDITIVE_VELOCITY)));
        }
        assertFalse(group.add(LinearVelocityMove.impulse(0f, 0f, 99f)), "one too many is refused");
        assertSame(first, group.moves().getFirst(), "and the one already running is untouched");
    }
}

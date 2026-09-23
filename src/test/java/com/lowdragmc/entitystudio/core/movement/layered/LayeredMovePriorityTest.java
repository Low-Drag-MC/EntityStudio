package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>Which of two moves that both want to <i>be</i> the answer gets to be it.</b>
 *
 * <p>Before {@link LayeredMove#priority} the answer was "whichever was queued last", which is not an
 * answer at all: it makes the outcome depend on the order two unrelated systems happened to fire in.
 * Unreal breaks the tie with an explicit priority and, at equal priority, with the start time — and
 * the direction of that second rule is the surprising half, so most of these check it in <b>both
 * queue orders</b>. A test that only ever queues them one way passes with a running-total
 * implementation that is wrong half the time.
 */
class LayeredMovePriorityTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private MoveMixMode generate(LayeredMoveGroup group) {
        input.dt = 0.05f;
        out.reset();
        return group.generate(state, input, env, settings,
                new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out) ? out.mixMode : null;
    }

    private static LayeredMove override(float speed, int priority) {
        LayeredMove move = LinearVelocityMove.push(new Vector3f(0f, 0f, speed), 10f,
                MoveMixMode.OVERRIDE_VELOCITY);
        move.priority = priority;
        return move;
    }

    /** The plain case: a stronger move wins, whichever order the two were queued in. */
    @Test
    void higherPriorityWinsBetweenTwoOverrides() {
        for (boolean strongFirst : new boolean[]{true, false}) {
            LayeredMove strong = override(9f, 5);
            LayeredMove weak = override(3f, 1);
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(strongFirst ? strong : weak);
            group.add(strongFirst ? weak : strong);

            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group));
            assertEquals(9f, out.velocity.z, 1e-6f, "strong queued first = " + strongFirst);
        }
    }

    /**
     * <b>⚠️ At equal priority the move that has been running LONGER wins</b> — not the newest.
     *
     * <p>This is Unreal's rule ({@code CheckPriority} takes the <i>smaller</i>
     * {@code StartSimTimeMs}) and it is the opposite of what falls out of a naive implementation. The
     * reasoning is the same one that makes the group refuse a ninth move rather than evict the
     * oldest: a move that is already running is one whose effect is already on somebody's screen.
     * Interrupting it is something you ask for with a priority, not something you win by arriving
     * second.
     */
    @Test
    void atEqualPriorityTheOlderOverrideWins() {
        for (boolean oldFirst : new boolean[]{true, false}) {
            LayeredMove older = override(9f, 0);
            LayeredMove newer = override(3f, 0);
            // one tick of head start, which is what "already running" means to the group
            older.elapsed = 0.5f;

            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(oldFirst ? older : newer);
            group.add(oldFirst ? newer : older);

            generate(group);
            assertEquals(9f, out.velocity.z, 1e-6f,
                    "the one that has been running longer wins, old queued first = " + oldFirst);
        }
    }

    /**
     * And a high priority does <b>not</b> rescue an additive from an override.
     *
     * <p>"Add to the answer" and "be the answer" are not points on one scale, so priority only ever
     * decides between overrides — which is exactly what Unreal's mixer does: its additive branch
     * never consults priority at all.
     */
    @Test
    void priorityDoesNotRescueAnAdditiveFromAnOverride() {
        for (boolean additiveFirst : new boolean[]{true, false}) {
            LayeredMove shout = LinearVelocityMove.push(new Vector3f(0f, 0f, 100f), 10f,
                    MoveMixMode.ADDITIVE_VELOCITY);
            shout.priority = 200;
            LayeredMove quiet = override(4f, 0);

            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(additiveFirst ? shout : quiet);
            group.add(additiveFirst ? quiet : shout);

            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group));
            assertEquals(4f, out.velocity.z, 1e-6f,
                    "additive queued first = " + additiveFirst);
        }
    }

    /**
     * A losing override contributes <b>nothing</b>, not even a little.
     *
     * <p>Asserted on an axis the winner does not touch, because "the winner's number came out" is
     * also true of an implementation that added the loser in on a different axis and would present
     * as a body drifting sideways during every knockback.
     */
    @Test
    void aLosingOverrideLeavesNoTrace() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LayeredMove strong = override(9f, 5);
        LayeredMove weak = LinearVelocityMove.push(new Vector3f(7f, 0f, 3f), 10f,
                MoveMixMode.OVERRIDE_VELOCITY);
        weak.priority = 1;
        group.add(weak);
        group.add(strong);

        generate(group);
        assertEquals(9f, out.velocity.z, 1e-6f);
        assertEquals(0f, out.velocity.x, 1e-6f, "the loser's sideways push must not survive");
    }

    /**
     * Three moves, six orders, one answer.
     *
     * <p>The property the whole rule exists for. Written as an exhaustive permutation rather than as
     * two hand-picked orders because with three moves the interesting failures are the ones where a
     * middle-priority move is visited between the other two.
     */
    @Test
    void theResultDoesNotDependOnTheOrderTheyWereQueuedIn() {
        int[][] orders = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        for (int[] order : orders) {
            LayeredMove[] moves = {
                    override(9f, 5),
                    override(3f, 1),
                    LinearVelocityMove.push(new Vector3f(0f, 0f, 50f), 10f,
                            MoveMixMode.ADDITIVE_VELOCITY),
            };
            LayeredMoveGroup group = new LayeredMoveGroup();
            for (int index : order) {
                group.add(moves[index]);
            }

            generate(group);
            assertEquals(9f, out.velocity.z, 1e-6f,
                    "order " + java.util.Arrays.toString(order));
        }
    }

    /** Priority travels, or two ends disagree about which shove won. */
    @Test
    void priorityRoundTripsThroughTheWire() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(override(9f, 7));

        var bytes = new com.lowdragmc.entitystudio.core.state.ESStateBytes(64);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(bytes.toByteArray()));

        assertEquals(7, decoded.moves().getFirst().priority);
    }

    /** And survives a rollback, for the same reason {@code elapsed} has to. */
    @Test
    void priorityIsCarriedByACopy() {
        MoveState original = new MoveState();
        original.layered.add(override(9f, 4));

        MoveState snapshot = new MoveState();
        snapshot.copyFrom(original);

        assertEquals(4, snapshot.layered.moves().getFirst().priority);
    }
}

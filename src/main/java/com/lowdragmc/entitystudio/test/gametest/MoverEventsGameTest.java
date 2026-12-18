package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverEvents;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3dc;

/**
 * The mover's events once its tick has settled (doc 90 §7): the mode changed, a rollback, a teleport done or refused,
 * a transition fired, the frame finished with — told once, after the tick, in that order, never for a replayed tick —
 * and the simulation's own pre and post ticks told again on every replay.
 *
 * <p>On a mover of two still modes and two rules keyed to held flags, ticked by hand, so what is heard is what the
 * test made happen. The pre and post ticks on their own, and the solve's side of it, are {@code MoverEventsTest}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverEventsGameTest {

    private static final String BATCH = "es_mover_events";

    static final String A = "test:ev_a";
    static final String B = "test:ev_b";
    static final String TO_B = "test:ev_a_to_b";
    static final String TO_A = "test:ev_b_to_a";

    private MoverEventsGameTest() {}

    /** Two still modes: jump held sends the first to the second on a tick's first slice, descend the second back. */
    private static final class EventMover extends MovementComponent {
        @Override
        public String type() {
            return "test_mover_events_movement";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(still(A))
                    .put(still(B))
                    .transition(A, new OnFlag(TO_B, MoveFlags.JUMP, B, true))
                    .transition(B, new OnFlag(TO_A, MoveFlags.DESCEND, A, false))
                    .starting(A);
        }
    }

    /**
     * Sends the body to {@code to} while {@code flag} is held. The rule into the second mode is asked on the first slice
     * only, so with both flags held the body goes there and back in one tick and stops.
     */
    private static final class OnFlag extends MoveTransition {
        private final String id;
        private final int flag;
        private final String to;

        OnFlag(String id, int flag, String to, boolean firstSlice) {
            this.id = id;
            this.flag = flag;
            this.to = to;
            this.firstSubStepOnly = firstSlice;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
            return input.has(flag) ? to : null;
        }
    }

    private static MovementMode still(String id) {
        return new MovementMode() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public GameplayTagContainer gameplayTags() {
                // no gravity, no floor: nothing makes a rule of the character's want another mode
                return GameplayTagContainer.of(MoverTags.IS_FLYING);
            }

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
                    MoveExecutor.SweepResult sweep) {}
        };
    }

    private record Body(Entity entity, EventMover mover) {}

    /** A studio entity on the floor and a mover of its own, outside any tree: nothing ticks it but the test. */
    private static Body body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        EventMover mover = new EventMover();
        mover.setTarget(new EntityMovementTarget(entity));
        return new Body(entity, mover);
    }

    /**
     * {@link #body} with a box: a studio entity has none unless a mover of its own tree moves it, and a body of no size
     * fits anywhere, so no teleport of it is ever refused. A pig with its AI off, still on the floor.
     */
    private static Body sizedBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig entity = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        entity.setNoAi(true);
        EventMover mover = new EventMover();
        mover.setTarget(new EntityMovementTarget(entity));
        return new Body(entity, mover);
    }

    private static void tick(MovementComponent mover, int flags) {
        mover.setIntentFlags(flags);
        mover.tickMovement();
    }

    /** Everything the eight events tell, in order, through the Java methods; closed together. */
    private static final class Heard {
        final List<String> said = new ArrayList<>();
        final List<MoverEvents.SimulationTick> ticks = new ArrayList<>();
        final List<MoverEvents.Teleport> teleports = new ArrayList<>();
        private final List<Subscription> subscriptions = new ArrayList<>();
        private final MovementComponent mover;
        /** Set when a payload names another mover. */
        boolean stray;

        private Heard(MovementComponent mover) {
            this.mover = mover;
        }

        static Heard on(MovementComponent mover) {
            Heard heard = new Heard(mover);
            heard.subscriptions.add(mover.onPreSimulation(tick -> heard.tick("pre", tick)));
            heard.subscriptions.add(mover.onPostSimulation(tick -> heard.tick("post", tick)));
            heard.subscriptions.add(mover.onRollback(rollback -> {
                heard.from(rollback.mover());
                heard.said.add("rollback " + rollback.firstReplayedFrame() + ".." + rollback.expungedFrame());
            }));
            heard.subscriptions.add(mover.onTeleportSucceeded(teleport -> heard.teleport("teleported", teleport)));
            heard.subscriptions.add(mover.onTeleportFailed(teleport -> heard.teleport("teleport failed", teleport)));
            heard.subscriptions.add(mover.onTransitionTriggered(fired -> {
                heard.from(fired.mover());
                heard.said.add(transition(fired.transition(), fired.from(), fired.to()));
            }));
            heard.subscriptions.add(mover.onModeChanged(changed -> {
                heard.from(changed.mover());
                heard.said.add(mode(changed.previous(), changed.next()) + (changed.causedByRollback() ? " rb" : ""));
            }));
            heard.subscriptions.add(mover.onPostFinalize(finalized -> {
                heard.from(finalized.mover());
                heard.said.add("finalize");
            }));
            return heard;
        }

        private void from(MovementComponent told) {
            stray |= told != mover;
        }

        private void tick(String when, MoverEvents.SimulationTick tick) {
            from(tick.mover());
            ticks.add(tick);
            said.add(when + " " + tick.frame() + (tick.resimulating() ? " resim" : ""));
        }

        private void teleport(String what, MoverEvents.Teleport teleport) {
            from(teleport.mover());
            teleports.add(teleport);
            said.add(what);
        }

        long count(String prefix) {
            return said.stream().filter(line -> line.startsWith(prefix)).count();
        }

        void clear() {
            said.clear();
            ticks.clear();
            teleports.clear();
        }

        void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    static String mode(String from, String to) {
        return "mode " + from + ">" + to;
    }

    static String transition(String id, String from, String to) {
        return "transition " + id + " " + from + ">" + to;
    }

    private static void assertAt(GameTestHelper helper, String label, double x, double y, double z, Vector3dc at) {
        assertEq(helper, label + " x", x, at.x(), 1e-9);
        assertEq(helper, label + " y", y, at.y(), 1e-9);
        assertEq(helper, label + " z", z, at.z(), 1e-9);
    }

    /**
     * A stone column with no room in it from the floor up past the teleport's reach; its foot's centre, absolute. At x
     * 4: the next test of the batch stands 6 blocks along x.
     */
    private static Vec3 buildPillar(GameTestHelper helper) {
        for (int y = 2; y <= 6; y++) {
            helper.setBlock(new BlockPos(4, y, 4), Blocks.STONE);
        }
        return helper.absoluteVec(new Vec3(4.5, 2, 4.5));
    }

    private static void clearPillar(GameTestHelper helper) {
        for (int y = 2; y <= 6; y++) {
            helper.setBlock(new BlockPos(4, y, 4), Blocks.AIR);
        }
    }

    /**
     * One tick: its pre and post inside the simulation; then, once settled, what happened inside it in the order it
     * happened (the teleport, applied before the step, then the transition the step fired), the mode it settled in,
     * and last the frame finished with. A teleport hands over where the body stood and where it was asked to go.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTickIsToldInsideTheSimulationThenOnceSettledInOrder(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        Entity entity = body.entity();
        tick(mover, MoveFlags.NONE); // into its starting mode before anybody listens
        Heard heard = Heard.on(mover);
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        float yaw = mover.state().yaw;
        int frame = entity.tickCount;

        assertTrue(
                helper,
                "queued",
                mover.queueInstantEffect(TeleportEffect.to(x + 3, y, z + 1).facing(90f)));
        tick(mover, MoveFlags.JUMP);

        assertEq(
                helper,
                "told in order",
                List.of("pre " + frame, "post " + frame, "teleported", transition(TO_B, A, B), mode(A, B), "finalize"),
                heard.said);
        assertEq(helper, "the body really went", 3.0, entity.getX() - x, 1e-6);
        assertEq(helper, "and changed mode", B, mover.modeId());
        assertTrue(helper, "every payload is this mover's", !heard.stray);
        assertEq(helper, "a tick's length", 0.05f, heard.ticks.getFirst().deltaSeconds(), 1e-6f);
        MoverEvents.Teleport teleport = heard.teleports.getFirst();
        assertAt(helper, "from where it stood", x, y, z, teleport.from());
        assertAt(helper, "to where it was asked", x + 3, y, z + 1, teleport.to());
        assertEq(helper, "facing as it was", yaw, teleport.fromYaw(), 1e-6f);
        assertEq(helper, "and as it was asked", 90f, teleport.toYaw(), 1e-6f);
        helper.succeed();
    }

    /**
     * Into another mode and back within one tick is no change: both transitions are told, in the order they fired, and
     * no mode change. The in-simulation hook proves the body did go there and back.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aChangeAndBackWithinATickIsNoChange(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        tick(mover, MoveFlags.NONE);
        Heard heard = Heard.on(mover);
        List<String> inSimulation = new ArrayList<>();
        mover.addMovementModeChangedListener((m, previous, next) -> inSimulation.add(previous + ">" + next));
        int frame = body.entity().tickCount;

        tick(mover, MoveFlags.JUMP | MoveFlags.DESCEND);

        assertEq(helper, "there and back inside the tick", List.of(A + ">" + B, B + ">" + A), inSimulation);
        assertEq(
                helper,
                "both transitions told in order, no mode change",
                List.of("pre " + frame, "post " + frame, transition(TO_B, A, B), transition(TO_A, B, A), "finalize"),
                heard.said);
        assertEq(helper, "where it started", A, mover.modeId());
        helper.succeed();
    }

    /**
     * A body's first mode is where it starts, not a change; and a listener arriving is not told what changed before
     * it, however long ago the last one left — then it is told the next change.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theFirstModeAndAListenerArrivingAreNoChange(GameTestHelper helper) {
        EventMover mover = body(helper).mover();
        List<String> first = new ArrayList<>();
        Subscription early = mover.onModeChanged(changed -> first.add(changed.previous() + ">" + changed.next()));

        tick(mover, MoveFlags.NONE);
        assertEq(helper, "it entered its starting mode", A, mover.modeId());
        assertEq(helper, "which is no change", List.of(), first);

        early.close();
        tick(mover, MoveFlags.JUMP);
        assertEq(helper, "moved on with nobody listening", B, mover.modeId());

        List<String> later = new ArrayList<>();
        mover.onModeChanged(changed -> later.add(changed.previous() + ">" + changed.next()));
        tick(mover, MoveFlags.NONE);
        assertEq(helper, "the change before it arrived is not told", List.of(), later);
        tick(mover, MoveFlags.DESCEND);
        assertEq(helper, "the next one is", List.of(B + ">" + A), later);
        assertEq(helper, "and the listener that left heard none of it", List.of(), first);
        helper.succeed();
    }

    /** The script event's mode filter is the mode the body went into. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theModeFilterIsTheModeGoneInto(GameTestHelper helper) {
        EventMover mover = body(helper).mover();
        tick(mover, MoveFlags.NONE);
        List<String> intoB = new ArrayList<>();
        List<String> all = new ArrayList<>();
        MoverEvents.ON_MOVEMENT_MODE_CHANGED.listen(
                mover, Map.of("mode", B), changed -> intoB.add(changed.previous() + ">" + changed.next()));
        MoverEvents.ON_MOVEMENT_MODE_CHANGED.listen(
                mover, Map.of(), changed -> all.add(changed.previous() + ">" + changed.next()));

        tick(mover, MoveFlags.JUMP);
        tick(mover, MoveFlags.DESCEND);

        assertEq(helper, "both changes happened", List.of(A + ">" + B, B + ">" + A), all);
        assertEq(helper, "the filter let through the one into it", List.of(A + ">" + B), intoB);
        helper.succeed();
    }

    /**
     * A replay tells its ticks' pre and post again, each marked as a replay, and nothing else while it runs — the
     * jump's transition fires again in it and is not told. The next tick tells the rollback once, from the first frame
     * run again to the last thrown away, and no mode change: the body settled where it was.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReplayTellsItsTicksAgainAndItsRollbackOnceAfter(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        tick(mover, MoveFlags.NONE); // frame 0
        Heard heard = Heard.on(mover);
        List<String> inSimulation = new ArrayList<>();
        mover.addMovementModeChangedListener((m, previous, next) -> inSimulation.add(previous + ">" + next));
        for (int flags : new int[] {MoveFlags.NONE, MoveFlags.NONE, MoveFlags.JUMP, MoveFlags.NONE, MoveFlags.NONE}) {
            tick(mover, flags); // frames 1 to 5, the jump on 3
        }
        assertEq(helper, "the jump's transition told once", 1L, heard.count("transition"));
        assertEq(
                helper,
                "and its mode change",
                List.of(mode(A, B)),
                heard.said.stream().filter(line -> line.startsWith("mode")).toList());
        assertEq(helper, "each tick finished with once", 5L, heard.count("finalize"));
        heard.clear();
        inSimulation.clear();

        assertTrue(helper, "the frame is still held", backend.replayFrom(mover, body.entity(), 2));

        assertEq(
                helper,
                "the replay told inside the simulation only, each tick a replay",
                List.of(
                        "pre 2 resim",
                        "post 2 resim",
                        "pre 3 resim",
                        "post 3 resim",
                        "pre 4 resim",
                        "post 4 resim",
                        "pre 5 resim",
                        "post 5 resim"),
                heard.said);
        assertTrue(helper, "the jump's rule fired again in it: " + inSimulation, inSimulation.contains(A + ">" + B));
        heard.clear();

        tick(mover, MoveFlags.NONE); // frame 6
        assertEq(
                helper,
                "the rollback told once, as a round of its own before the next tick; no transition, no mode change",
                List.of("rollback 2..5", "pre 6", "post 6", "finalize"),
                heard.said);
        helper.succeed();
    }

    /**
     * A correction that leaves the body in another mode tells that change once its round settles, marked as the
     * correction's; the next change, with no correction behind it, is not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionsOwnChangeIsMarked(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        tick(mover, MoveFlags.NONE); // frame 0
        Heard heard = Heard.on(mover);
        for (int flags : new int[] {MoveFlags.NONE, MoveFlags.NONE, MoveFlags.JUMP, MoveFlags.NONE, MoveFlags.NONE}) {
            tick(mover, flags); // frames 1 to 5, the jump on 3
        }
        assertEq(helper, "the jump took it into the second mode", B, mover.modeId());
        // the server never saw the jump: after move 3 the body was as before it
        MoveSnapshot server = backend.snapshotAt(3);
        assertTrue(helper, "the state before the jump is held", server != null && A.equals(server.state().modeId));
        heard.clear();

        assertTrue(helper, "the correction applied", backend.correctAfter(mover, body.entity(), 3, server));
        assertEq(helper, "and put it back", A, mover.modeId());
        assertEq(
                helper,
                "its replay told inside the simulation, nothing settled yet",
                List.of("pre 4 resim", "post 4 resim", "pre 5 resim", "post 5 resim"),
                heard.said);
        heard.clear();

        tick(mover, MoveFlags.JUMP); // frame 6, jumping again
        assertEq(
                helper,
                "the correction's round before the tick, its change marked as its; the tick's own change not",
                List.of(
                        "rollback 4..5",
                        mode(B, A) + " rb",
                        "pre 6",
                        "post 6",
                        transition(TO_B, A, B),
                        mode(A, B),
                        "finalize"),
                heard.said);
        helper.succeed();
    }

    /** Two corrections before a tick are one rollback told: from the earliest frame run again to the latest thrown away. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void twoCorrectionsBeforeATickAreToldAsOne(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        tick(mover, MoveFlags.NONE); // frame 0
        Heard heard = Heard.on(mover);
        for (int i = 1; i <= 5; i++) {
            tick(mover, MoveFlags.NONE);
        }
        heard.clear();

        assertTrue(helper, "corrected from 4", backend.replayFrom(mover, body.entity(), 4));
        assertTrue(helper, "then from 2", backend.replayFrom(mover, body.entity(), 2));
        assertEq(helper, "two rollbacks happened", 2, mover.rollbackEpoch());
        assertEq(helper, "six frames replayed, each told as one", 12L, heard.count("pre") + heard.count("post"));
        assertTrue(
                helper, "all of them replays", heard.ticks.stream().allMatch(MoverEvents.SimulationTick::resimulating));
        heard.clear();

        tick(mover, MoveFlags.NONE); // frame 6
        assertEq(helper, "told once", List.of("rollback 2..5", "pre 6", "post 6", "finalize"), heard.said);
        helper.succeed();
    }

    /**
     * A refused teleport is told as failed, with where it was asked to go and where the body stayed; the body does not
     * move.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRefusedTeleportIsToldAsFailed(GameTestHelper helper) {
        Body body = sizedBody(helper);
        EventMover mover = body.mover();
        Entity entity = body.entity();
        tick(mover, MoveFlags.NONE);
        Heard heard = Heard.on(mover);
        Vec3 inside = buildPillar(helper);
        try {
            double x = entity.getX();
            double y = entity.getY();
            double z = entity.getZ();
            float yaw = mover.state().yaw;
            int frame = entity.tickCount;

            mover.queueInstantEffect(TeleportEffect.to(inside.x, inside.y, inside.z));
            tick(mover, MoveFlags.NONE);

            assertEq(
                    helper,
                    "told as failed, nothing as done",
                    List.of("pre " + frame, "post " + frame, "teleport failed", "finalize"),
                    heard.said);
            assertEq(helper, "the body stayed", 0.0, entity.position().distanceTo(new Vec3(x, y, z)), 1e-9);
            MoverEvents.Teleport refused = heard.teleports.getFirst();
            assertAt(helper, "from where it stood", x, y, z, refused.from());
            assertAt(helper, "to where it was asked", inside.x, inside.y, inside.z, refused.to());
            assertEq(helper, "facing as it was", yaw, refused.fromYaw(), 1e-6f);
            assertEq(helper, "asked to keep it", yaw, refused.toYaw(), 1e-6f);
        } finally {
            clearPillar(helper);
        }
        helper.succeed();
    }

    /**
     * A teleport queued from the pre tick is the tick's own and runs again when the tick is replayed; told once, when
     * it first happened, never for the replay.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReplayedTeleportIsNotToldAgain(GameTestHelper helper) {
        Body body = body(helper);
        EventMover mover = body.mover();
        Entity entity = body.entity();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        int[] queued = {0};
        mover.onPreSimulation(tick -> {
            if (tick.frame() == 2) {
                queued[0]++;
                mover.queueInstantEffect(TeleportEffect.to(x + 3, y, z));
            }
        });
        tick(mover, MoveFlags.NONE); // frame 0
        Heard heard = Heard.on(mover);
        for (int i = 1; i <= 3; i++) {
            tick(mover, MoveFlags.NONE);
        }
        assertEq(helper, "told when it happened", 1L, heard.count("teleported"));
        assertEq(helper, "and it did", 3.0, entity.getX() - x, 1e-6);
        heard.clear();

        assertTrue(helper, "the frame is still held", backend.replayFrom(mover, entity, 1));
        assertEq(helper, "the replay of frame 2 teleported again", 2, queued[0]);
        assertEq(helper, "to the same place", 3.0, entity.getX() - x, 1e-6);
        tick(mover, MoveFlags.NONE); // frame 4

        assertEq(helper, "never told for the replay", 0L, heard.count("teleport"));
        assertTrue(helper, "whose round was told: " + heard.said, heard.said.contains("rollback 1..3"));
        helper.succeed();
    }

    /**
     * Closing the subscriptions stops all eight; and a listener closing itself as it is told misses the next telling
     * while the one after it misses nothing — two transitions in one round are two tellings.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void closingTheSubscriptionsStopsTheTelling(GameTestHelper helper) {
        Body body = sizedBody(helper);
        EventMover mover = body.mover();
        Entity entity = body.entity();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        tick(mover, MoveFlags.NONE); // frame 0
        Heard open = Heard.on(mover);
        Heard closed = Heard.on(mover);
        closed.close();
        int[] selfClosing = {0};
        int[] after = {0};
        Subscription[] own = new Subscription[1];
        own[0] = mover.onTransitionTriggered(fired -> {
            selfClosing[0]++;
            own[0].close();
        });
        mover.onTransitionTriggered(fired -> after[0]++);
        Vec3 inside = buildPillar(helper);
        try {
            mover.queueInstantEffect(TeleportEffect.to(entity.getX() + 2, entity.getY(), entity.getZ()));
            tick(mover, MoveFlags.JUMP | MoveFlags.DESCEND); // frame 1: teleported, there and back
            tick(mover, MoveFlags.JUMP); // frame 2: a change of mode
            mover.queueInstantEffect(TeleportEffect.to(inside.x, inside.y, inside.z));
            tick(mover, MoveFlags.NONE); // frame 3: a refused teleport
        } finally {
            clearPillar(helper);
        }
        assertTrue(helper, "corrected", backend.replayFrom(mover, entity, 1));
        tick(mover, MoveFlags.NONE); // frame 4: the rollback

        for (String kind :
                List.of("pre", "post", "teleported", "teleport failed", "transition", "mode", "rollback", "finalize")) {
            assertTrue(helper, "left open, " + kind + " was told: " + open.said, open.count(kind) > 0);
        }
        assertEq(helper, "closed, nothing was", List.of(), closed.said);
        assertEq(helper, "closed as it was told, it heard that once", 1, selfClosing[0]);
        assertEq(helper, "the one after it heard all three", 3, after[0]);
        helper.succeed();
    }
}

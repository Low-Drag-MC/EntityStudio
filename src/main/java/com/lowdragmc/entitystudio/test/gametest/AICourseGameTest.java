package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A body following somebody over the obstacle course</b> (doc 50 §5.11, G3c's second commit): {@link NavCourse}'s
 * stairs up and down, slab, moss carpet, shut wooden door, jump, three-block drop, ladder and water, behind a leader
 * walking it a little faster than the body walks — so the body is chasing the whole way, finding its way again every
 * time the leader gets a block further on, as a body following a player does.
 *
 * <p>The body is a script's: AI MoveTo, its Target Actor the leader. It is judged on what it does, not on what its
 * path says: it gets there, On Success once and On Fail never; no tick moves it as far as a teleport would; no two
 * seconds pass without it getting anywhere while the leader is ahead; it does not keep turning back; and the door it
 * opened is shut again behind it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AICourseGameTest {

    private static final String SCRIPT_REF = "estest:ai_course";
    private static final String GO = "go";
    /** Where the course's base goes in the test's structure. */
    private static final BlockPos BASE = new BlockPos(8, 1, 8);

    private static final double LEADER_SPEED = NavCourse.LEADER_SPEED;
    private static final double HEAD_START = NavCourse.HEAD_START;

    private AICourseGameTest() {}

    /**
     * ⭐ <b>Over the whole course after a leader, and it looks right doing it.</b> The numbers it comes out with are
     * logged — how long, the furthest a tick moved it, the least it moved in two seconds with the leader ahead, how
     * often it turned back — so a change that makes it worse shows before it fails.
     */
    @GameTest(template = "nav_maze", batch = "ai_course", timeoutTicks = 2000)
    @PrefixGameTestTemplate(false)
    public static void aBodyFollowsALeaderOverTheWholeCourseSmoothly(GameTestHelper helper) {
        NavCourse.build((x, y, z, state) -> helper.setBlock(BASE.offset(x, y, z), state));
        Vec3 start = at(helper, NavCourse.start());
        StudioLivingEntity entity = helper.spawn(
                ESEntities.STUDIO_LIVING.get(),
                BlockPos.containing(
                        BASE.getX() + NavCourse.start().x,
                        BASE.getY() + NavCourse.start().y,
                        BASE.getZ() + NavCourse.start().z));
        CompoundTag script = followScript();
        var tree = MoverPrefabs.giveBody(
                entity,
                ESMountFlags.CONTROL_ONLY,
                ESAssets.builder()
                        .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                        .build(),
                AICourseGameTest::follower);
        helper.assertTrue(tree != null, "the body's tree built");
        PathFollowingComponent following = tree.root().getComponent(PathFollowingComponent.class);
        ScriptComponent runner = tree.root().getComponent(ScriptComponent.class);
        Marker leader = helper.spawn(EntityType.MARKER, BlockPos.ZERO);
        double[] walked = {HEAD_START};
        place(helper, leader, walked[0]);
        List<Vec3> track = new ArrayList<>();
        List<Double> ahead = new ArrayList<>();
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(entity.onGround() && runner.runner() != null, "not standing yet");
                    helper.assertTrue(system.isSettled(), "still building: " + system.stats());
                    helper.assertTrue(
                            system.section(sectionKey(entity.blockPosition())) != null, "its own section not built");
                })
                .thenExecute(() -> {
                    helper.assertTrue(entity.position().distanceTo(start) < 1.0, "at the start: " + entity.position());
                    // its searches kept, as F3+R keeps them: what the last one ran into says why, if it fails
                    following.setRecordingSearches(true);
                    helper.assertTrue(runner.callCustomScriptEvent(GO, leader), "the script has its go event");
                })
                .thenWaitUntil(() -> {
                    // the leader walks on; the body is watched every tick until its move has ended
                    walked[0] = Math.min(NavCourse.length(), walked[0] + LEADER_SPEED * 0.05);
                    place(helper, leader, walked[0]);
                    track.add(entity.position());
                    ahead.add(entity.position().distanceTo(leader.position()));
                    helper.assertTrue(
                            var(runner, "success") != null || var(runner, "fail") != null, "still on its way");
                })
                .thenExecute(() -> {
                    String report = report(track, ahead);
                    EntityStudio.LOGGER.info("[es] course: {}", report);
                    BlockPos origin = helper.absolutePos(BASE);
                    var search = following.lastSearch();
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(var(runner, "success"))) && var(runner, "fail") == null,
                            "On Success, and no On Fail: " + var(runner, "success") + " / " + var(runner, "fail")
                                    + " (" + following.lastResult() + ", last search "
                                    + (search == null
                                            ? "none"
                                            : search.status() + " from "
                                                    + search.from()
                                                            .subtract(origin.getX(), origin.getY(), origin.getZ())
                                                    + " to "
                                                    + search.to().subtract(origin.getX(), origin.getY(), origin.getZ()))
                                    + ", at " + entity.position().subtract(origin.getX(), origin.getY(), origin.getZ())
                                    + ", the leader at "
                                    + leader.position().subtract(origin.getX(), origin.getY(), origin.getZ())
                                    + ") — " + report);
                    Vec3 end = at(helper, NavCourse.end());
                    helper.assertTrue(
                            entity.position().distanceTo(end) < 2.0,
                            "at the end: " + entity.position() + " for " + end + " — " + report);
                    helper.assertTrue(following.status() == PathFollowingStatus.IDLE, "nothing left moving");
                    helper.assertTrue(farthestStep(track) < 1.0, "no tick moves it as a teleport would — " + report);
                    helper.assertTrue(
                            stalls(track, ahead) == 0,
                            "never two seconds without getting anywhere while" + " the leader was ahead — " + report);
                    helper.assertTrue(turnsBack(track) <= 6, "it does not keep turning back — " + report);
                    helper.assertTrue(furthestBack(track) < 0.5, "nor go back down the course — " + report);
                    var door = helper.getLevel()
                            .getBlockState(helper.absolutePos(
                                    BASE.offset(NavCourse.DOOR_X, NavCourse.groundTop(NavCourse.DOOR_X), 1)));
                    helper.assertTrue(
                            door.getBlock() instanceof DoorBlock && !door.getValue(DoorBlock.OPEN),
                            "the door shut again behind it: " + door);
                    leader.discard();
                    entity.discard();
                })
                .thenSucceed();
    }

    /** A mover, an AI controller, path following, a nav mover that opens doors, and the script. */
    private static ESObject follower() {
        ESObject root = new ESObject("Follower");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new AIControllerComponent());
        root.addComponent(new PathFollowingComponent());
        NavMoverComponent navMover = new NavMoverComponent();
        navMover.setCapability(NavCapabilities.OPEN_DOORS, true);
        root.addComponent(navMover);
        ScriptComponent component = new ScriptComponent();
        component.setScriptRef(SCRIPT_REF);
        root.addComponent(component);
        return root;
    }

    /** {@code go(leader) → AI MoveTo(Target Actor = leader) → On Success → success; On Fail → fail}. */
    private static CompoundTag followScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(go, "name", GO);
        GraphAuthoring.setOption(
                go,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("leader", TypeHandleHelpers.fromType(Entity.class)))));
        NodeModel move = GraphAuthoring.addFunction(model, AIMoveToTask.class, "aiMoveTo", new Vector2f(300, 0));
        GraphAuthoring.wire(model, go, EventParams.portId(0), move, "targetActor");
        GraphAuthoring.wire(model, go, "next", move, "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onSuccess",
                ESGameTestHelpers.setFrom(model, "success", move, "movementResult", 700, 200),
                "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onFail",
                ESGameTestHelpers.setFrom(model, "fail", move, "movementResult", 700, 400),
                "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The leader {@code distance} blocks along the course. */
    private static void place(GameTestHelper helper, Entity leader, double distance) {
        Vec3 to = at(helper, NavCourse.along(distance));
        leader.teleportTo(to.x, to.y, to.z);
    }

    /** A place in the course's blocks, in the level's. */
    private static Vec3 at(GameTestHelper helper, Vec3 inCourse) {
        BlockPos origin = helper.absolutePos(BASE);
        return new Vec3(origin.getX() + inCourse.x, origin.getY() + inCourse.y, origin.getZ() + inCourse.z);
    }

    // ---- how it looked ----

    /** Two seconds. */
    private static final int WINDOW = 40;

    /** The furthest one tick moved it. */
    private static double farthestStep(List<Vec3> track) {
        double farthest = 0;
        for (int i = 1; i < track.size(); i++) {
            farthest = Math.max(farthest, track.get(i).distanceTo(track.get(i - 1)));
        }
        return farthest;
    }

    /** How many two-second windows it got less than half a block anywhere in, the leader over three blocks ahead. */
    private static int stalls(List<Vec3> track, List<Double> ahead) {
        int stalls = 0;
        for (int i = WINDOW; i < track.size(); i++) {
            if (ahead.get(i) > 3.0 && track.get(i).distanceTo(track.get(i - WINDOW)) < 0.5) {
                stalls++;
                i += WINDOW - 1; // a stall once, however long
            }
        }
        return stalls;
    }

    /** The least it got anywhere in two seconds with the leader over three blocks ahead. */
    private static double leastInAWindow(List<Vec3> track, List<Double> ahead) {
        double least = Double.MAX_VALUE;
        for (int i = WINDOW; i < track.size(); i++) {
            if (ahead.get(i) > 3.0) {
                least = Math.min(least, track.get(i).distanceTo(track.get(i - WINDOW)));
            }
        }
        return least;
    }

    /** How many ticks its way across turned back on the tick before's by more than 120 degrees, both under way. */
    private static int turnsBack(List<Vec3> track) {
        int turns = 0;
        for (int i = 2; i < track.size(); i++) {
            double ax = track.get(i - 1).x - track.get(i - 2).x;
            double az = track.get(i - 1).z - track.get(i - 2).z;
            double bx = track.get(i).x - track.get(i - 1).x;
            double bz = track.get(i).z - track.get(i - 1).z;
            double a = Math.hypot(ax, az);
            double b = Math.hypot(bx, bz);
            if (a > 0.05 && b > 0.05 && (ax * bx + az * bz) / (a * b) < -0.5) {
                turns++;
            }
        }
        return turns;
    }

    /**
     * The furthest it went back down the course, blocks along x from the furthest it had got — what a turn back the
     * tick-by-tick count cannot see does: one slowed through a stop, or swung round a curve (review M1).
     */
    private static double furthestBack(List<Vec3> track) {
        double peak = Double.NEGATIVE_INFINITY;
        double back = 0;
        for (Vec3 at : track) {
            peak = Math.max(peak, at.x);
            back = Math.max(back, peak - at.x);
        }
        return back;
    }

    /** How near the leader it ever got before the end — what keeps its move from ending part way. */
    private static double nearest(List<Double> ahead) {
        double nearest = Double.MAX_VALUE;
        // the last two seconds are the arrival
        for (int i = 0; i < ahead.size() - WINDOW; i++) {
            nearest = Math.min(nearest, ahead.get(i));
        }
        return nearest;
    }

    private static String report(List<Vec3> track, List<Double> ahead) {
        return String.format(
                Locale.ROOT,
                "%d ticks, farthest tick %.2f, least in two seconds behind %.2f, %d stalls,"
                        + " %d turns back, furthest back down the course %.2f, nearest the leader before the end %.2f",
                track.size(),
                farthestStep(track),
                leastInAWindow(track, ahead),
                stalls(track, ahead),
                turnsBack(track),
                furthestBack(track),
                nearest(ahead));
    }

    private static Object var(ScriptComponent script, String name) {
        return script.runner() == null ? null : script.runner().variable(name);
    }

    private static long sectionKey(BlockPos pos) {
        return NavSection.key(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }
}

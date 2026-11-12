package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.test.gametest.NavCourse;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A body following the driver over the obstacle course, watched from another machine</b> (doc 50 §5.11, G3c's
 * second commit) — the AI is the server's, and what everybody else sees of it is what this is about.
 *
 * <p>{@link NavCourse} by the stage; the follower ({@link EsMpFixtures#NAV_FOLLOWER}) at its start, sent after the
 * driver by its script's AI MoveTo; the driver walking the course a little faster than the follower walks, moved by
 * the server every tick. The watcher stands beside the course, looking at the follower all the way.
 *
 * <p>What is checked:
 * <ul>
 *   <li>The server's copy got there: On Success, and no On Fail; the door it went through shut behind it.</li>
 *   <li>The watcher's copy of the same script, told to follow too: the AI MoveTo is the server's — skipped there,
 *       only Then goes on, and it never says On Success or On Fail (G3c review H1: a client's copy used to fail at once,
 *       and play whatever that branch played).</li>
 *   <li>As the watcher draws it, frame by frame: never a pop (a quarter of a block or more in a frame, faster than
 *       anything here goes), never standing still for a second while it is on its way. Every frame drawn faster than
 *       15 blocks a second is logged.</li>
 * </ul>
 *
 * <p>⚠️ Everything goes back in the teardown: the blocks the course stood in, the follower, the driver's ticker, place
 * and game mode.
 */
@LDLRegister(
        name = "es_mp_nav_course",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpNavCourseScenario implements MPScenario {

    private static final String COURSE = "es.mp.course.course";
    private static final String FOLLOWER = "es.mp.course.follower";
    private static final String LEADER = "es.mp.course.leader";
    private static final String SEEN = "es.mp.course.seen";
    private static final String FRAME = "es.mp.course.frame";
    private static final String STILL_SINCE = "es.mp.course.still_since";
    private static final double LEADER_SPEED = NavCourse.LEADER_SPEED;
    private static final double HEAD_START = NavCourse.HEAD_START;
    /** Seconds of the wall's clock — see NavCourseScenario's: a stalled server reads as this. */
    private static final double LONGEST_STILL = 1.0;
    /** A pop: this far in one frame, blocks, at more than 30 a second — see NavCourseScenario's. */
    private static final double SNAP = 0.25;

    /** The course as built: where, and what was there before. */
    private record Built(BlockPos base, List<BlockPos> at, List<BlockState> was) {}

    private record Seen(long nanos, Vec3 at) {}

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "navigation", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("build the course by the stage, the watcher beside it, the driver a little way along it", sc -> {
            ServerLevel level = sc.server().overworld();
            BlockPos base = course(sc);
            List<BlockPos> at = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            NavCourse.build((x, y, z, state) -> {
                BlockPos pos = base.offset(x, y, z);
                at.add(pos);
                was.add(level.getBlockState(pos));
                level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            });
            sc.put(COURSE, new Built(base, at, was));
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            watcher.setGameMode(GameType.CREATIVE);
            EsMpStage.place(watcher, level, base.getX() + NavCourse.LENGTH / 2.0, base.getZ() - 7.0, 0f);
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            // the server walks it, a teleport a tick: flying, so nothing pulls it down in between. ⚠️ Not a
            // spectator — a spectator is sent to nobody else (ServerPlayer.broadcastToPlayer), and the watcher's copy
            // of the follower would have nobody to follow
            driver.setGameMode(GameType.CREATIVE);
            driver.getAbilities().flying = true;
            driver.onUpdateAbilities();
            lead(driver, base, HEAD_START);
        });
        s.server("the follower at the course's start", sc -> {
            ServerLevel level = sc.server().overworld();
            StudioLivingEntity follower = ESEntities.STUDIO_LIVING.get().create(level);
            if (follower == null) {
                throw new IllegalStateException("no studio_living");
            }
            Vec3 start = in(sc.<Built>get(COURSE).base(), NavCourse.start());
            follower.moveTo(start.x, start.y, start.z, -90f, 0f);
            follower.setInvulnerable(true);
            follower.setSilent(true);
            level.addFreshEntity(follower);
            follower.setPrefabRef(EsMpFixtures.NAV_FOLLOWER);
            sc.put(FOLLOWER, follower.getId());
        });
        s.serverWaitUntil("it stands, with its tree and navigation built round it", sc -> {
            Entity follower = follower(sc);
            NavigationSystem system = NavigationSystem.of(sc.server().overworld());
            return follower != null
                    && follower.onGround()
                    && following(sc) != null
                    && system.isSettled()
                    && system.section(follower.getBlockX() >> 4, follower.getBlockY() >> 4, follower.getBlockZ() >> 4)
                            != null;
        });
        s.client(EsMpStage.WATCHER, "the watcher has the follower", b -> b.step(
                        "first person, out of its own way, hit boxes drawn — the follower has no mesh", ctx -> {
                            EsMpClient.firstPerson(ctx);
                            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true);
                        })
                .timeoutMs(20_000)
                .waitUntil("its copy of the follower", ctx -> clientFollower(ctx) != null)
                .timeoutMs(20_000)
                .waitUntil("and its copy's script running", ctx -> {
                    ScriptComponent script = ESEntityRuntime.find(clientFollower(ctx), ScriptComponent.class);
                    return script != null && script.runner() != null;
                })
                .timeoutMs(20_000)
                .waitUntil("and the driver", ctx -> EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME) != null));

        s.server("send it after the driver, and set the driver walking", sc -> {
            Entity follower = follower(sc);
            ScriptComponent script = ESEntityRuntime.find(follower, ScriptComponent.class);
            ServerPlayer driver = sc.player(EsMpStage.DRIVER);
            if (script == null || !script.callCustomScriptEvent("follow", driver)) {
                throw new IllegalStateException("the follower's script has no follow event");
            }
            BlockPos base = sc.<Built>get(COURSE).base();
            long from = driver.serverLevel().getGameTime();
            Consumer<ServerTickEvent.Post> leader = event -> {
                double walked =
                        HEAD_START + LEADER_SPEED * (driver.serverLevel().getGameTime() - from) * 0.05;
                lead(driver, base, Math.min(NavCourse.length(), walked));
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, leader);
            sc.put(LEADER, leader);
        });

        s.client(EsMpStage.WATCHER, "the watcher's copy follows too, and watches it all the way", b -> b.step(
                        "tell its copy to follow the driver", ctx -> {
                            Entity follower = clientFollower(ctx);
                            ScriptComponent script = ESEntityRuntime.find(follower, ScriptComponent.class);
                            ctx.check(
                                    "its copy has the follow event",
                                    script != null
                                            && script.callCustomScriptEvent(
                                                    "follow", EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME)));
                            ctx.put(SEEN, new ArrayList<Seen>());
                        })
                .check(
                        "Then went on here, and nothing was asked for — the AI MoveTo is the server's",
                        ctx -> "then".equals(String.valueOf(variable(ctx, "then")))
                                && variable(ctx, "success") == null
                                && variable(ctx, "fail") == null)
                .timeoutMs(60_000)
                .waitUntil("it has walked the course, and stands at its end", ctx -> {
                    Entity follower = clientFollower(ctx);
                    if (follower == null) {
                        return false;
                    }
                    int frame = ESFrameDriver.frame();
                    if (Integer.valueOf(frame).equals(ctx.get(FRAME))) {
                        return false;
                    }
                    ctx.put(FRAME, frame);
                    float partial = ClientFrames.partialTicks();
                    Vec3 drawn = follower.getPosition(partial).add(MoverVisualOffset.of(follower, partial));
                    EsMpClient.lookAtPoint(ctx, drawn.x, drawn.y + 1.0, drawn.z);
                    List<Seen> seen = ctx.get(SEEN);
                    long now = System.nanoTime();
                    if (!seen.isEmpty() && seen.getLast().at().distanceTo(drawn) > 1.0E-3) {
                        ctx.state().remove(STILL_SINCE);
                    } else if (ctx.get(STILL_SINCE) == null) {
                        ctx.put(STILL_SINCE, now);
                    }
                    seen.add(new Seen(now, drawn));
                    Vec3 end = in(courseBase(ctx), NavCourse.end());
                    Long stillSince = ctx.get(STILL_SINCE);
                    // at the end: within reach of the driver's feet, and drawn still for a second
                    return drawn.distanceTo(end) < 2.5 && stillSince != null && now - stillSince > 1_000_000_000L;
                })
                .screenshot("70_at_the_end")
                .check("as the watcher drew it: never a teleport, and never still while it was on its way", ctx -> {
                    List<Seen> seen = ctx.get(SEEN);
                    BlockPos base = courseBase(ctx);
                    Vec3 end = in(base, NavCourse.end());
                    double fastest = 0;
                    double longestStill = 0;
                    long stillFrom = -1;
                    for (int i = 1; i < seen.size(); i++) {
                        Seen was = seen.get(i - 1);
                        Seen now = seen.get(i);
                        double gap = (now.nanos() - was.nanos()) / 1.0E9;
                        double moved = now.at().distanceTo(was.at());
                        if (gap <= 0.2 && moved >= SNAP) {
                            fastest = Math.max(fastest, moved / Math.max(gap, 1.0E-3));
                        }
                        if (gap <= 0.2 && moved > 0.1 && moved / Math.max(gap, 1.0E-3) > 15.0) {
                            ctx.log(String.format(
                                    Locale.ROOT,
                                    "  fast frame: %.2f in %.3f s at %.2f along, %.2f up",
                                    moved,
                                    gap,
                                    now.at().x - base.getX(),
                                    now.at().y - base.getY()));
                        }
                        // still on its way: not yet at the end
                        if (moved < 1.0E-4 && now.at().distanceTo(end) > 2.5) {
                            if (stillFrom < 0) {
                                stillFrom = was.nanos();
                            }
                            longestStill = Math.max(longestStill, (now.nanos() - stillFrom) / 1.0E9);
                        } else {
                            stillFrom = -1;
                        }
                    }
                    ctx.log(String.format(
                            Locale.ROOT,
                            "%d frames, fastest teleport-sized frame %.1f blocks a second,"
                                    + " longest still on its way %.3f s",
                            seen.size(),
                            fastest,
                            longestStill));
                    return seen.size() > 100 && fastest < 30.0 && longestStill < LONGEST_STILL;
                })
                // ⚠️ Then asked again: a copy whose script started over in between would pass the rest vacuously —
                // and only this, the end, can catch an answer said a tenth of a second on (review L1)
                .check(
                        "and its copy never said On Success or On Fail, the same run still",
                        ctx -> "then".equals(String.valueOf(variable(ctx, "then")))
                                && variable(ctx, "success") == null
                                && variable(ctx, "fail") == null));

        s.server("the server's copy got there, and said so once", sc -> {
            Entity follower = follower(sc);
            ScriptComponent script = ESEntityRuntime.find(follower, ScriptComponent.class);
            Object success = script == null || script.runner() == null
                    ? null
                    : script.runner().variable("success");
            Object fail = script == null || script.runner() == null
                    ? null
                    : script.runner().variable("fail");
            sc.log("the server's copy: success " + success + ", fail " + fail + ", at " + follower.position());
            sc.check(
                    "On Success, and no On Fail: " + success + " / " + fail,
                    "SUCCESS".equals(String.valueOf(success)) && fail == null);
            PathFollowingComponent following = following(sc);
            sc.check("nothing left moving", following != null && following.status() == PathFollowingStatus.IDLE);
            Built built = sc.get(COURSE);
            BlockState door = sc.server()
                    .overworld()
                    .getBlockState(built.base().offset(NavCourse.DOOR_X, NavCourse.groundTop(NavCourse.DOOR_X), 1));
            sc.check(
                    "the door it went through is shut again: " + door,
                    door.getBlock() instanceof DoorBlock && !door.getValue(DoorBlock.OPEN));
        });

        s.teardownServer("stop the driver, take the follower and the course away", sc -> {
            Object leader = sc.get(LEADER);
            if (leader != null) {
                NeoForge.EVENT_BUS.unregister(leader);
                sc.state().remove(LEADER);
            }
            Entity follower = follower(sc);
            if (follower != null) {
                follower.discard();
            }
            Built built = sc.get(COURSE);
            if (built != null) {
                ServerLevel level = sc.server().overworld();
                // ⚠️ no neighbour told: a carpet or a door half whose support went first would drop as an item
                for (int i = 0; i < built.at().size(); i++) {
                    level.setBlock(
                            built.at().get(i), built.was().get(i), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                sc.state().remove(COURSE);
            }
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
        s.teardownAllClients(
                "hit boxes off",
                b -> b.step("off", ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false)));
    }

    /** Where the course goes: just past the stage, along +x, on the ground. */
    private static BlockPos course(ServerContext sc) {
        return BlockPos.containing(EsMpStage.X + 3, EsMpStage.Y, EsMpStage.Z + 6);
    }

    /** The same, worked out on a client: it is a fixed place. */
    private static BlockPos courseBase(TestContext ctx) {
        return BlockPos.containing(EsMpStage.X + 3, EsMpStage.Y, EsMpStage.Z + 6);
    }

    /** The driver {@code distance} along the course, looking back at the follower. */
    private static void lead(ServerPlayer driver, BlockPos base, double distance) {
        Vec3 at = in(base, NavCourse.along(distance));
        driver.connection.teleport(at.x, at.y, at.z, 90f, 25f);
    }

    private static Vec3 in(BlockPos base, Vec3 inCourse) {
        return new Vec3(base.getX() + inCourse.x, base.getY() + inCourse.y, base.getZ() + inCourse.z);
    }

    @Nullable
    private static Entity follower(ServerContext sc) {
        Integer id = sc.get(FOLLOWER);
        return id == null ? null : sc.server().overworld().getEntity(id);
    }

    @Nullable
    private static PathFollowingComponent following(ServerContext sc) {
        Entity follower = follower(sc);
        return follower == null ? null : ESEntityRuntime.find(follower, PathFollowingComponent.class);
    }

    /** This client's copy of the follower: the studio body wearing the follower's prefab. */
    @Nullable
    private static Entity clientFollower(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity body && EsMpFixtures.NAV_FOLLOWER.equals(body.prefabRef())) {
                return entity;
            }
        }
        return null;
    }

    @Nullable
    private static Object variable(TestContext ctx, String name) {
        Entity follower = clientFollower(ctx);
        ScriptComponent script = follower == null ? null : ESEntityRuntime.find(follower, ScriptComponent.class);
        return script == null || script.runner() == null
                ? null
                : script.runner().variable(name);
    }
}

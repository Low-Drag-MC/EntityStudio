package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.ClientFrames;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.gametest.NavCourse;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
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
 * <b>A body following the player over the obstacle course, as the player sees it</b> (doc 50 §5.11, G3c's second
 * commit) — {@link NavCourse} built in the sky, the player walking it backwards a little faster than the body walks,
 * looking back at the body coming after them: up the stairs, the slab, the moss carpet, through the door it opens and
 * shuts behind it, up the block, down the drop, up the ladder, down the stairs and across the water. A picture at each.
 *
 * <p>Judged as this client draws it — the body's place between ticks, with what is left of a correction, every frame:
 * it never teleports (a block or more in a frame, faster than anything on the course goes), and it never stands still
 * on the screen for a second while it is still on its way. Every frame drawn faster than 15 blocks a second is logged,
 * and how far it was ever drawn back down the course: where this client's copy, between packets, carries the body on
 * in a straight line — no gravity, no input (doc 50 §5.11) — and lands a little past where it fell. The server says it
 * got there, and the door it went through is shut.
 *
 * <p>Watch it: {@code ./gradlew runClient -PldTest=es_nav_course}.
 *
 * <p>⚠️ Everything is put back in the teardown — the blocks the course stood in, the player's place, view and game
 * mode, the body and its prefab, the leader's ticker.
 */
@LDLRegisterClient(
        name = "es_nav_course",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NavCourseScenario implements UIScenario {

    private static final String COURSE = "es.navcourse.course";
    private static final String MODE = "es.navcourse.mode";
    private static final String VIEW = "es.navcourse.view";
    private static final String PREFAB = "es.navcourse.prefab";
    private static final String FOLLOWER = "es.navcourse.follower";
    private static final String LEADER = "es.navcourse.leader";
    private static final String OVER = "es.navcourse.over";
    private static final String SEEN = "es.navcourse.seen";
    private static final String FRAME = "es.navcourse.frame";
    /** Above the player's spawn: sky, whatever the world's terrain is. */
    private static final int LIFT = 30;

    private static final double LEADER_SPEED = NavCourse.LEADER_SPEED;
    private static final double HEAD_START = NavCourse.HEAD_START;
    /**
     * How long frames may go on drawing the body in the same place while it is on its way, seconds of the wall's
     * clock. ⚠️ A server stalled that long (a collection, a save) stops the body on every screen too, and reads as
     * this: twice the half second it was designed at, with the longest seen 0.07 (obstacle course review M2).
     */
    private static final double LONGEST_STILL = 1.0;
    /**
     * How far one frame may move the drawn body, blocks, at more than 30 a second, before it is a pop. Its own motion
     * draws at most about 18 a second here (a half block stepped up within a tick, at 12 falling); the pops the mover
     * drew before its correction drawing was made continuous were 44 to 170.
     */
    private static final double SNAP = 0.25;

    /** The course as built: where, and what was there before. */
    private record Built(BlockPos base, List<BlockPos> at, List<BlockState> was) {}

    /** One frame's look at the body: when, and where it was drawn. */
    private record Seen(long nanos, Vec3 at) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "navigation")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // ⚠️ First, so it is the first teardown: teardowns run in the order they were asked for, and the player put
        // back home with the leader still walking would be walked straight back to the course's end in the sky —
        // and every scenario after this one would start there (obstacle course review H1)
        s.teardownServer("stop the player walking", sc -> {
            Object leader = sc.get(LEADER);
            if (leader != null) {
                NeoForge.EVENT_BUS.unregister(leader);
                sc.state().remove(LEADER);
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.clearSubjects(s);
        s.step(
                "author a follower: a mover, an AI controller, path following, a nav mover that opens doors",
                ctx -> ctx.put(PREFAB, EsFixtures.writePrefab("NavCourseFollower", follower())));
        s.server("remember the game mode and where the player looks", sc -> {
            sc.put(MODE, sc.player().gameMode.getGameModeForPlayer());
            sc.put(VIEW, new float[] {sc.player().getYRot(), sc.player().getXRot()});
        });
        s.setGameMode(GameType.SPECTATOR);
        s.server("build the course in the sky, and stand the player a little way along it, looking back", sc -> {
            BlockPos base = sc.player().blockPosition().above(LIFT);
            List<BlockPos> at = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            NavCourse.build((x, y, z, state) -> {
                BlockPos pos = base.offset(x, y, z);
                at.add(pos);
                was.add(sc.level().getBlockState(pos));
                sc.level().setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            });
            sc.put(COURSE, new Built(base, at, was));
            lead(sc, base, HEAD_START);
        });
        s.timeoutMs(15_000).waitUntil("the client has the course", ctx -> {
            Built built = ctx.get(COURSE);
            return built != null && !ctx.mc().level.getBlockState(built.base()).isAir();
        });
        s.server("the follower at the start", sc -> {
            Built built = sc.get(COURSE);
            StudioLivingEntity follower = ESEntities.STUDIO_LIVING.get().create(sc.level());
            if (follower == null) {
                throw new IllegalStateException("no studio_living");
            }
            Vec3 start = in(built.base(), NavCourse.start());
            follower.moveTo(start.x, start.y, start.z, -90f, 0f);
            follower.setInvulnerable(true);
            follower.setSilent(true);
            sc.level().addFreshEntity(follower);
            follower.setPrefabRef(sc.<ResourceLocation>get(PREFAB));
            sc.put(FOLLOWER, follower.getId());
        });
        s.timeoutMs(30_000).waitUntilServer("it stands, with navigation built round it", sc -> {
            Entity follower = follower(sc);
            NavigationSystem system = NavigationSystem.of(sc.level());
            return follower != null
                    && follower.onGround()
                    && following(sc) != null
                    && system.isSettled()
                    && system.section(follower.getBlockX() >> 4, follower.getBlockY() >> 4, follower.getBlockZ() >> 4)
                            != null;
        });
        s.settleMs(1000).step("the course", ctx -> {}).screenshot("00_the_course");

        s.server("send it after the player, and set the player walking", sc -> {
            AIControllerComponent ai = ESEntityRuntime.find(follower(sc), AIControllerComponent.class);
            if (ai == null || !ai.moveTo(MoveRequest.toActor(sc.player())).isSuccessful()) {
                throw new IllegalStateException("the follower would not go");
            }
            Built built = sc.get(COURSE);
            ServerPlayer player = sc.player();
            PathFollowingComponent following = following(sc);
            long from = sc.level().getGameTime();
            AtomicBoolean over = new AtomicBoolean();
            Consumer<ServerTickEvent.Post> leader = event -> {
                double walked =
                        HEAD_START + LEADER_SPEED * (player.serverLevel().getGameTime() - from) * 0.05;
                lead(player, built.base(), Math.min(NavCourse.length(), walked));
                if (following.status() == PathFollowingStatus.IDLE) {
                    over.set(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, leader);
            sc.put(LEADER, leader);
            sc.put(OVER, over);
        });
        s.step("watch it — hit boxes drawn: the follower has no mesh", ctx -> {
            ctx.put(SEEN, new CopyOnWriteArrayList<Seen>());
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true);
        });
        int shot = 1;
        for (NavCourse.Station station : NavCourse.STATIONS) {
            boolean end = station == NavCourse.STATIONS.getLast();
            s.timeoutMs(40_000)
                    .waitUntil(
                            end ? "the follower at the end, its move over" : "the follower at the " + station.name(),
                            ctx -> {
                                Entity follower = clientFollower(ctx);
                                if (follower == null) {
                                    return false;
                                }
                                // where it is drawn: between ticks, and with what is left of a correction the mover
                                // spends on the
                                // drawing rather than snap to — what the renderer adds (EntityRenderDispatcherMixin).
                                // ⚠️ Once a
                                // rendered frame: a poll is not a frame, and a frame looked at twice would read as
                                // standing still
                                int frame = ESFrameDriver.frame();
                                float partial = ClientFrames.partialTicks();
                                Vec3 drawn = follower.getPosition(partial).add(MoverVisualOffset.of(follower, partial));
                                if (!Integer.valueOf(frame).equals(ctx.get(FRAME))) {
                                    ctx.put(FRAME, frame);
                                    ctx.<List<Seen>>get(SEEN).add(new Seen(System.nanoTime(), drawn));
                                }
                                Built built = ctx.get(COURSE);
                                // at the end it stops a body's width from the player's feet, wherever that is: the
                                // server says when
                                return end
                                        ? ctx.<AtomicBoolean>get(OVER).get()
                                        : drawn.x >= built.base().getX() + station.x() - 0.5;
                            })
                    .screenshot(String.format(
                            Locale.ROOT, "%02d_%s", shot++, station.name().replace(' ', '_')));
        }
        s.timeoutMs(30_000)
                .waitUntilServer("its move is over", sc -> following(sc).status() == PathFollowingStatus.IDLE);
        s.checkServer("it got there, the player's feet", sc -> {
            PathFollowingResult last = following(sc).lastResult();
            Vec3 end = in(sc.<Built>get(COURSE).base(), NavCourse.end());
            double off = follower(sc).position().distanceTo(end);
            sc.log("ended " + last + ", " + String.format(Locale.ROOT, "%.2f", off) + " blocks from the end");
            return last != null && last.isSuccess() && off < 2.0;
        });
        s.checkServer("the door it went through is shut again", sc -> {
            Built built = sc.get(COURSE);
            BlockState door = sc.level()
                    .getBlockState(built.base().offset(NavCourse.DOOR_X, NavCourse.groundTop(NavCourse.DOOR_X), 1));
            sc.log("the door: " + door);
            return door.getBlock() instanceof DoorBlock && !door.getValue(DoorBlock.OPEN);
        });
        s.check("as this client drew it: never a jump, and never still while it was on its way", ctx -> {
            List<Seen> seen = ctx.get(SEEN);
            Built built = ctx.get(COURSE);
            double fastest = 0;
            String where = "";
            int worst = -1;
            double longestStill = 0;
            long stillSince = -1;
            for (int i = 1; i < seen.size(); i++) {
                Seen was = seen.get(i - 1);
                Seen now = seen.get(i);
                double gap = (now.nanos() - was.nanos()) / 1.0E9;
                if (gap > 0.2) {
                    // a picture was taken in between: not a frame the body was drawn in
                    stillSince = -1;
                    continue;
                }
                double moved = now.at().distanceTo(was.at());
                // how fast it was drawn going: a frame a hitch made long moves it further, and is no jump
                double speed = moved / Math.max(gap, 1.0E-3);
                if (moved >= SNAP && speed > fastest) {
                    fastest = speed;
                    worst = i;
                    where = String.format(
                            Locale.ROOT,
                            "%.2f in %.3f s at %.1f along, %.1f up",
                            moved,
                            gap,
                            now.at().x - built.base().getX(),
                            now.at().y - built.base().getY());
                }
                if (moved < 1.0E-4) {
                    if (stillSince < 0) {
                        stillSince = was.nanos();
                    }
                    longestStill = Math.max(longestStill, (now.nanos() - stillSince) / 1.0E9);
                } else {
                    stillSince = -1;
                }
            }
            ctx.log(String.format(
                    Locale.ROOT,
                    "%d frames, fastest drawn %.1f blocks a second (%s), longest still" + " %.3f s",
                    seen.size(),
                    fastest,
                    where,
                    longestStill));
            // every frame drawn over 15 blocks a second, and every stretch drawn going back down the course
            for (int i = 1; i < seen.size(); i++) {
                Seen was = seen.get(i - 1);
                Seen now = seen.get(i);
                double gap = (now.nanos() - was.nanos()) / 1.0E9;
                double moved = now.at().distanceTo(was.at());
                if (gap <= 0.2 && moved > 0.1 && moved / Math.max(gap, 1.0E-3) > 15.0) {
                    ctx.log(String.format(
                            Locale.ROOT,
                            "  fast frame: %.2f in %.3f s at %.2f along, %.2f up",
                            moved,
                            gap,
                            now.at().x - built.base().getX(),
                            now.at().y - built.base().getY()));
                }
            }
            double peak = Double.NEGATIVE_INFINITY;
            double worstBack = 0;
            double worstBackAt = 0;
            for (Seen now : seen) {
                double along = now.at().x - built.base().getX();
                if (along > peak) {
                    peak = along;
                } else if (peak - along > worstBack) {
                    worstBack = peak - along;
                    worstBackAt = along;
                }
            }
            ctx.log(String.format(
                    Locale.ROOT, "  furthest drawn back down the course: %.2f, at %.2f along", worstBack, worstBackAt));
            // the frames round the fastest, to see what kind of jump it was
            for (int i = Math.max(1, worst - 8); worst > 0 && i <= Math.min(seen.size() - 1, worst + 4); i++) {
                Seen now = seen.get(i);
                ctx.log(String.format(
                        Locale.ROOT,
                        "  %+d: +%.3f s, %.3f along, %.3f up, %.3f across",
                        i - worst,
                        (now.nanos() - seen.get(i - 1).nanos()) / 1.0E9,
                        now.at().x - built.base().getX(),
                        now.at().y - built.base().getY(),
                        now.at().z - built.base().getZ()));
            }
            // ⚠️ Asserted: a pop — a quarter of a block or more in a frame, faster than anything here goes (a body
            // falling three blocks lands at about 12 a second) — and the body left standing on the screen. Before
            // the mover kept a correction's drawing continuous between ticks (MovementComponent.noteVisualDisplacement,
            // obstacle course review H1) every run here drew a handful, up to 0.6 of a block at 170 a second, at
            // whichever frames the packets landed in; after it, none. Logged, not asserted: how far it is drawn back
            // down the course, where this copy carries the body on in a straight line between packets (doc 50 §5.11)
            return seen.size() > 100 && fastest < 30.0 && longestStill < LONGEST_STILL;
        });

        s.teardownServer("take the follower and the course away, give the game mode and the view back", sc -> {
            Entity follower = follower(sc);
            if (follower != null) {
                follower.discard();
            }
            Built built = sc.get(COURSE);
            if (built != null) {
                // ⚠️ no neighbour told: a carpet or a door half whose support went first would drop as an item
                for (int i = 0; i < built.at().size(); i++) {
                    sc.level()
                            .setBlock(
                                    built.at().get(i),
                                    built.was().get(i),
                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                sc.state().remove(COURSE);
            }
            GameType mode = sc.get(MODE);
            if (mode != null) {
                sc.player().setGameMode(mode);
            }
            float[] view = sc.get(VIEW);
            if (view != null) {
                sc.player()
                        .connection
                        .teleport(
                                sc.player().getX(),
                                sc.player().getY(),
                                sc.player().getZ(),
                                view[0],
                                view[1]);
                sc.state().remove(VIEW);
            }
        });
        s.teardown("hit boxes off, and delete the follower's prefab", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
    }

    /** The player {@code distance} along the course, looking back at the follower coming after them. */
    private static void lead(ServerContext sc, BlockPos base, double distance) {
        lead(sc.player(), base, distance);
    }

    private static void lead(ServerPlayer player, BlockPos base, double distance) {
        Vec3 at = in(base, NavCourse.along(distance));
        // yaw 90 looks along -x: back down the course
        player.connection.teleport(at.x, at.y, at.z, 90f, 25f);
    }

    private static Vec3 in(BlockPos base, Vec3 inCourse) {
        return new Vec3(base.getX() + inCourse.x, base.getY() + inCourse.y, base.getZ() + inCourse.z);
    }

    private static ESObject follower() {
        ESObject root = new ESObject("NavCourseFollower");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new AIControllerComponent());
        root.addComponent(new PathFollowingComponent());
        NavMoverComponent navMover = new NavMoverComponent();
        navMover.setCapability(NavCapabilities.OPEN_DOORS, true);
        root.addComponent(navMover);
        return root;
    }

    @Nullable
    private static Entity follower(ServerContext sc) {
        Integer id = sc.get(FOLLOWER);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static PathFollowingComponent following(ServerContext sc) {
        Entity follower = follower(sc);
        return follower == null ? null : ESEntityRuntime.find(follower, PathFollowingComponent.class);
    }

    @Nullable
    private static Entity clientFollower(TestContext ctx) {
        Integer id = ctx.get(FOLLOWER);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }
}

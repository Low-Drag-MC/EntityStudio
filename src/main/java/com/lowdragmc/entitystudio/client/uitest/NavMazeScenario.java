package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.NavDebugToggle;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebug;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugPayloads;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugView;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.gametest.NavMaze;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A walker through a maze, a step at a time</b> (doc 50 §5.7) — the user: 「我希望看到一个uitest能一步一步演示效果」.
 * Watched from straight above a maze on rising and falling ground (the floor's colour is its height: black, blue,
 * green, brown), F3+R on, each step held still for its picture:
 * <ol>
 *   <li>the maze; then its navigation cells ({@code /es nav show});</li>
 *   <li>sent to the far corner: the path it found and every node the search went through;</li>
 *   <li>on its way;</li>
 *   <li>a wall built across its way ahead: the new path, and the search that found it;</li>
 *   <li>a wall beside its way knocked through: the shorter path it takes;</li>
 *   <li>there.</li>
 * </ol>
 * Each held step is a paused move ({@code pauseMove}), so its path stays drawn while the picture is taken; and each
 * is checked: a path found, the new one clear of the wall, the shortcut taken, the goal reached.
 *
 * <p>Watch it: {@code ./gradlew runClient -PldTest=es_nav_maze}.
 *
 * <p>⚠️ Everything is put back in the teardown — the blocks the maze stood in, the player's place, view and game mode,
 * the walker and its prefab, the view.
 */
@LDLRegisterClient(
        name = "es_nav_maze",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NavMazeScenario implements UIScenario {

    private static final String MAZE = "es.navmaze.maze";
    private static final String MODE = "es.navmaze.mode";
    private static final String VIEW = "es.navmaze.view";
    private static final String PREFAB = "es.navmaze.prefab";
    private static final String WALKER = "es.navmaze.walker";
    private static final String GOAL = "es.navmaze.goal";
    private static final String MARK = "es.navmaze.mark";
    private static final String SET_OFF = "es.navmaze.set_off";
    private static final String WALL = "es.navmaze.wall";
    private static final String SHORTCUT = "es.navmaze.shortcut";
    private static final String FOV = "es.navmaze.fov";
    private static final String SEEN = "es.navmaze.seen";
    private static final int ROOMS = 13;
    /** Above the player's spawn: sky, whatever the world's terrain is. */
    private static final int LIFT = 30;
    /**
     * How high over the maze's floor the player hangs, and how narrow the view — high and narrow, nearly straight down
     * everywhere, so the walls hide little of the corridors; and within the 64 blocks the paths are sent for.
     */
    private static final int CAMERA = 52;

    private static final int VIEW_ANGLE = 45;
    /** How long each held step is held, for the eye. */
    private static final int HOLD_MS = 1500;

    /** The maze as built: where, from what, and what was there before. */
    private record Built(NavMaze maze, BlockPos base, List<BlockPos> at, List<BlockState> was) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "navigation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.clearSubjects(s);
        s.step(
                "author a walker: a mover, an AI controller, path following and a nav mover",
                ctx -> ctx.put(PREFAB, EsFixtures.writePrefab("NavMazeWalker", walker())));
        s.server("remember the game mode and where the player looks", sc -> {
            sc.put(MODE, sc.player().gameMode.getGameModeForPlayer());
            sc.put(VIEW, new float[] {sc.player().getYRot(), sc.player().getXRot()});
        });
        s.step("narrow the view", ctx -> {
            ctx.put(FOV, ctx.mc().options.fov().get());
            ctx.mc().options.fov().set(VIEW_ANGLE);
        });
        s.setGameMode(GameType.SPECTATOR);
        s.server("build a maze on rising and falling ground in the sky, and hang the player over it", sc -> {
            NavMaze maze = NavMaze.generate(ROOMS, 2, 0x5EED_0A1EL, 0.4, true);
            BlockPos base = sc.player().blockPosition().above(LIFT);
            List<BlockPos> at = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            for (int x = 0; x < maze.size; x++) {
                for (int z = 0; z < maze.size; z++) {
                    for (int y = -1; y <= NavMaze.WALL_HEIGHT; y++) {
                        BlockPos pos = base.offset(x, y, z);
                        at.add(pos);
                        was.add(sc.level().getBlockState(pos));
                    }
                    sc.level().setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            maze.build((x, y, z, state) -> sc.level().setBlock(base.offset(x, y, z), state, 2));
            sc.put(MAZE, new Built(maze, base, at, was));
            double middle = maze.size / 2.0;
            sc.player().connection.teleport(base.getX() + middle, base.getY() + CAMERA, base.getZ() + middle, 0f, 90f);
            sc.log(maze.describe());
        });
        s.timeoutMs(15_000).waitUntil("the client has the maze", ctx -> {
            Built built = ctx.get(MAZE);
            return built != null && !ctx.mc().level.getBlockState(built.base()).isAir();
        });
        s.server("a walker in the middle room", sc -> {
            Built built = sc.get(MAZE);
            int[] room = built.maze().room(ROOMS / 2, ROOMS / 2);
            StudioLivingEntity walker = ESEntities.STUDIO_LIVING.get().create(sc.level());
            if (walker == null) {
                throw new IllegalStateException("no studio_living");
            }
            // a block over its floor, to fall onto whatever lies on it — never inside a carpet or snow
            BlockPos at =
                    built.base().offset(room[0], (int) Math.floor(built.maze().stand(room[0], room[1])) + 1, room[1]);
            walker.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            walker.setInvulnerable(true);
            walker.setSilent(true);
            sc.level().addFreshEntity(walker);
            walker.setPrefabRef(sc.<ResourceLocation>get(PREFAB));
            sc.put(WALKER, walker.getId());
        });
        s.timeoutMs(30_000).waitUntilServer("it stands, with navigation built round it", sc -> {
            Entity walker = walker(sc);
            NavigationSystem system = NavigationSystem.of(sc.level());
            return walker != null
                    && walker.onGround()
                    && following(sc) != null
                    && system.isSettled()
                    && system.section(walker.getBlockX() >> 4, walker.getBlockY() >> 4, walker.getBlockZ() >> 4)
                            != null;
        });
        s.settleMs(HOLD_MS).step("the maze", ctx -> {}).screenshot("00_the_maze");

        // ---- the cells ----
        EsUiTest.esCommand(s, "nav show 40");
        s.timeoutMs(20_000)
                .waitUntil("its cells have arrived", ctx -> NavDebugView.showingCells() > 0 && countCells() > 400)
                .settleMs(HOLD_MS)
                .step("the navigation cells", ctx -> ctx.log(countCells() + " cells drawn"))
                .screenshot("01_its_cells");
        EsUiTest.esCommand(s, "nav hide");
        // ⚠️ and the client told so: F3+R goes on from what the client thinks is showing, and from the cells it
        // would go to paths and cells, which would stay on through every picture after (maze review T11)
        s.timeoutMs(10_000)
                .waitUntil("and they are gone", ctx -> NavDebugView.isEmpty() && NavDebugView.showingCells() == 0);

        // ---- sent to the far corner ----
        s.step(
                "press F3+R: the paths and the searches",
                ctx -> ctx.log("said: " + NavDebugToggle.cycle().getString()));
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the walker keeps what its searches go through",
                        sc -> NavDebug.isViewingPaths(sc.player())
                                && following(sc).isRecordingSearches());
        rememberTheSearch(s);
        s.server("send it to the far corner", sc -> {
            Built built = sc.get(MAZE);
            int[] goal = built.maze().room(0, 0);
            sc.put(GOAL, goal);
            AIControllerComponent ai = ESEntityRuntime.find(walker(sc), AIControllerComponent.class);
            if (ai == null || !ai.moveToLocation(goalAt(built, goal)).isSuccessful()) {
                throw new IllegalStateException("the walker would not go");
            }
            sc.put(SET_OFF, walker(sc).position());
        });
        holdOnItsNewPath(s, "its path found");
        s.check("the path it found, and the search behind it", ctx -> {
                    NavDebugView.Body body = body(ctx);
                    ctx.log(body.status() + " · " + NavDebugView.traceSummary());
                    return body.path().onSearchedPath()
                            && NavDebugView.traceSummary().startsWith("search Success");
                })
                .screenshot("02_its_path_and_its_search");

        // ---- on its way ----
        resume(s);
        s.timeoutMs(20_000).waitUntilServer("a third of the way on", sc -> {
            Vec3 from = sc.get(SET_OFF);
            return walker(sc).position().distanceTo(from) > 8.0;
        });
        s.server("hold it there", sc -> following(sc).pauseMove(PathFollower.ANY_REQUEST));
        // ⚠️ waited for, not slept on: the paths are sent four ticks apart, and this server is slow at times
        s.timeoutMs(10_000)
                .waitUntil(
                        "the client has it paused",
                        ctx -> body(ctx) != null && body(ctx).path().status() == PathFollowingStatus.PAUSED.ordinal())
                .settleMs(HOLD_MS)
                .step("on its way", ctx -> ctx.log(body(ctx).status()))
                .screenshot("03_on_its_way");

        // ---- a wall across its way ----
        rememberTheSearch(s);
        s.server("build a wall across its way ahead", sc -> {
            Built built = sc.get(MAZE);
            int[][] wall = passageAhead(sc, built);
            if (wall == null) {
                throw new IllegalStateException("no passage ahead with a way round it");
            }
            Entity walker = walker(sc);
            sc.log(String.format(
                    Locale.ROOT,
                    "a wall %.1f blocks on along its way",
                    NavMaze.enters(
                            following(sc).path(),
                            following(sc).currentSegmentEnd(),
                            built.base().getX(),
                            built.base().getZ(),
                            walker.getX(),
                            walker.getZ(),
                            wall)));
            for (int[] column : wall) {
                for (int y = 0; y <= NavMaze.WALL_HEIGHT; y++) {
                    sc.level()
                            .setBlockAndUpdate(
                                    built.base().offset(column[0], y, column[1]),
                                    Blocks.STONE_BRICKS.defaultBlockState());
                }
                built.maze().close(column[0], column[1]);
            }
            sc.put(WALL, wall);
            sc.put(MARK, following(sc).path());
            following(sc).resumeMove(PathFollower.ANY_REQUEST);
        });
        holdOnItsNewPath(s, "a new path round the wall");
        s.checkServer("the new way does not go through the wall", sc -> {
                    Built built = sc.get(MAZE);
                    NavPath path = following(sc).path();
                    sc.log("the new path: " + String.format(Locale.ROOT, "%.0f blocks", path.length()));
                    return !crosses(built, path, sc.get(WALL));
                })
                .screenshot("04_a_wall_and_a_new_way");

        // ---- a shortcut ----
        rememberTheSearch(s);
        s.server("knock a wall beside its way through", sc -> {
            Built built = sc.get(MAZE);
            int[][] shortcut = shortcut(sc, built);
            if (shortcut == null) {
                throw new IllegalStateException("no wall beside its way saves enough to show");
            }
            sc.put(SHORTCUT, shortcut);
            for (int[] column : shortcut) {
                int[] beside = besideOpen(built.maze(), column);
                built.maze().openLike(column[0], column[1], beside[0], beside[1]);
                int h = built.maze().heightAt(column[0], column[1]);
                for (int y = 0; y <= NavMaze.WALL_HEIGHT; y++) {
                    sc.level()
                            .setBlockAndUpdate(
                                    built.base().offset(column[0], y, column[1]),
                                    y <= h
                                            ? built.maze().floorAt(column[0], column[1])
                                            : Blocks.AIR.defaultBlockState());
                }
            }
            sc.log("knocked through at " + shortcut[0][0] + ", " + shortcut[0][1]);
            sc.put(MARK, following(sc).path());
            following(sc).resumeMove(PathFollower.ANY_REQUEST);
        });
        holdOnItsNewPath(s, "the shorter way");
        s.checkServer(
                        "it takes the shortcut",
                        sc -> crosses(sc.get(MAZE), following(sc).path(), sc.get(SHORTCUT)))
                .screenshot("05_a_shortcut_taken");

        // ---- there ----
        resume(s);
        s.timeoutMs(60_000).waitUntilServer("there", sc -> following(sc).status() == PathFollowingStatus.IDLE);
        s.checkServer("it got there", sc -> {
            PathFollowingResult last = following(sc).lastResult();
            Built built = sc.get(MAZE);
            Vec3 goal = goalAt(built, sc.get(GOAL));
            double off = Math.hypot(walker(sc).getX() - goal.x, walker(sc).getZ() - goal.z);
            sc.log("ended " + last + ", " + String.format(Locale.ROOT, "%.2f", off) + " blocks from the goal");
            return last != null && last.isSuccess() && off < 0.6;
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "the client has it there",
                        ctx -> body(ctx) != null && body(ctx).path().status() == PathFollowingStatus.IDLE.ordinal())
                .settleMs(HOLD_MS)
                .step(
                        "there",
                        ctx -> ctx.log(body(ctx).status() + " · "
                                + body(ctx).last(ctx.mc().level.getGameTime())))
                .screenshot("06_there");

        s.teardownServer("hide, take the walker and the maze away, give the game mode and the view back", sc -> {
            NavDebug.hide(sc.player());
            Entity walker = walker(sc);
            if (walker != null) {
                walker.discard();
            }
            Built built = sc.get(MAZE);
            if (built != null) {
                // ⚠️ no neighbour told: a carpet whose floor went first would be knocked off, and its item fall
                // thirty blocks into the next scenario's pictures (maze review T3)
                for (int i = 0; i < built.at().size(); i++) {
                    sc.level()
                            .setBlock(
                                    built.at().get(i),
                                    built.was().get(i),
                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                sc.state().remove(MAZE);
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
        s.teardown("forget anything drawn, give the view its width back, and delete the walker's prefab", ctx -> {
            NavDebugView.reset();
            Integer fov = ctx.get(FOV);
            if (fov != null) {
                ctx.mc().options.fov().set(fov);
            }
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
    }

    /** Remembers the search on show, so that the hold after waits for the next one — not this one again. */
    private static void rememberTheSearch(ScenarioBuilder s) {
        s.step("remember the search on show", ctx -> ctx.put(SEEN, new Object[] {NavDebugView.trace()}));
    }

    /**
     * Waits for a path of its own other than {@link #MARK}'s, then pauses it there and holds it for its picture —
     * once the client has the search that found it, not the one {@link #rememberTheSearch} saw before (maze review
     * T11: the same body's earlier search passed for it).
     */
    private static void holdOnItsNewPath(ScenarioBuilder s, String what) {
        s.timeoutMs(15_000).waitUntilServer(what, sc -> {
            PathFollowingComponent following = following(sc);
            NavPath path = following.path();
            Object before = sc.get(MARK);
            return following.status() == PathFollowingStatus.MOVING
                    && following.isFollowingOwnPath()
                    && path != null
                    && path != before;
        });
        s.server("hold it there", sc -> {
            sc.put(MARK, following(sc).path());
            following(sc).pauseMove(PathFollower.ANY_REQUEST);
        });
        s.timeoutMs(10_000)
                .waitUntil("the client has it, paused, and its new search", ctx -> {
                    NavDebugView.Body body = body(ctx);
                    NavDebugPayloads.Trace trace = NavDebugView.trace();
                    Object[] seen = ctx.get(SEEN);
                    return body != null
                            && body.path().status() == PathFollowingStatus.PAUSED.ordinal()
                            && trace != null
                            && trace != seen[0]
                            && trace.entityId() == body.path().entityId();
                })
                .settleMs(HOLD_MS)
                .step("held: " + what, ctx -> ctx.log(body(ctx).status() + " · " + NavDebugView.traceSummary()));
    }

    private static void resume(ScenarioBuilder s) {
        s.server("let it walk on", sc -> following(sc).resumeMove(PathFollower.ANY_REQUEST));
    }

    // ---- the maze, from the server's side ----

    private static Vec3 goalAt(Built built, int[] goal) {
        return new Vec3(
                built.base().getX() + goal[0] + 0.5,
                built.base().getY() + built.maze().stand(goal[0], goal[1]),
                built.base().getZ() + goal[1] + 0.5);
    }

    private static int[] column(ServerContext sc, Built built) {
        Entity walker = walker(sc);
        return new int[] {
            walker.getBlockX() - built.base().getX(),
            walker.getBlockZ() - built.base().getZ()
        };
    }

    /** A passage the path it is on comes into four or more blocks on from it, whose shutting leaves a way round it. */
    @Nullable
    private static int[][] passageAhead(ServerContext sc, Built built) {
        PathFollowingComponent following = following(sc);
        Entity walker = walker(sc);
        return built.maze()
                .passageOnPath(
                        following.path(),
                        following.currentSegmentEnd(),
                        built.base().getX(),
                        built.base().getZ(),
                        walker.getX(),
                        walker.getZ(),
                        4.0,
                        column(sc, built),
                        sc.get(GOAL));
    }

    /** A shut gap six or more columns off that, opened, saves six blocks or more — in ground its path runs over. */
    @Nullable
    private static int[][] shortcut(ServerContext sc, Built built) {
        int[] at = column(sc, built);
        int[] goal = sc.get(GOAL);
        int now = built.maze().distance(at[0], at[1], goal[0], goal[1]);
        NavPath path = following(sc).path();
        int[][] best = null;
        int bestSaved = 5;
        for (int[][] passage : built.maze().shutPassages()) {
            if (Math.max(Math.abs(passage[0][0] - at[0]), Math.abs(passage[0][1] - at[1])) < 6) {
                continue;
            }
            int[] beside = besideOpen(built.maze(), passage[0]);
            long key = NavSection.key(
                    (built.base().getX() + passage[0][0]) >> 4,
                    (built.base().getY() + (int) built.maze().stand(beside[0], beside[1])) >> 4,
                    (built.base().getZ() + passage[0][1]) >> 4);
            boolean onPath = false;
            for (int i = 0; path != null && i < path.sectionCount(); i++) {
                onPath |= path.sectionKey(i) == key;
            }
            if (!onPath) {
                continue;
            }
            NavMaze with = built.maze().copy();
            for (int[] column : passage) {
                int[] next = besideOpen(with, column);
                with.openLike(column[0], column[1], next[0], next[1]);
            }
            int after = with.distance(at[0], at[1], goal[0], goal[1]);
            if (after > 0 && now - after > bestSaved) {
                bestSaved = now - after;
                best = passage;
            }
        }
        return best;
    }

    private static int[] besideOpen(NavMaze maze, int[] column) {
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : around) {
            if (maze.isOpen(column[0] + d[0], column[1] + d[1])) {
                return new int[] {column[0] + d[0], column[1] + d[1]};
            }
        }
        return column;
    }

    private static boolean crosses(Built built, NavPath path, int[][] columns) {
        return NavMaze.crosses(path, built.base().getX(), built.base().getZ(), columns);
    }

    // ---- the walker ----

    private static ESObject walker() {
        ESObject root = new ESObject("NavMazeWalker");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new AIControllerComponent());
        root.addComponent(new PathFollowingComponent());
        root.addComponent(new NavMoverComponent());
        return root;
    }

    @Nullable
    private static Entity walker(ServerContext sc) {
        Integer id = sc.get(WALKER);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static PathFollowingComponent following(ServerContext sc) {
        Entity walker = walker(sc);
        return walker == null ? null : ESEntityRuntime.find(walker, PathFollowingComponent.class);
    }

    @Nullable
    private static NavDebugView.Body body(com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
        Integer id = ctx.get(WALKER);
        return id == null ? null : NavDebugView.body(id);
    }

    private static int countCells() {
        int count = 0;
        for (var section : NavDebugView.sections()) {
            count += section.getValue().length;
        }
        return count;
    }
}

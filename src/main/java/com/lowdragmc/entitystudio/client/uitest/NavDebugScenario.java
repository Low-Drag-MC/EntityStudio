package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.NavDebugToggle;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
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
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>F3+R shows the navigation: each press the next setting, said in the chat</b> (doc 50 §5.6) — the paths being
 * followed and the search of the body looked at; those and the cells; those with the cells coloured by their region
 * (§5.12); nothing — going on from what is shown, cells or regions a command put up included.
 *
 * <p>{@code PathFollowingGameTest} proves what a body's reading and its search hold; this proves they reach the
 * client and the frame. A walker on a black platform in the sky is sent round a stone wall and paused part way —
 * paused, so its path stays and the frames hold still — under a player hanging above, looking straight down. Over
 * black, what the view draws is the only light on the platform: lit pixels count everything it draws, near-white
 * ones the walked lines, the points and the words, green ones the cells — each where the platform was black before
 * the first press.
 *
 * <p>⚠️ The platform, the player's place, view and game mode, the walker and its prefab and the view are all put back
 * in the teardown — a viewer is an invoker, and one left behind would have sections built round wherever the next
 * scenario puts the player.
 */
@LDLRegisterClient(
        name = "es_nav_debug",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NavDebugScenario implements UIScenario {

    private static final String PLATFORM = "es.navdebug.platform";
    private static final String MODE = "es.navdebug.mode";
    private static final String VIEW = "es.navdebug.view";
    private static final String PREFAB = "es.navdebug.prefab";
    private static final String WALKER = "es.navdebug.walker";
    private static final String SET_OFF = "es.navdebug.set_off";
    private static final String SAID = "es.navdebug.said";
    private static final String BASELINE = "es.navdebug.baseline";
    private static final String WITH_PATHS = "es.navdebug.with_paths";
    private static final int SIZE = 17;
    private static final int HALF = SIZE / 2;
    /** Above the player's spawn: sky, whatever the world's terrain is. */
    private static final int LIFT = 40;
    /** How high over the platform the player hangs. */
    private static final int CAMERA = 12;
    /** The wall runs across the platform from one edge to {@code WALL_END}, leaving a way round at the other. */
    private static final int WALL_END = 3;
    /** How far the cells are shown by the command at the end. */
    private static final int COMMAND_RADIUS = 24;

    private record Platform(BlockPos centre, List<BlockPos> at, List<BlockState> was) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "navigation")
                .guiScale(2)
                .scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.clearSubjects(s);
        s.step(
                "author a walker: a mover, an AI controller, path following and a nav mover",
                ctx -> ctx.put(PREFAB, EsFixtures.writePrefab("NavDebugWalker", walker())));
        s.server("remember the game mode and where the player looks", sc -> {
            sc.put(MODE, sc.player().gameMode.getGameModeForPlayer());
            sc.put(VIEW, new float[] {sc.player().getYRot(), sc.player().getXRot()});
        });
        s.setGameMode(GameType.SPECTATOR);
        s.server("build a black platform in the sky with a stone wall across it, and hang the player over it", sc -> {
            var player = sc.player();
            BlockPos above = player.blockPosition().above(LIFT);
            // ⚠️ the platform across the border of two sections inside one cell of level 2, both ways — 16 into a cell
            // of
            // 32 — so that level has the floor of four sections in one cell to join (review H3)
            BlockPos centre = new BlockPos(
                    Math.floorDiv(above.getX(), 32) * 32 + 16, above.getY(), Math.floorDiv(above.getZ(), 32) * 32 + 16);
            List<BlockPos> at = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            for (int dx = -HALF; dx <= HALF; dx++) {
                for (int dz = -HALF; dz <= HALF; dz++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        BlockPos pos = centre.offset(dx, dy, dz);
                        at.add(pos);
                        was.add(sc.level().getBlockState(pos));
                        BlockState state = dy == 0
                                ? Blocks.BLACK_CONCRETE.defaultBlockState()
                                : dx == 0 && dz <= WALL_END
                                        ? Blocks.STONE.defaultBlockState()
                                        : Blocks.AIR.defaultBlockState();
                        sc.level().setBlockAndUpdate(pos, state);
                    }
                }
            }
            sc.put(PLATFORM, new Platform(centre, at, was));
            player.connection.teleport(centre.getX() + 0.5, centre.getY() + CAMERA, centre.getZ() + 0.5, 0f, 90f);
        });
        s.timeoutMs(10_000).waitUntil("the client has the platform", ctx -> {
            Platform platform = ctx.get(PLATFORM);
            return platform != null
                    && ctx.mc()
                            .level
                            .getBlockState(platform.centre().offset(HALF, 0, HALF))
                            .is(Blocks.BLACK_CONCRETE)
                    && ctx.mc().level.getBlockState(platform.centre().above()).is(Blocks.STONE);
        });
        s.server("a walker in one corner, behind the wall", sc -> {
            Platform platform = sc.get(PLATFORM);
            StudioLivingEntity walker = ESEntities.STUDIO_LIVING.get().create(sc.level());
            if (walker == null) {
                throw new IllegalStateException("no studio_living");
            }
            BlockPos corner = platform.centre().offset(-6, 1, -6);
            walker.moveTo(corner.getX() + 0.5, corner.getY(), corner.getZ() + 0.5, 0f, 0f);
            walker.setInvulnerable(true);
            walker.setSilent(true);
            sc.level().addFreshEntity(walker);
            // after it is in the world: the prefab is a mount, a synced attachment
            walker.setPrefabRef(sc.<ResourceLocation>get(PREFAB));
            sc.put(WALKER, walker.getId());
        });
        s.timeoutMs(30_000).waitUntilServer("it stands, with navigation built round it", sc -> {
            Entity walker = walker(sc);
            PathFollowingComponent following = following(sc);
            NavigationSystem system = NavigationSystem.of(sc.level());
            return walker != null
                    && walker.onGround()
                    && following != null
                    && system.isSettled()
                    && system.section(walker.getBlockX() >> 4, walker.getBlockY() >> 4, walker.getBlockZ() >> 4)
                            != null;
        });
        s.settleMs(800)
                .step("photograph the platform with nothing drawn on it", ctx -> {
                    boolean[] inside = inside(
                            EsUiTest.screenSnapshot(), ctx.mc().getWindow().getWidth());
                    ctx.put(BASELINE, inside);
                    int count = 0;
                    for (boolean each : inside) {
                        count += each ? 1 : 0;
                    }
                    ctx.log("black concrete, its edges left out: " + count + " of " + inside.length);
                })
                .screenshot("00_nothing_drawn");

        // ---- the first press: the paths and the search ----
        press(s, "Navigation: paths and searches shown");
        s.check("and it asked for them", ctx -> NavDebugView.showingPaths() && NavDebugView.showingCells() == 0);
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the server shows them, and the walker keeps what its searches go through",
                        sc -> NavDebug.isViewingPaths(sc.player())
                                && following(sc) != null
                                && following(sc).isRecordingSearches());
        s.server("send the walker round the wall to the far corner", sc -> {
            Platform platform = sc.get(PLATFORM);
            BlockPos far = platform.centre().offset(6, 1, -6);
            AIControllerComponent ai = ESEntityRuntime.find(walker(sc), AIControllerComponent.class);
            if (ai == null
                    || !ai.moveToLocation(new Vec3(far.getX() + 0.5, far.getY(), far.getZ() + 0.5))
                            .isSuccessful()) {
                throw new IllegalStateException("the walker would not go");
            }
            sc.put(SET_OFF, walker(sc).position());
        });
        s.timeoutMs(15_000).waitUntilServer("it is three blocks on its way", sc -> {
            PathFollowingComponent following = following(sc);
            Vec3 from = sc.get(SET_OFF);
            return following != null
                    && following.status() == PathFollowingStatus.MOVING
                    && walker(sc).position().distanceTo(from) > 3.0;
        });
        s.server("pause it there, its path kept", sc -> {
            if (!following(sc).pauseMove(PathFollower.ANY_REQUEST)) {
                throw new IllegalStateException("the walker would not pause");
            }
        });
        s.timeoutMs(10_000)
                .waitUntil("the client has its path, paused, and the search behind it", ctx -> {
                    NavDebugView.Body body = body(ctx);
                    NavDebugPayloads.Trace trace = NavDebugView.trace();
                    return body != null
                            && body.path().status() == PathFollowingStatus.PAUSED.ordinal()
                            && body.path().points().length >= 9
                            && trace != null
                            && trace.entityId() == body.path().entityId()
                            && trace.x().length > 20;
                })
                .check("as the walker's own path, round the wall's end, with where it aims and its goal", ctx -> {
                    NavDebugPayloads.BodyPath body = body(ctx).path();
                    Platform platform = ctx.get(PLATFORM);
                    double[] points = body.points();
                    double furthest = Double.NEGATIVE_INFINITY;
                    for (int i = 2; i < points.length; i += 3) {
                        furthest = Math.max(furthest, points[i]);
                    }
                    ctx.log(body(ctx).status() + "; the path reaches z " + furthest);
                    return body.ownPath()
                            && body.onSearchedPath()
                            && body.aim().length == 3
                            && body.goal().length == 3
                            && body.reach() > 0f
                            && furthest > platform.centre().getZ() + WALL_END
                            && body(ctx).status().startsWith("Paused (1..2/");
                })
                .check("and its search went wider than its path, and found it", ctx -> {
                    NavDebugPayloads.Trace trace = NavDebugView.trace();
                    ctx.log(NavDebugView.traceSummary());
                    return trace.expanded() > body(ctx).path().pathSize()
                            && trace.reached() == trace.x().length
                            && NavDebugView.traceSummary().startsWith("search Success");
                });
        s.settleMs(500)
                .step("let it draw", ctx -> ctx.put(WITH_PATHS, pixels(ctx.get(BASELINE))))
                .check("the search's squares, the path, its points and the label are on the platform", ctx -> {
                    int[] now = ctx.get(WITH_PATHS);
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("with the paths: " + now[0] + " lit, " + now[1] + " near white, " + now[2] + " green, of "
                            + total);
                    // ⚠️ apart: the squares light up far more than the lines and the words, so a frame without the
                    // lines would still be lit enough. Near white is only the walked lines, the points and the label.
                    return now[0] > total / 200 && now[1] > total / 4000;
                })
                .screenshot("01_paths_and_search");

        // ---- the second press: and the cells ----
        press(s, "Navigation: paths, searches and cells shown");
        s.timeoutMs(20_000)
                .waitUntil(
                        "the platform's cells have arrived",
                        ctx -> platformCells(ctx) >= SIZE * SIZE - (HALF + WALL_END + 1))
                .settleMs(500)
                .step("let them draw", ctx -> {})
                .check("the cells are on screen under the path, which stays", ctx -> {
                    int[] now = pixels(ctx.get(BASELINE));
                    int[] paths = ctx.get(WITH_PATHS);
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("with the cells: " + now[2] + " green (" + paths[2] + " with the paths alone), " + now[1]
                            + " near white (" + paths[1] + ")");
                    return now[2] - paths[2] > total / 10
                            && now[1] > paths[1] / 2
                            && NavDebugView.trace() != null
                            && body(ctx) != null
                            && NavDebugView.showingCells() == NavDebug.DEFAULT_RADIUS;
                })
                .screenshot("02_with_cells");

        // ---- the third press: the cells by region ----
        press(s, "Navigation: paths, searches and regions shown");
        s.timeoutMs(20_000)
                .waitUntil(
                        "the platform's sections have come again, each cell's region with them",
                        ctx -> NavDebugView.showingRegions() == 1 && platformRegions(ctx) >= 2)
                .settleMs(500)
                .step("let them draw", ctx -> {})
                .check("the same cells, in the regions' colours — none of them ground's green", ctx -> {
                    int[] now = pixels(ctx.get(BASELINE));
                    int[] paths = ctx.get(WITH_PATHS);
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("by region: " + platformRegions(ctx) + " regions on the platform and its wall; " + now[0]
                            + " lit (" + paths[0] + " with the paths alone), " + now[2] + " green (" + paths[2] + ")");
                    return now[0] - paths[0] > total / 10
                            && now[2] - paths[2] < total / 100
                            && NavDebugView.showingCells() == NavDebug.DEFAULT_RADIUS
                            && body(ctx) != null;
                })
                .screenshot("03_with_regions");

        // ---- the fourth press: nothing ----
        // ⚠️ not "forgotten at once" here: a reading the server sent before it heard the press may still be on its way
        press(s, "Navigation: hidden");
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the server stopped, and the walker keeps nothing of its searches",
                        sc -> !NavDebug.isViewing(sc.player())
                                && following(sc) != null
                                && !following(sc).isRecordingSearches()
                                && following(sc).lastSearch() == null);
        s.settleMs(500)
                .step("let a frame pass", ctx -> {})
                .check("and nothing is drawn any more", ctx -> {
                    int[] now = pixels(ctx.get(BASELINE));
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("hidden: " + now[0] + " lit, " + now[1] + " near white, " + now[2] + " green");
                    return NavDebugView.isEmpty()
                            && !NavDebugView.showingPaths()
                            && now[0] <= total / 5000
                            && now[2] <= total / 5000;
                })
                .screenshot("04_hidden");

        // ---- a command's cells, and F3+R on top of them ----
        EsUiTest.esCommand(s, "nav show " + COMMAND_RADIUS);
        s.timeoutMs(10_000)
                .waitUntil(
                        "the server says the cells are shown, and no paths",
                        ctx -> NavDebugView.showingCells() == COMMAND_RADIUS && !NavDebugView.showingPaths());
        press(s, "Navigation: paths, searches and cells shown");
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the paths go on top, the command's cells kept", sc -> NavDebug.isViewingPaths(sc.player()))
                .check(
                        "as the server says too",
                        ctx -> NavDebugView.showingPaths()
                                && NavDebugView.showingCells() == COMMAND_RADIUS
                                && NavDebugView.showingRegions() == 0);
        press(s, "Navigation: paths, searches and regions shown");
        s.timeoutMs(10_000)
                .waitUntilServer("the command's cells, by region now", sc -> NavDebug.viewingRegions(sc.player()) == 1)
                .check(
                        "as the server says too",
                        ctx -> NavDebugView.showingRegions() == 1 && NavDebugView.showingCells() == COMMAND_RADIUS);
        press(s, "Navigation: hidden");
        s.timeoutMs(10_000).waitUntilServer("and all of it goes", sc -> !NavDebug.isViewing(sc.player()));

        // ---- a command's regions, and F3+R on top of them ----
        EsUiTest.esCommand(s, "nav show " + COMMAND_RADIUS + " regions");
        s.timeoutMs(10_000)
                .waitUntil(
                        "the server says the cells are shown by region, and no paths",
                        ctx -> NavDebugView.showingRegions() == 1
                                && NavDebugView.showingCells() == COMMAND_RADIUS
                                && !NavDebugView.showingPaths()
                                && platformRegions(ctx) >= 2);
        press(s, "Navigation: paths, searches and regions shown");
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the paths go on top, the regions kept",
                        sc -> NavDebug.isViewingPaths(sc.player()) && NavDebug.viewingRegions(sc.player()) == 1);
        press(s, "Navigation: hidden");
        s.timeoutMs(10_000).waitUntilServer("and all of it goes again", sc -> !NavDebug.isViewing(sc.player()));

        // ---- a coarser level: the platform's floor one group in each cell of 32 over it (doc 50 §5.12) ----
        EsUiTest.esCommand(s, "nav show " + COMMAND_RADIUS + " regions 2");
        // ⚠️ waited for whole: the sections come 32 a message, and with their groups only once the cell over them is
        // made —
        // checked on fewer than the four, the floor of one section in one cell would be one group whatever level 2 did
        s.timeoutMs(20_000)
                .waitUntil(
                        "the platform's four sections have come by the groups of level 2, in one cell of it",
                        ctx -> NavDebugView.showingRegions() == 2 && floorSectionsInACell(ctx) == 4)
                .check(
                        "every floor cell of the platform under that cell of level 2 is in one group there — four sections'"
                                + " regions joined",
                        ctx -> {
                            ctx.log("level 2: " + floorGroups(ctx, 2)
                                    + " cells of 32 over the platform's floor, the floor of "
                                    + floorSectionsInACell(ctx) + " sections in one");
                            return floorGroupsSplit(ctx) == 0;
                        })
                .settleMs(500)
                .step("let them draw", ctx -> {})
                .screenshot("05_level_2");
        // and F3+R on top keeps the level the command chose
        press(s, "Navigation: paths, searches and regions shown");
        s.timeoutMs(10_000)
                .waitUntilServer(
                        "the paths go on top, level 2 kept",
                        sc -> NavDebug.isViewingPaths(sc.player()) && NavDebug.viewingRegions(sc.player()) == 2);
        press(s, "Navigation: hidden");
        s.timeoutMs(10_000).waitUntilServer("and all of it goes a third time", sc -> !NavDebug.isViewing(sc.player()));

        // ---- the air: where a body that flies meets what it cannot be in, by the pieces (doc 59 §10.3) ----
        EsUiTest.esCommand(s, "nav show " + COMMAND_RADIUS + " air");
        s.timeoutMs(20_000)
                .waitUntil(
                        "the air over the platform's floor has come, each block its piece",
                        ctx -> NavDebugView.showingRegions() == 1 && airOverTheFloor(ctx) >= 2 * HALF + 1)
                .check(
                        "the air's squares, not the ground's: a block of room each, in one piece over the open floor",
                        ctx -> {
                            ctx.log("air over the floor: " + airOverTheFloor(ctx) + " blocks");
                            return airOverTheFloor(ctx) > 0;
                        })
                .settleMs(500)
                .step("let them draw", ctx -> {})
                .screenshot("06_air");
        EsUiTest.esCommand(s, "nav hide");
        s.timeoutMs(10_000).waitUntilServer("and it goes", sc -> !NavDebug.isViewing(sc.player()));

        s.teardownServer("hide, take the walker and the platform away, give the game mode and the view back", sc -> {
            NavDebug.hide(sc.player());
            Entity walker = walker(sc);
            if (walker != null) {
                walker.discard();
            }
            Platform platform = sc.get(PLATFORM);
            if (platform != null) {
                for (int i = 0; i < platform.at().size(); i++) {
                    sc.level()
                            .setBlockAndUpdate(
                                    platform.at().get(i), platform.was().get(i));
                }
                sc.state().remove(PLATFORM);
            }
            GameType mode = sc.get(MODE);
            if (mode != null) {
                sc.player().setGameMode(mode);
            }
            float[] view = sc.get(VIEW);
            if (view != null) {
                // ⚠️ the next scenario would otherwise start looking straight down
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
        s.teardown("forget anything drawn, and delete the walker's prefab", ctx -> {
            NavDebugView.reset();
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                File file = PrefabLoader.fileFor(prefab);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
    }

    /** F3+R — what the combo calls, as a scenario cannot hold F3 — and what it said in the chat. */
    private static void press(ScenarioBuilder s, String says) {
        s.step("press F3+R", ctx -> ctx.put(SAID, NavDebugToggle.cycle().getString()))
                .check("the chat says '" + says + "'", ctx -> {
                    ctx.log("said: " + ctx.get(SAID));
                    return says.equals(ctx.get(SAID));
                });
    }

    /** What a body that walks where it is sent is made of — the GameTest walker's components. */
    private static ESObject walker() {
        ESObject root = new ESObject("NavDebugWalker");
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

    /** What the client was sent of the walker's move, or null. */
    @Nullable
    private static NavDebugView.Body body(TestContext ctx) {
        Integer id = ctx.get(WALKER);
        return id == null ? null : NavDebugView.body(id);
    }

    /** How many of the platform's floor cells the client holds: one a column, standing on the concrete. */
    private static int platformCells(TestContext ctx) {
        Platform platform = ctx.get(PLATFORM);
        if (platform == null) {
            return 0;
        }
        int floorY = platform.centre().getY() + 1;
        int count = 0;
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            for (long cell : section.getValue()) {
                int x = bx + NavCell.x(cell);
                int y = by + NavCell.y(cell);
                int z = bz + NavCell.z(cell);
                if (y == floorY
                        && Math.abs(x - platform.centre().getX()) <= HALF
                        && Math.abs(z - platform.centre().getZ()) <= HALF
                        && NavCell.floor(cell) == 0) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * How many of the blocks just over the platform's floor the client holds as air — a block of room, with its piece —
     * by the squares {@code /es nav show … air} sends: a block's room exactly, where a ground cell has its headroom.
     */
    private static int airOverTheFloor(TestContext ctx) {
        Platform platform = ctx.get(PLATFORM);
        if (platform == null) {
            return 0;
        }
        int floorY = platform.centre().getY() + 1;
        int count = 0;
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            long[] cells = section.getValue();
            char[] regions = NavDebugView.regions(key);
            if (regions == null || regions.length != cells.length) {
                continue;
            }
            for (long cell : cells) {
                int x = (NavSection.keyX(key) << 4) + NavCell.x(cell);
                int y = (NavSection.keyY(key) << 4) + NavCell.y(cell);
                int z = (NavSection.keyZ(key) << 4) + NavCell.z(cell);
                if (y == floorY
                        && NavCell.headroom(cell) == 16
                        && Math.abs(x - platform.centre().getX()) <= HALF
                        && Math.abs(z - platform.centre().getZ()) <= HALF) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * How many regions the client holds for the platform's cells and the top of its wall, each a section's region — 0
     * while a section of it came without its cells' regions.
     */
    private static int platformRegions(TestContext ctx) {
        Platform platform = ctx.get(PLATFORM);
        if (platform == null) {
            return 0;
        }
        int floorY = platform.centre().getY() + 1;
        Set<Long> seen = new HashSet<>();
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            long[] cells = section.getValue();
            char[] regions = NavDebugView.regions(key);
            for (int i = 0; i < cells.length; i++) {
                int x = bx + NavCell.x(cells[i]);
                int y = by + NavCell.y(cells[i]);
                int z = bz + NavCell.z(cells[i]);
                if (y < floorY
                        || y > floorY + 3
                        || Math.abs(x - platform.centre().getX()) > HALF
                        || Math.abs(z - platform.centre().getZ()) > HALF) {
                    continue;
                }
                if (regions == null) {
                    return 0;
                }
                seen.add(key * 4099 + regions[i]);
            }
        }
        return seen.size();
    }

    /**
     * The platform's floor cells the client holds with their group at the level shown, by the cell of {@code level} over
     * them: x, z and group, packed. Null while a section of it came without its cells' groups.
     */
    @Nullable
    private static Map<Long, List<int[]>> floorByCell(TestContext ctx, int level) {
        Platform platform = ctx.get(PLATFORM);
        if (platform == null) {
            return null;
        }
        int floorY = platform.centre().getY() + 1;
        Map<Long, List<int[]>> byCell = new HashMap<>();
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            long[] cells = section.getValue();
            char[] groups = NavDebugView.regions(key);
            int shift = level - 1;
            long cellKey = NavSection.key(
                    NavSection.keyX(key) >> shift, NavSection.keyY(key) >> shift, NavSection.keyZ(key) >> shift);
            for (int i = 0; i < cells.length; i++) {
                int x = bx + NavCell.x(cells[i]);
                int y = by + NavCell.y(cells[i]);
                int z = bz + NavCell.z(cells[i]);
                if (y != floorY
                        || NavCell.floor(cells[i]) != 0
                        || Math.abs(x - platform.centre().getX()) > HALF
                        || Math.abs(z - platform.centre().getZ()) > HALF) {
                    continue;
                }
                if (groups == null) {
                    return null;
                }
                byCell.computeIfAbsent(cellKey, any -> new ArrayList<>()).add(new int[] {x, z, groups[i]});
            }
        }
        return byCell;
    }

    /** How many cells of {@code level} the platform's floor is under, each floor cell with its group; −1 while not. */
    private static int floorGroups(TestContext ctx, int level) {
        Map<Long, List<int[]>> byCell = floorByCell(ctx, level);
        return byCell == null ? -1 : byCell.size();
    }

    /** The most sections whose floor one cell of level 2 over the platform holds; −1 while not known. */
    private static int floorSectionsInACell(TestContext ctx) {
        Map<Long, List<int[]>> byCell = floorByCell(ctx, 2);
        if (byCell == null) {
            return -1;
        }
        int most = 0;
        for (List<int[]> floor : byCell.values()) {
            Set<Long> sections = new HashSet<>();
            for (int[] cell : floor) {
                sections.add((long) (cell[0] >> 4) << 32 | (cell[1] >> 4 & 0xFFFFFFFFL));
            }
            most = Math.max(most, sections.size());
        }
        return most;
    }

    /**
     * Of the cells of level 2 over the platform's floor, how many hold a different number of groups from the pieces the
     * floor under them falls into, a block to the next along an axis — one piece, the wall across the platform leaving a
     * way round it, over the floor of four sections: four regions at the first level, one group at the second.
     */
    private static int floorGroupsSplit(TestContext ctx) {
        Map<Long, List<int[]>> byCell = floorByCell(ctx, 2);
        if (byCell == null) {
            return -1;
        }
        int split = 0;
        for (List<int[]> floor : byCell.values()) {
            Map<Long, Integer> index = new HashMap<>();
            for (int i = 0; i < floor.size(); i++) {
                index.put((long) floor.get(i)[0] << 32 | (floor.get(i)[1] & 0xFFFFFFFFL), i);
            }
            int[] piece = new int[floor.size()];
            Arrays.fill(piece, -1);
            int pieces = 0;
            for (int start = 0; start < floor.size(); start++) {
                if (piece[start] >= 0) {
                    continue;
                }
                ArrayDeque<Integer> open = new ArrayDeque<>();
                open.add(start);
                piece[start] = pieces;
                while (!open.isEmpty()) {
                    int[] at = floor.get(open.poll());
                    for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        Integer next = index.get((long) (at[0] + step[0]) << 32 | (at[1] + step[1] & 0xFFFFFFFFL));
                        if (next != null && piece[next] < 0) {
                            piece[next] = pieces;
                            open.add(next);
                        }
                    }
                }
                pieces++;
            }
            Set<Integer> groups = new HashSet<>();
            for (int[] cell : floor) {
                groups.add(cell[2]);
            }
            if (groups.size() != pieces) {
                split++;
            }
        }
        return split;
    }

    /**
     * Which pixels of {@code frame} are black concrete — and not within a few pixels of anything else.
     *
     * <p>⚠️ Its edges are left out: measured, the platform's whole outline moves by a pixel or so between a frame
     * before the first press and one after the last, thousands of pixels of the ground forty blocks down coming out
     * from under it — as many as a label has.
     */
    private static boolean[] inside(int[] frame, int width) {
        int height = frame.length / width;
        boolean[] inside = new boolean[frame.length];
        int margin = 4;
        for (int y = margin; y < height - margin; y++) {
            for (int x = margin; x < width - margin; x++) {
                int i = y * width + x;
                inside[i] = dark(frame[i])
                        && dark(frame[i - margin])
                        && dark(frame[i + margin])
                        && dark(frame[i - margin * width])
                        && dark(frame[i + margin * width])
                        && dark(frame[i - margin * width - margin])
                        && dark(frame[i + margin * width + margin])
                        && dark(frame[i - margin * width + margin])
                        && dark(frame[i + margin * width - margin]);
            }
        }
        return inside;
    }

    /**
     * Three counts of the frame, over what was black concrete before the first press ({@link #inside}): pixels lit —
     * a channel over 100, which nothing on it is but what the view draws; pixels near white — every channel over 200,
     * which of what it draws only the walked lines, the points and the white words are (the search's squares peak
     * near 165, its outlines and the cells are never white); and pixels where green leads red and blue by a lot, the
     * cells' squares over black.
     */
    private static int[] pixels(boolean[] inside) {
        int[] frame = EsUiTest.screenSnapshot();
        int lit = 0;
        int white = 0;
        int green = 0;
        for (int i = 0; i < Math.min(frame.length, inside.length); i++) {
            if (!inside[i]) {
                continue;
            }
            int abgr = frame[i]; // NativeImage packs ABGR
            int r = abgr & 0xFF;
            int g = (abgr >> 8) & 0xFF;
            int b = (abgr >> 16) & 0xFF;
            if (Math.max(r, Math.max(g, b)) > 100) {
                lit++;
            }
            if (Math.min(r, Math.min(g, b)) > 200) {
                white++;
            }
            if (g > r + 50 && g > b + 50) {
                green++;
            }
        }
        return new int[] {lit, white, green};
    }

    /** Black concrete, and nothing else on this screen: every channel under 40. */
    private static boolean dark(int abgr) {
        return (abgr & 0xFF) < 40 && (abgr >> 8 & 0xFF) < 40 && (abgr >> 16 & 0xFF) < 40;
    }
}

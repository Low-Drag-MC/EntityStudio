package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionDebug;
import com.lowdragmc.entitystudio.runtime.collision.TraceQuery;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A query that asks to be drawn is drawn</b> (doc 41 §13.3) — on this screen, from either side,
 * for as long as it asked, and behind a wall not at all.
 *
 * <p>{@code CollisionDebugGameTest} proves what goes into the level's debug lines; this proves they
 * reach the frame, which is the only thing an author ever sees of them. It reads the frame back:
 * a line list that is filled and never drawn is exactly the failure a model-level check passes.
 *
 * <p>Two colours no Minecraft sky has, magenta for the client's own queries and violet for the
 * server's, and the player hung in the air looking level north, so the background is sky and a
 * pixel of either colour is a pixel of ours.
 *
 * <p>⚠️ It moves the player, makes them a spectator and builds a wall; all three are put back in the
 * teardown, as are the trace tag switches, which are process-wide.
 */
@LDLRegisterClient(
        name = "es_collision_debug_draw",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CollisionDebugDrawScenario implements UIScenario {

    private static final int CLIENT_WAY = 0xFFFF00FF;
    private static final int SERVER_WAY = 0xFF7F00FF;
    /** Unreal's scene-query trace colour, which a tagged query that met nothing is drawn in. */
    private static final int SCENE_WHITE = 0xFFFFFFFF;

    private static final int TOLERANCE = 12;
    /** Enough pixels of a colour to be a line two blocks long at three blocks away, and not noise. */
    private static final int DRAWN = 300;

    private static final String WHERE = "es.debugdraw.where";
    private static final String MODE = "es.debugdraw.mode";
    private static final String WALL = "es.debugdraw.wall";
    private static final String BASE_CLIENT = "es.debugdraw.base_client";
    private static final String BASE_SERVER = "es.debugdraw.base_server";

    /** Where the player stood, to be put back: x, y, z, yaw, pitch. */
    private record Standing(double x, double y, double z, float yaw, float pitch) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "collision")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.server("remember how the player stood", sc -> {
            var player = sc.player();
            sc.put(
                    WHERE,
                    new Standing(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
            sc.put(MODE, player.gameMode.getGameModeForPlayer());
        });
        s.setGameMode(GameType.SPECTATOR);
        s.server("hang the player in the air, looking level north", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 12, player.getZ(), 180f, 0f);
                })
                .settleMs(1200)
                .step("count what is on screen already", ctx -> {
                    ctx.put(BASE_CLIENT, EsUiTest.countPixelsOnScreen(CLIENT_WAY, TOLERANCE));
                    ctx.put(BASE_SERVER, EsUiTest.countPixelsOnScreen(SERVER_WAY, TOLERANCE));
                    ctx.log("baseline magenta " + ctx.get(BASE_CLIENT) + ", violet " + ctx.get(BASE_SERVER));
                });

        // ---- the client's own query ----
        // ⚠️ settleMs is the pause AFTER the next step, and an assertion takes none here — so every
        // wait is put before the step that acts, never before a check
        // ⚠️ Three seconds, not one and a half: a screenshot at this size takes the better part of a
        // second, and the check "a second on" would otherwise be asking about the line's last frames
        s.group("a query the client asks, drawn for its draw time and then gone", g -> {
            g.settleMs(300)
                    .step("ask, with debug for three seconds", ctx -> {
                        across(ctx, 3.0)
                                .debug(DrawDebugTrace.FOR_DURATION, 3f, CLIENT_WAY, CLIENT_WAY)
                                .test();
                        ctx.put("es.debugdraw.asked", System.nanoTime());
                    })
                    .check("it is on screen", ctx -> drawn(ctx, CLIENT_WAY, BASE_CLIENT))
                    .settleMs(1000)
                    .step("a second on", ctx -> {})
                    .check("still there a second on", ctx -> drawn(ctx, CLIENT_WAY, BASE_CLIENT))
                    .screenshot("99_client_query_drawn")
                    .timeoutMs(8_000)
                    .waitUntil(
                            "and gone when its time is up",
                            ctx -> marks(ctx.mc().level, CLIENT_WAY).isEmpty() && gone(ctx, CLIENT_WAY, BASE_CLIENT))
                    .check("after about its draw time", ctx -> {
                        double seconds = (System.nanoTime() - ctx.<Long>get("es.debugdraw.asked")) / 1.0E9;
                        ctx.log("gone after " + seconds + " s");
                        return seconds > 2.8;
                    });
        });

        // ---- the server's ----
        s.group("a query the server asks, drawn for the player hosting", g -> {
            g.settleMs(300)
                    .server("ask on the server", sc -> {
                        var player = sc.player();
                        Vec3 eye = player.getEyePosition();
                        Collision.trace(sc.level(), eye.add(1.2, -0.2, -3), eye.add(-1.2, -0.2, -3))
                                .byChannel(CollisionChannels.VISIBILITY_ID)
                                .world(false)
                                .debug(DrawDebugTrace.FOR_DURATION, 2f, SERVER_WAY, SERVER_WAY)
                                .test();
                    })
                    .check("the server's line is on this client's screen", ctx -> drawn(ctx, SERVER_WAY, BASE_SERVER))
                    .check(
                            "from the server's level, not the client's",
                            ctx -> marks(ctx.mc().level, SERVER_WAY).isEmpty()
                                    && !marks(
                                                    ctx.server()
                                                            .getLevel(ctx.mc()
                                                                    .level
                                                                    .dimension()),
                                                    SERVER_WAY)
                                            .isEmpty())
                    .screenshot("98_server_query_drawn");
        });

        // ---- persistent, and the console's flush ----
        s.group("a persistent line stays until the console flushes it", g -> {
            g.settleMs(2500)
                    .step("ask, persistent, for a tenth of a second", ctx -> across(ctx, 3.0)
                            .debug(DrawDebugTrace.PERSISTENT, 0.1f, CLIENT_WAY, CLIENT_WAY)
                            .test())
                    .check("still drawn long past its draw time", ctx -> {
                        ctx.log("persistent marks: "
                                + marks(ctx.mc().level, CLIENT_WAY).size());
                        return drawn(ctx, CLIENT_WAY, BASE_CLIENT);
                    });
            g.settleMs(400);
            EsUiTest.esCommand(g, "collision flushpersistentdebuglines");
            g.check(
                    "gone once flushed",
                    ctx -> gone(ctx, CLIENT_WAY, BASE_CLIENT)
                            && marks(ctx.mc().level, CLIENT_WAY).isEmpty());
        });

        // ---- the trace tag switches ----
        // ⚠️ Each ask at its own distance, and each check for a line at exactly that one: the lines a
        // tag draws last two seconds, so counting all the white ones would count the last step's too
        s.group("a trace tag draws a query that asked for nothing, and stops", g -> {
            EsUiTest.esCommand(g, "collision tracetag uitest_tag");
            g.check("the switch is on", ctx -> "uitest_tag".equals(CollisionDebug.traceTag()))
                    .step(
                            "ask, tagged, with no debug of its own",
                            ctx -> across(ctx, 3.0).tag("uitest_tag").test())
                    .check("it drew itself, in the scene-query white", ctx -> drewAcross(ctx, 3.0, SCENE_WHITE));
            EsUiTest.esCommand(g, "collision tracetag");
            g.check("the switch is off", ctx -> CollisionDebug.traceTag().isEmpty())
                    .step(
                            "ask again, tagged",
                            ctx -> across(ctx, 3.5).tag("uitest_tag").test())
                    .check("nothing is drawn", ctx -> !drewAcross(ctx, 3.5, SCENE_WHITE));
            EsUiTest.esCommand(g, "collision tracetagall");
            g.check("every query now", ctx -> CollisionDebug.traceTagAll())
                    .step("ask, untagged", ctx -> across(ctx, 4.0).test())
                    .check("and it drew itself", ctx -> drewAcross(ctx, 4.0, SCENE_WHITE));
            EsUiTest.esCommand(g, "collision tracetagall");
            g.check("and again turns it off", ctx -> !CollisionDebug.traceTagAll())
                    .step("ask, untagged, once more", ctx -> across(ctx, 4.5).test())
                    .check("and nothing is drawn", ctx -> !drewAcross(ctx, 4.5, SCENE_WHITE));
        });

        // ---- depth ----
        s.group("a line behind a wall is hidden by it, as Unreal's world-depth lines are", g -> {
            g.server("put up a wall two blocks in front", sc -> {
                        var player = sc.player();
                        BlockPos centre =
                                BlockPos.containing(player.getEyePosition().add(0, 0, -2));
                        List<BlockPos> wall = new ArrayList<>();
                        List<BlockState> was = new ArrayList<>();
                        for (int dx = -3; dx <= 3; dx++) {
                            for (int dy = -2; dy <= 2; dy++) {
                                BlockPos at = centre.offset(dx, dy, 0);
                                wall.add(at);
                                was.add(sc.level().getBlockState(at));
                                sc.level().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
                            }
                        }
                        sc.put(WALL, new Wall(wall, was));
                    })
                    .timeoutMs(10_000)
                    .waitUntil("the client has the wall", ctx -> {
                        Wall wall = ctx.get(WALL);
                        return wall != null
                                && wall.at().stream()
                                        .allMatch(p ->
                                                ctx.mc().level.getBlockState(p).is(Blocks.STONE));
                    })
                    .settleMs(300)
                    .step("ask behind it", ctx -> across(ctx, 4.0)
                            .debug(DrawDebugTrace.FOR_DURATION, 2f, CLIENT_WAY, CLIENT_WAY)
                            .test())
                    .check("it is drawn — into the list", ctx -> !marks(ctx.mc().level, CLIENT_WAY)
                            .isEmpty())
                    .check("and not onto the screen", ctx -> gone(ctx, CLIENT_WAY, BASE_CLIENT))
                    .screenshot("97_behind_the_wall");
        });

        s.teardownServer("take the wall down and put the player back", sc -> {
            Wall wall = sc.get(WALL);
            if (wall != null) {
                for (int i = 0; i < wall.at().size(); i++) {
                    sc.level().setBlockAndUpdate(wall.at().get(i), wall.was().get(i));
                }
            }
            Standing standing = sc.get(WHERE);
            if (standing != null) {
                sc.player()
                        .connection
                        .teleport(standing.x(), standing.y(), standing.z(), standing.yaw(), standing.pitch());
            }
            GameType mode = sc.get(MODE);
            if (mode != null) {
                sc.player().setGameMode(mode);
            }
        });
        s.teardown("switch the trace tags off and flush", ctx -> {
            CollisionDebug.setTraceTag("");
            CollisionDebug.setTraceTagAll(false);
            DebugDraw.flushPersistent();
        });
    }

    private record Wall(List<BlockPos> at, List<BlockState> was) {}

    /**
     * A line across the view, {@code ahead} blocks in front of the eye and a little below it — the
     * player faces north, so across is along X. Asked of the client's level; world off, so the wall
     * does not end it before it gets behind the wall.
     */
    private static TraceQuery across(TestContext ctx, double ahead) {
        Vec3 eye = ctx.mc().player.getEyePosition();
        return Collision.trace(ctx.mc().level, eye.add(1.2, -0.2, -ahead), eye.add(-1.2, -0.2, -ahead))
                .byChannel(CollisionChannels.VISIBILITY_ID)
                .world(false);
    }

    /** Whether a line in {@code colour} runs exactly where {@link #across} at {@code ahead} runs. */
    private static boolean drewAcross(TestContext ctx, double ahead, int colour) {
        Vec3 eye = ctx.mc().player.getEyePosition();
        Vec3 from = eye.add(1.2, -0.2, -ahead);
        Vec3 to = eye.add(-1.2, -0.2, -ahead);
        for (DebugDraw.Mark mark : marks(ctx.mc().level, colour)) {
            if (!mark.isPoint()
                    && from.distanceToSqr(mark.ax(), mark.ay(), mark.az()) < 1.0E-6
                    && to.distanceToSqr(mark.bx(), mark.by(), mark.bz()) < 1.0E-6) {
                return true;
            }
        }
        return false;
    }

    private static List<DebugDraw.Mark> marks(Level level, int colour) {
        List<DebugDraw.Mark> out = new ArrayList<>();
        for (DebugDraw.Mark mark : DebugDraw.marks(level)) {
            if (mark.argb() == colour) {
                out.add(mark);
            }
        }
        return out;
    }

    private static boolean drawn(TestContext ctx, int colour, String baseline) {
        int now = EsUiTest.countPixelsOnScreen(colour, TOLERANCE);
        ctx.log(Integer.toHexString(colour) + " pixels: " + ctx.get(baseline) + " -> " + now);
        return now > ctx.<Integer>get(baseline) + DRAWN;
    }

    private static boolean gone(TestContext ctx, int colour, String baseline) {
        int now = EsUiTest.countPixelsOnScreen(colour, TOLERANCE);
        ctx.log(Integer.toHexString(colour) + " pixels: " + now + " (baseline " + ctx.get(baseline) + ")");
        return now < ctx.<Integer>get(baseline) + 50;
    }
}

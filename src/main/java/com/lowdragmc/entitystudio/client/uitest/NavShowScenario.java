package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebug;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * <b>{@code /es nav show} draws the navigation cells, and {@code hide} takes them away</b> (doc 50 G1).
 *
 * <p>{@code NavigationSystemGameTest} proves what the cells are; this proves they reach the frame. The
 * player hangs above a platform of white concrete built in the sky, looking straight down: the only
 * green on that screen is the overlay's, blended over white, so counting green pixels before, during and
 * after is a reading of what was drawn, not of what is in a list.
 *
 * <p>⚠️ It builds a platform, moves the player and makes them a spectator; all of it is put back in the
 * teardown, and the view is hidden there too — a viewer is an invoker, and one left behind would have
 * sections built around wherever the next scenario puts the player.
 */
@LDLRegisterClient(
        name = "es_nav_show",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NavShowScenario implements UIScenario {

    private static final String PLATFORM = "es.navshow.platform";
    private static final String MODE = "es.navshow.mode";
    private static final String VIEW = "es.navshow.view";
    private static final String BASELINE = "es.navshow.baseline";
    private static final int SIZE = 11;
    /** Above the player's spawn: sky, whatever the world's terrain is. */
    private static final int LIFT = 40;

    private record Platform(BlockPos centre, List<BlockPos> at, List<BlockState> was) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "navigation")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.server("remember the game mode and where the player looks", sc -> {
            sc.put(MODE, sc.player().gameMode.getGameModeForPlayer());
            sc.put(VIEW, new float[] {sc.player().getYRot(), sc.player().getXRot()});
        });
        s.setGameMode(GameType.SPECTATOR);
        s.server("build a platform in the sky and hang the player above it, looking down", sc -> {
            var player = sc.player();
            BlockPos centre = player.blockPosition().above(LIFT);
            List<BlockPos> at = new ArrayList<>();
            List<BlockState> was = new ArrayList<>();
            for (int dx = -SIZE / 2; dx <= SIZE / 2; dx++) {
                for (int dz = -SIZE / 2; dz <= SIZE / 2; dz++) {
                    BlockPos pos = centre.offset(dx, 0, dz);
                    at.add(pos);
                    was.add(sc.level().getBlockState(pos));
                    sc.level().setBlockAndUpdate(pos, Blocks.WHITE_CONCRETE.defaultBlockState());
                }
            }
            sc.put(PLATFORM, new Platform(centre, at, was));
            player.connection.teleport(centre.getX() + 0.5, centre.getY() + 7, centre.getZ() + 0.5, 0f, 90f);
        });
        s.timeoutMs(10_000)
                .waitUntil("the client has the platform", ctx -> {
                    Platform platform = ctx.get(PLATFORM);
                    return platform != null
                            && platform.at().stream()
                                    .allMatch(
                                            p -> ctx.mc().level.getBlockState(p).is(Blocks.WHITE_CONCRETE));
                })
                .settleMs(800)
                .step("count the green on screen already", ctx -> {
                    ctx.put(BASELINE, greenPixels());
                    ctx.log("baseline green: " + ctx.get(BASELINE));
                });

        EsUiTest.esCommand(s, "nav show 24");
        s.timeoutMs(20_000)
                .waitUntil("the platform's cells have arrived", ctx -> platformCells(ctx) >= SIZE * SIZE)
                .settleMs(500)
                .step("let them draw", ctx -> {})
                .check("the cells are on screen", ctx -> {
                    int green = greenPixels();
                    int baseline = ctx.<Integer>get(BASELINE);
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("green while shown: " + green + " of " + total);
                    return green - baseline > total / 20;
                })
                .screenshot("01_nav_shown");

        EsUiTest.esCommand(s, "nav hide");
        s.timeoutMs(10_000)
                .waitUntil("the client forgot them", ctx -> NavDebugView.isEmpty())
                .settleMs(300)
                .step("let a frame pass", ctx -> {})
                .check("and they are gone from the screen", ctx -> {
                    int green = greenPixels();
                    int total = ctx.mc().getWindow().getWidth()
                            * ctx.mc().getWindow().getHeight();
                    ctx.log("green after hide: " + green);
                    // ⚠️ back to the baseline give or take a frame's noise — the grass far below shimmers
                    // by a few hundred pixels from one frame to the next, against millions while shown
                    return green <= ctx.<Integer>get(BASELINE) + total / 1000;
                });

        s.teardownServer("hide, take the platform down, give the game mode back", sc -> {
            NavDebug.hide(sc.player());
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
        s.teardown("forget anything drawn", ctx -> NavDebugView.reset());
    }

    /** How many of the platform's cells the client holds: one per column, standing on the concrete. */
    private static int platformCells(TestContext ctx) {
        Platform platform = ctx.get(PLATFORM);
        if (platform == null) {
            return 0;
        }
        int floorY = platform.centre().getY() + 1;
        int half = SIZE / 2;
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
                        && Math.abs(x - platform.centre().getX()) <= half
                        && Math.abs(z - platform.centre().getZ()) <= half
                        && NavCell.floor(cell) == 0) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Pixels where green leads red and blue by a lot: the overlay's over white concrete, (≈120, 200, 125).
     * Grass far below leads by about 30 and is left out, so the baseline is small.
     */
    private static int greenPixels() {
        try (var frame = FrameCapture.grab()) {
            int count = 0;
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    int abgr = frame.getPixelRGBA(x, y); // NativeImage packs ABGR
                    int r = abgr & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int b = (abgr >> 16) & 0xFF;
                    if (g > r + 50 && g > b + 50) {
                        count++;
                    }
                }
            }
            return count;
        }
    }
}

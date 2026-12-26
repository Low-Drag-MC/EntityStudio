package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.uitest.RefractionLifecycleScenario.Held;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.irisshaders.iris.Iris;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What surfaces drawn late hold of the graphics card under a shader pack is given back</b>, those that refract, as
 * {@link RefractionLifecycleScenario} has it without one, and one that reads the scene: the window at another size and
 * back, the pack turned off and on, the resources read again, another dimension and back, each while they are shown.
 * After each they move what is behind them as far as they should, and hold nothing once they are gone.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_refraction_lifecycle verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_refraction_lifecycle",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisRefractionLifecycleScenario implements UIScenario {

    private static final String HELD = "es.iris_refraction_lifecycle.held";
    private static final String LATE = "es.iris_refraction_lifecycle.late";
    private static final String PACK_WAS = "es.iris_refraction_lifecycle.pack_was";
    private static final String RELOAD = "es.iris_refraction_lifecycle.reload";
    private static final String HOME = "es.iris_refraction_lifecycle.home";
    private static final String LIT = "es.iris_refraction_lifecycle.lit";

    /** More than what is drawn into, and Photon's measure of the pack's picture (120), are kept once out of use. */
    private static final int FRAMES_KEPT = 150;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the pack back, the window its size again", ctx -> {
            RefractionLifecycleScenario.sizeWindow(ctx, 1f, 1f);
            String pack = ctx.get(PACK_WAS);
            if (pack != null && !IrisCompat.isUsingShaderPack()) {
                OfIris.use(pack);
            }
        });
        s.teardownServer("home, and no lamps left in the Nether", sc -> {
            lampsInTheNether(sc, false);
            if (sc.player().level().dimension() != Level.OVERWORLD) {
                travel(sc.player(), Level.OVERWORLD, sc.get(HOME));
            }
        });
        IrisRefractionScenario.standBeforeTheWall(s);
        s.server("where that is", sc -> sc.put(HOME, sc.player().position()))
                .step("the pack, the window, and one that reads the scene with the others", ctx -> {
                    ctx.put(PACK_WAS, IrisCompat.packName());
                    RefractionLifecycleScenario.rememberWindow(ctx);
                    place(ctx);
                });
        around(s, "at first");

        s.step("another size of the window", ctx -> RefractionLifecycleScenario.sizeWindow(ctx, 0.62f, 0.8f))
                .timeoutMs(30_000)
                .waitUntil("drawn at that size", ctx -> !RefractionLifecycleScenario.atFirstSize(ctx));
        around(s, "at another size");
        s.step("the window its size again", ctx -> RefractionLifecycleScenario.sizeWindow(ctx, 1f, 1f))
                .timeoutMs(30_000)
                .waitUntil("drawn at the first size", RefractionLifecycleScenario::atFirstSize);
        around(s, "at the first size");

        s.step("the pack off", ctx -> OfIris.use(null))
                .timeoutMs(60_000)
                .waitUntil("frames without one", ctx -> ctx.attempt() > 30 && !IrisCompat.isUsingShaderPack());
        around(s, "without the pack");
        s.step("the pack on again", ctx -> OfIris.use(ctx.get(PACK_WAS)))
                .timeoutMs(60_000)
                .waitUntil("frames with it", ctx -> ctx.attempt() > 30 && IrisCompat.isUsingShaderPack());
        around(s, "with the pack back");

        s.step("the resources read again", ctx -> ctx.put(RELOAD, ctx.mc().reloadResourcePacks()))
                .timeoutMs(120_000)
                .waitUntil(
                        "read",
                        ctx -> ctx.<CompletableFuture<?>>get(RELOAD).isDone()
                                && ctx.mc().getOverlay() == null);
        around(s, "with the resources read again");

        there(s, "in the Nether", Level.NETHER);
        there(s, "home again", Level.OVERWORLD);
    }

    /** The wall alone, the surfaces before it and the wall alone again, counted each time; left with them shown. */
    private static void around(ScenarioBuilder s, String when) {
        // the framebuffers a pack gives each program of its own, made with it, are none of what is counted
        IrisRefractionScenario.showWithPrograms(s, "the surfaces once " + when);
        alone(s, "the wall alone " + when).step("photograph it, and count " + when, ctx -> {
            IrisRefractionScenario.photograph(ctx);
            ctx.put(HELD, RefractionLifecycleScenario.held(ctx));
            ctx.put(LATE, LatePass.drawsLastFrame());
        });
        IrisRefractionScenario.shown(s, when);
        s.check("what they hold is counted " + when, ctx -> {
            Held without = ctx.get(HELD);
            Held with = RefractionLifecycleScenario.held(ctx);
            ctx.log(with + ", without " + without);
            return with.textures() > without.textures() && with.framebuffers() > without.framebuffers();
        });
        alone(s, "gone again " + when)
                .check("they are given back " + when, ctx -> {
                    Held before = ctx.get(HELD);
                    Held now = RefractionLifecycleScenario.held(ctx);
                    int late = LatePass.drawsLastFrame();
                    ctx.log(now + ", before " + before + ", " + late + " drawn late, before " + ctx.get(LATE));
                    // fewer is right too: what others held by the first count may be given back as well
                    return late == ctx.<Integer>get(LATE)
                            && now.textures() <= before.textures()
                            && now.framebuffers() <= before.framebuffers();
                })
                .step("shown as what comes next happens", ctx -> RefractionScenes.show(ctx, true))
                .timeoutMs(20_000)
                .waitUntil("drawn again " + when, ctx -> LatePass.drawsLastFrame() > ctx.<Integer>get(LATE));
    }

    private static ScenarioBuilder alone(ScenarioBuilder s, String what) {
        s.step(what, ctx -> RefractionScenes.show(ctx, false))
                .timeoutMs(30_000)
                .waitUntil(what + ", until all is let go", ctx -> ctx.attempt() > FRAMES_KEPT);
        return PackScenes.waitUntilStill(s, what);
    }

    /** Off to a dimension, which a pack draws with other programs and in other buffers. */
    private static void there(ScenarioBuilder s, String where, ResourceKey<Level> dimension) {
        s.timeoutMs(60_000)
                .server("off, " + where, sc -> {
                    lampsInTheNether(sc, false);
                    travel(sc.player(), dimension, sc.get(HOME));
                })
                .timeoutMs(60_000)
                .waitUntil(
                        "arrived, " + where,
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == dimension
                                && acrossTheWall(ctx).allMatch(ctx.mc().level::isLoaded))
                // of lamps put into a chunk before it is sent, no light may ever arrive
                .server("the lamps, " + where, sc -> lampsInTheNether(sc, dimension == Level.NETHER))
                .timeoutMs(60_000)
                .waitUntil(
                        "the wall in light, " + where,
                        ctx -> dimension != Level.NETHER
                                || acrossTheWall(ctx)
                                        .allMatch(at -> ctx.mc().level.getBrightness(LightLayer.BLOCK, at) == 15))
                .settleMs(3000)
                .step("the same " + where, IrisRefractionLifecycleScenario::place);
        around(s, where);
    }

    private static Stream<BlockPos> acrossTheWall(TestContext ctx) {
        BlockPos wall = wall(ctx.requirePlayer().blockPosition());
        return IntStream.rangeClosed(-6, 6).mapToObj(wall::east);
    }

    private static BlockPos wall(BlockPos eye) {
        return eye.south((int) RefractionScenes.WALL_AT - 1);
    }

    private static void place(TestContext ctx) {
        IrisRefractionScenario.everyGlass(ctx)
                .glass(
                        "Reader",
                        0f,
                        3.1f,
                        RefractionScenes.BACK,
                        1.4f,
                        0.5f,
                        MaterialData.defaultMaterial("").withShader(RefractionScenes.INVERTED))
                .place();
    }

    private static void travel(ServerPlayer player, ResourceKey<Level> dimension, Vec3 home) {
        Vec3 at = dimension == Level.NETHER ? overTheRoof(home) : home;
        player.teleportTo(player.server.getLevel(dimension), at.x, at.y, at.z, 0f, 0f);
    }

    /** In the open air there as well. */
    private static Vec3 overTheRoof(Vec3 home) {
        return home.with(Direction.Axis.Y, 160);
    }

    /**
     * Light on the wall there, without which some packs show it black, and from behind the camera on what is before it:
     * packs that blend only the colour of an entity light what is seen through it as they light its front.
     */
    private static void lampsInTheNether(ServerContext sc, boolean lit) {
        Vec3 home = sc.get(HOME);
        if (home == null || lit == Boolean.TRUE.equals(sc.get(LIT))) {
            return;
        }
        sc.put(LIT, lit);
        BlockPos eye = BlockPos.containing(overTheRoof(home));
        BlockPos wall = wall(eye);
        var nether = sc.server().getLevel(Level.NETHER);
        fill(nether, wall.offset(-6, -3, 0), wall.offset(6, 6, 0), lit ? Blocks.LIGHT : Blocks.AIR);
        // some packs trace the light, and find only lamps that can be seen
        fill(nether, eye.offset(-3, 3, -3), eye.offset(3, 5, -3), lit ? Blocks.SEA_LANTERN : Blocks.AIR);
        // lights nothing that faces away from the stronger light, the wall's; others burn out in as much of it
        if (String.valueOf(sc.<String>get(PACK_WAS)).startsWith("Robobo")) {
            fill(nether, eye.offset(-6, -3, 1), eye.offset(6, 6, 2), lit ? Blocks.LIGHT : Blocks.AIR);
        }
    }

    private static void fill(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        BlockPos.betweenClosed(from, to).forEach(pos -> level.setBlockAndUpdate(pos, block.defaultBlockState()));
    }

    /** Naming types that need Iris, asked only once a pack is known to be in use. */
    private static final class OfIris {

        /** Turns to that pack, or off for null, as Iris's own screen does. */
        private static void use(@Nullable String pack) {
            var config = Iris.getIrisConfig();
            config.setShadersEnabled(pack != null);
            if (pack != null) {
                config.setShaderPackName(pack);
            }
            try {
                config.save();
                Iris.reload();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}

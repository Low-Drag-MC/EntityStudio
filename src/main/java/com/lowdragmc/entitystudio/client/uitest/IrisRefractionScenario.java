package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.Refraction;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Lens;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.kilagraph.rendertype.iris.PackVariants;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.compat.iris.IrisCompat;
import net.irisshaders.iris.Iris;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.ParticleStatus;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * <b>What is seen through a surface that refracts is moved under every pack</b>: the picture is bent once the pack is
 * done with it, so whatever the pack made of it, the surfaces it lit itself and those of ours laid over its picture
 * alike. The wall and the post are the pack's to light; one of the surfaces is before a board that is ours to draw
 * after the pack; a lit one leaves its own depth in the pack's, which must not pass for something before it. With the
 * HUD hidden, before which the picture is bent, just the same.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_refraction verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_refraction",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisRefractionScenario implements UIScenario {

    private static final String BARE = "es.iris_refraction.bare";
    private static final String CLOUDS_WAS = "es.iris_refraction.clouds_was";
    private static final String PARTICLES_WAS = "es.iris_refraction.particles_was";
    private static final String DAYLIGHT_WAS = "es.iris_refraction.daylight_was";

    /** A pack that blends frames shakes the picture by up to a pixel from one to the next. */
    private static final double WITHIN = 2;

    private static final long MEASURED_WITHIN_MS = 20_000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the HUD back", ctx -> ctx.mc().options.hideGui = false);
        standBeforeTheWall(s);
        PackScenes.change(s, "nothing before it", ctx -> RefractionScenes.show(ctx, false));
        PackScenes.waitUntilStill(s, "the wall")
                .screenshot("10_wall")
                .check("nothing is bent", ctx -> Refraction.bendsLastFrame() == 0)
                .step("photograph it", IrisRefractionScenario::photograph);
        shown(s, "by day");
        s.screenshot("20_every_way").check("the post before one is not dragged along", ctx -> {
            int[] bare = ctx.get(BARE);
            int post = 0;
            for (int pixel : bare) {
                post += RefractionScenes.green(pixel) ? 1 : 0;
            }
            // what a pack blends of the frames before reaches a little past the post's edge
            int beside = RefractionScenes.smeared(bare, EsUiTest.screenSnapshot(), Lens.of(ctx), 2);
            ctx.log("of the post's colour " + post + " pixels, " + beside + " more where it was not");
            return post > 1000 && beside < post / 100;
        });
        PackScenes.change(s, "the HUD hidden", ctx -> ctx.mc().options.hideGui = true);
        PackScenes.waitUntilStill(s, "without the HUD")
                .screenshot("30_no_hud")
                .check("each moves it as far without the HUD", IrisRefractionScenario::eachMoved);
    }

    /** In the air before the wall, no surface before it yet; and all of it taken back at the end. */
    static void standBeforeTheWall(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        RefractionScenes.fixFov(s);
        s.teardown("the wall and the graphs gone, the clouds back", ctx -> {
            RefractionScenes.clear(ctx);
            RefractionScenes.unregisterGraphs();
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
                ctx.mc().options.particles().set(ctx.get(PARTICLES_WAS));
            }
        });
        s.teardownServer("the days go on", sc -> {
            Boolean daylight = sc.get(DAYLIGHT_WAS);
            if (daylight != null) {
                daylight(sc).set(daylight, sc.server());
            }
        });
        PackScenes.requirePack(s);
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("in the air in the morning", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 3000");
            sc.put(DAYLIGHT_WAS, daylight(sc).get());
            daylight(sc).set(false, sc.server());
            player.connection.teleport(player.getX() + 400, player.getY() + 60, player.getZ(), 0f, 0f);
        });
        PackScenes.waitUntilThere(s).settleMs(2500).step("the wall alone", ctx -> {
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.put(PARTICLES_WAS, ctx.mc().options.particles().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            // the Nether's ash drifts by before the camera
            ctx.mc().options.particles().set(ParticleStatus.MINIMAL);
            RefractionScenes.registerGraphs();
            IrisGraphSurfaceScenario.registerTextures();
            place(ctx);
        });
    }

    private static void place(TestContext ctx) {
        everyGlass(ctx).place();
    }

    static RefractionScenes.Stage everyGlass(TestContext ctx) {
        return RefractionScenes.everyGlass(
                ctx,
                RefractionScenes.patches(BuiltinShaders.LIT_ID),
                RefractionScenes.patches(BuiltinShaders.UNLIT_ID),
                IrisGraphSurfaceScenario.lit("")
                        .withParam(BuiltinShaders.TINT, MaterialValue.color(0.05f, 0.8f, 0.1f, 1f)));
    }

    /** The wall alone, which {@link #shown} compares with. */
    static void photograph(TestContext ctx) {
        ctx.put(BARE, EsUiTest.screenSnapshot());
    }

    /** Shows the surfaces, and checks that each moves the wall as far as it should. */
    static void shown(ScenarioBuilder s, String when) {
        showWithPrograms(s, "the surfaces before it " + when);
        PackScenes.change(s, "all of them drawn " + when, ctx -> {});
        PackScenes.waitUntilStill(s, "the surfaces " + when)
                .check("one picture bent " + when, ctx -> {
                    ctx.log(Refraction.bendsLastFrame() + " bent, " + LatePass.drawsLastFrame() + " drawn late");
                    return Refraction.bendsLastFrame() == 1;
                })
                .check("each moves what is behind it as far as it should " + when, IrisRefractionScenario::eachMoved);
    }

    /** Shows the surfaces until the pack's programs with their graphs in them are made, and its picture is measured. */
    static void showWithPrograms(ScenarioBuilder s, String what) {
        s.step(what, ctx -> RefractionScenes.show(ctx, true))
                .timeoutMs(60_000)
                .waitUntil(
                        "the programs for " + what,
                        ctx -> ctx.attempt() > 10 && OfIris.pending() == 0 && pictureMeasured(ctx));
    }

    /**
     * Whether Photon has found out how the pack shows its picture, or that it cannot, if it goes about it at all. It
     * tells by a small copy, in which the wall is an even grey: a pack that lights it evenly leaves nothing to tell by,
     * and the surfaces are laid over the finished frame until there is.
     */
    private static boolean pictureMeasured(TestContext ctx) {
        String status = IrisCompat.packSceneStatus();
        if (status == null || !status.startsWith("checking") && !status.startsWith("not yet")) {
            return true;
        }
        boolean waited = ctx.elapsedMs() > MEASURED_WITHIN_MS;
        if (waited) {
            ctx.log("the pack's picture is not measured: " + status);
        }
        return waited;
    }

    private static boolean eachMoved(TestContext ctx) {
        // RRe36 shows what is drawn into its picture far too bright in the Nether
        boolean fades = OfIris.packName().startsWith("RRe36") && ctx.mc().level.dimension() == Level.NETHER;
        return RefractionScenes.eachMoved(
                ctx, ctx.get(BARE), EsUiTest.screenSnapshot(), WITHIN, 0.1, fades ? 0.15 : 0.3);
    }

    private static GameRules.BooleanValue daylight(ServerContext sc) {
        return sc.level().getGameRules().getRule(GameRules.RULE_DAYLIGHT);
    }

    /** Naming a type that needs Iris, asked only once a pack is known to be in use. */
    private static final class OfIris {

        private static int pending() {
            return PackVariants.pending();
        }

        /** Not the pack but why there is none, without one. */
        private static String packName() {
            return Iris.getCurrentPackName();
        }
    }
}

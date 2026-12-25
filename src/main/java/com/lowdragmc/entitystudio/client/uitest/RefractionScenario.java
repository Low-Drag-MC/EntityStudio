package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.Refraction;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Lens;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Shift;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Stage;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>What is seen through a surface that refracts is moved, and nothing else is</b>: a wall in patches, and surfaces
 * before it that are to move it by so many pixels, each its own way, with a post before one that has to stay whole. One
 * that is to move it by nothing changes no pixel, one that turns opaque hides it, a crowd is one draw, and a depth bias
 * keeps what is near behind out of it.
 *
 * <p>The picture is compared with the one without the surfaces: by where its patches went, and pixel for pixel where
 * nothing may change.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_refraction verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_refraction",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RefractionScenario implements UIScenario {

    private static final String BARE = "es.refraction.bare";

    private static final Vector3f MIDDLE = new Vector3f(0f, 0f, RefractionScenes.BACK);
    private static final int COLUMNS = 10;
    private static final int ROWS = 5;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        RefractionScenes.fixFov(s);
        s.teardown("the wall and the graphs gone", ctx -> {
            RefractionScenes.clear(ctx);
            RefractionScenes.unregisterGraphs();
        });
        EsUiTest.clearSubjects(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.setGameMode(GameType.SPECTATOR)
                // in the evening the light changes by a step within the checks
                .server("in the air at noon", sc -> {
                    if (sc.get(PackScenes.DAY_TIME) == null) {
                        sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
                    }
                    sc.level().setDayTime(6000);
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 60, player.getZ(), 0f, 0f);
                })
                .settleMs(1500)
                .step("the graphs", ctx -> RefractionScenes.registerGraphs());

        bareThenWith(s, "every way to refract", RefractionScenario::everyGlass);
        s.screenshot("10_every_way")
                .check(
                        "each moves what is behind it as far as it should",
                        ctx -> RefractionScenes.eachMoved(ctx, ctx.get(BARE), EsUiTest.screenSnapshot(), 1, 0.05))
                .check("nothing outside of them changes", ctx -> {
                    Lens lens = Lens.of(ctx);
                    int[] now = EsUiTest.screenSnapshot();
                    int outside = RefractionScenes.changed(ctx.get(BARE), now, RefractionScenes.covered(lens));
                    int all = RefractionScenes.changed(ctx.get(BARE), now, null);
                    ctx.log(outside + " pixels changed outside of " + all);
                    return outside == 0 && all > now.length / 20;
                })
                .check("the post before one stays whole, and is not dragged along", RefractionScenario::postIsWhole)
                .check("one picture bent, each surface drawn into the offsets once", ctx -> {
                    ctx.log(Refraction.bendsLastFrame() + " bent, " + LatePass.drawsLastFrame() + " drawn late");
                    // the board that reads the scene is late too
                    return Refraction.bendsLastFrame() == 1
                            && LatePass.drawsLastFrame() == RefractionScenes.REFRACTING + 1;
                });

        bareThenWith(s, "two that move it by nothing", ctx -> alone(ctx)
                .glass("Still", 1.5f, 0f, RefractionScenes.BACK, 3f, 3f, clear(0f, 0f))
                .ball(
                        "StillBall",
                        -1.5f,
                        0f,
                        RefractionScenes.BACK,
                        1.2f,
                        RefractionScenes.lens(RefractionScenes.LENS, 0f, 1f)));
        s.check("not a pixel changes", ctx -> {
            int changed = RefractionScenes.changed(ctx.get(BARE), EsUiTest.screenSnapshot(), null);
            ctx.log(changed + " pixels changed, " + Refraction.bendsLastFrame() + " bent");
            return changed == 0 && Refraction.bendsLastFrame() == 1;
        });

        bareThenWith(s, "one of a material of its own", ctx -> alone(ctx)
                .glass("Turned", 0f, 0f, RefractionScenes.BACK, 3f, 3f, turned(null)));
        s.check("it moves what is behind it", ctx -> moved(ctx, MIDDLE, 0.02f, 0.01f))
                .step("the material made opaque", ctx -> turn(ctx, BlendMode.OPAQUE));
        frames(s, "a few frames of it")
                .screenshot("20_opaque")
                .check("it hides what is behind it, and nothing is drawn for the bend", ctx -> {
                    Shift seen = shift(ctx, MIDDLE);
                    ctx.log("behind it " + seen + ", " + Refraction.bendsLastFrame() + " bent, "
                            + LatePass.drawsLastFrame() + " drawn late");
                    return seen.likeness() < 0.5 && Refraction.bendsLastFrame() == 0 && LatePass.drawsLastFrame() == 0;
                })
                .step("and see-through again", ctx -> turn(ctx, null));
        frames(s, "a few frames of that")
                .check("it moves it again", ctx -> moved(ctx, MIDDLE, 0.02f, 0.01f))
                .check("an opaque pass has no refraction, and a refraction joins no group of its surface's", ctx -> {
                    DrawMaterial glass = pass(turned(null));
                    DrawMaterial opaque = pass(turned(BlendMode.OPAQUE));
                    return glass.refracts()
                            && !opaque.refracts()
                            && !glass.refraction().refracts()
                            && !glass.refraction().batchKey().equals(glass.batchKey())
                            && glass.refraction()
                                    .batchKey()
                                    .equals(pass(turned(null)).refraction().batchKey());
                });

        bareThenWith(s, "a crowd of fifty", RefractionScenario::crowd);
        s.screenshot("30_crowd")
                .check("the crowd is one draw", ctx -> {
                    ctx.log(LatePass.drawsLastFrame() + " drawn in " + LatePass.batchesLastFrame());
                    return LatePass.drawsLastFrame() == COLUMNS * ROWS && LatePass.batchesLastFrame() == 1;
                })
                .check("each of them moves what is behind it", ctx -> {
                    boolean all = true;
                    int[] now = EsUiTest.screenSnapshot();
                    for (int i = 0; i < COLUMNS * ROWS; i++) {
                        Shift shift = shift(ctx, now, inCrowd(i), 0.14f, 0.04f);
                        boolean is = is(ctx, shift, 0.02f, 0.01f);
                        if (!is || i % 12 == 0) {
                            ctx.log((is ? "   " : "!  ") + i + " moved " + shift);
                        }
                        all &= is;
                    }
                    return all;
                });

        bareThenWith(s, "a post behind one", ctx -> alone(ctx)
                .behind("Post", 0f, 0f, 6f, 0.3f, 1.5f, IrisGraphSurfaceScenario.unlit(0.05f, 0.8f, 0.1f))
                .glass("Biased", 0f, 0f, RefractionScenes.BACK, 3f, 3f, clear(0.03f, 0f)));
        s.check("the post is moved with the rest", ctx -> {
                    int beside = smeared(ctx);
                    ctx.log(beside + " pixels of the post where it was not");
                    return beside > 1000;
                })
                .step("a depth bias past the post, set on the renderer", ctx -> RefractionScenes.renderer(ctx, "Biased")
                        .setScalarParameterValueOnMaterials(RefractionScenes.BIAS, 2f));
        frames(s, "a few frames of the bias")
                .screenshot("40_bias")
                .check("the post is not seen where it was not, and the wall still moves", ctx -> {
                    int beside = smeared(ctx);
                    ctx.log(beside + " pixels of the post where it was not");
                    return beside == 0 && moved(ctx, new Vector3f(0.9f, 0.6f, RefractionScenes.BACK), 0.03f, 0f);
                });

        s.step("a narrow field of view", ctx -> ctx.mc().options.fov().set(40));
        bareThenWith(s, "one seen from closer", ctx -> alone(ctx)
                .glass("Closer", 0f, 0f, RefractionScenes.BACK, 2f, 2f, clear(0.015f, 0.01f)));
        s.check("it moves what is behind it by as much more as it is larger", ctx -> moved(ctx, MIDDLE, 0.015f, 0.01f));
    }

    // ---- what stands there

    private static Stage everyGlass(TestContext ctx) {
        return RefractionScenes.everyGlass(
                ctx,
                RefractionScenes.patches(BuiltinShaders.UNLIT_ID),
                MaterialData.defaultMaterial("").withShader(RefractionScenes.INVERTED),
                IrisGraphSurfaceScenario.unlit(0.05f, 0.8f, 0.1f));
    }

    private static Stage alone(TestContext ctx) {
        return RefractionScenes.stage(ctx).wall(RefractionScenes.patches(BuiltinShaders.UNLIT_ID));
    }

    private static MaterialData clear(float right, float up) {
        return RefractionScenes.glass(RefractionScenes.CLEAR, 0f, right, up);
    }

    /** One whose blend is the material's to change. */
    private static MaterialData turned(@Nullable BlendMode blend) {
        MaterialData look = RefractionScenes.glass(RefractionScenes.SOLID, 0.2f, 0.02f, 0.01f);
        return blend == null ? look : look.withBlend(blend);
    }

    private static void turn(TestContext ctx, @Nullable BlendMode blend) {
        String material = IrisGraphSurfaceScenario.material(ctx, "RefractionTurned" + blend, turned(blend));
        RefractionScenes.renderer(ctx, "Turned").setMaterials(new String[] {material});
    }

    private static DrawMaterial pass(MaterialData look) {
        return DrawMaterial.of(look, false, null, MaterialDrawContext.NONE, 0);
    }

    private static Stage crowd(TestContext ctx) {
        Stage stage = alone(ctx);
        MaterialData look = clear(0.02f, 0.01f);
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            Vector3f at = inCrowd(i);
            stage.glass("Crowd", at.x, at.y, at.z, 0.7f, 0.7f, look);
        }
        return stage;
    }

    private static Vector3f inCrowd(int i) {
        return new Vector3f((COLUMNS - 1) * 0.5f - i % COLUMNS, (ROWS - 1) * 0.5f - i / COLUMNS, RefractionScenes.BACK);
    }

    // ---- the pictures

    /** What {@code stage} puts there photographed with the surfaces hidden, then the surfaces shown. */
    private static void bareThenWith(ScenarioBuilder s, String what, Function<TestContext, Stage> stage) {
        s.step(what + ", hidden", ctx -> stage.apply(ctx).place());
        frames(s, "the wall behind " + what)
                .step("photograph the wall behind " + what, ctx -> ctx.put(BARE, EsUiTest.screenSnapshot()))
                .step("show " + what, ctx -> RefractionScenes.show(ctx, true));
        frames(s, "a few frames of " + what);
    }

    private static ScenarioBuilder frames(ScenarioBuilder s, String what) {
        return s.timeoutMs(20_000).waitUntil(what, ctx -> ctx.attempt() > 20 && ctx.elapsedMs() > 300);
    }

    private static Shift shift(TestContext ctx, Vector3f at) {
        return shift(ctx, EsUiTest.screenSnapshot(), at, 0.4f, 0.09f);
    }

    /** Within {@code half} blocks of a place on a surface, looked for up to that share of the picture's height away. */
    private static Shift shift(TestContext ctx, int[] now, Vector3f at, float half, float reach) {
        Lens lens = Lens.of(ctx);
        return RefractionScenes.shift(
                ctx.get(BARE), now, lens, lens.x(at), lens.y(at), lens.pixels(half, at.z), reach * lens.height());
    }

    private static boolean moved(TestContext ctx, Vector3f at, float right, float up) {
        Shift shift = shift(ctx, at);
        double full = Lens.of(ctx).strength() * Lens.of(ctx).height();
        ctx.log(String.format(Locale.ROOT, "moved %s; worked out (%.1f, %.1f)", shift, right * full, up * full));
        return is(ctx, shift, right, up);
    }

    private static boolean is(TestContext ctx, Shift shift, float right, float up) {
        double full = Lens.of(ctx).strength() * Lens.of(ctx).height();
        return shift.is(right * full, up * full, 1);
    }

    private static int smeared(TestContext ctx) {
        return RefractionScenes.smeared(ctx.get(BARE), EsUiTest.screenSnapshot(), Lens.of(ctx), 0);
    }

    private static boolean postIsWhole(TestContext ctx) {
        int[] bare = ctx.get(BARE);
        int[] now = EsUiTest.screenSnapshot();
        int post = 0;
        int changed = 0;
        for (int i = 0; i < bare.length; i++) {
            if (RefractionScenes.green(bare[i])) {
                post++;
                changed += bare[i] == now[i] ? 0 : 1;
            }
        }
        int beside = smeared(ctx);
        ctx.log("of the post's " + post + " pixels " + changed + " changed, " + beside + " are where it was not");
        return post > 1000 && changed == 0 && beside == 0;
    }
}

package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * <b>{@code es:unlit} under a shader pack</b> (design doc 85): drawn by our own program after the pack, lit by nothing,
 * so as bright at night as by day where an {@code es:lit} sphere beside it is not; in its own colour, not added onto the
 * sky behind it; casting a shadow all the same; cut out below one tenth of alpha, as without a pack; and seen through
 * stained glass, where the pack draws it.
 *
 * <p>Each sphere is measured over the pixels it covers, found by photographing the same frame without it: a pack's
 * exposure and tone curve move everything, the frame without the sphere moves with them.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_unlit verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_unlit",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisUnlitScenario implements UIScenario {

    private static final String LIT = "LitSphere";
    private static final String UNLIT = "UnlitSphere";
    private static final String FAINT = "FaintSphere";
    private static final String HOLOGRAM = "HologramSphere";

    private static final String PREFAB = "es.iris_unlit.prefab";
    private static final String BOTH = "es.iris_unlit.both";
    private static final String NO_LIT = "es.iris_unlit.no_lit";
    private static final String NO_UNLIT = "es.iris_unlit.no_unlit";
    private static final String NO_FAINT = "es.iris_unlit.no_faint";
    private static final String NO_FAINT_AGAIN = "es.iris_unlit.no_faint_again";
    private static final String UNLIT_SHADOWS = "es.iris_unlit.unlit_shadows";

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_unlit_white");
    /** White at 5% alpha: under the one tenth an entity program cuts out at. */
    private static final ResourceLocation FAINT_WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_unlit_faint");

    private static final float RADIUS = 0.85f;
    private static final long DAY = 6000;
    private static final long NIGHT = 18000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("and the glass", sc -> {
            if (sc.get(PackScenes.SUBJECT_AT) != null) {
                glass(sc, false);
            }
        });
        PackScenes.requirePack(s);

        s.step("author an es:lit white sphere, an es:unlit green one, and one nearly transparent between them", ctx -> {
            PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
            PackScenes.registerSolidTexture(FAINT_WHITE, 0x0D_FF_FF_FF);
            var white = MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE, false)));
            var green = MaterialValue.color(0.3f, 0.85f, 0.35f, 1f);
            String mesh = ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "UnlitSphere", IrisPbrScenario.uvSphere("UnlitSphere", RADIUS, 32, 20));
            String lit = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "UnlitTestLit",
                    MaterialData.defaultMaterial("UnlitTestLit").withParam(BuiltinShaders.BASE_COLOR, white));
            String unlit = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "UnlitTestUnlit",
                    MaterialData.defaultMaterial("UnlitTestUnlit")
                            .withShader(BuiltinShaders.UNLIT_ID)
                            .withParam(BuiltinShaders.BASE_COLOR, white)
                            .withParam(BuiltinShaders.TINT, green));
            String faint = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "UnlitTestFaint",
                    MaterialData.defaultMaterial("UnlitTestFaint")
                            .withShader(BuiltinShaders.UNLIT_ID)
                            .withParam(
                                    BuiltinShaders.BASE_COLOR,
                                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(FAINT_WHITE, false))))
                            .withParam(BuiltinShaders.TINT, green));
            ESObject root = new ESObject("UnlitTest");
            sphere(root, LIT, -1.5f, 0.9f, mesh, lit);
            sphere(root, UNLIT, 1.5f, 0.9f, mesh, unlit);
            // above them, clear of both
            sphere(root, FAINT, 0f, 2.8f, mesh, faint);
            String hologram = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "UnlitTestHologram",
                    MaterialData.defaultMaterial("UnlitTestHologram").withShader(BuiltinShaderGraphs.HOLOGRAM));
            sphere(root, HOLOGRAM, 0f, 0.9f, mesh, hologram).setVisible(false);
            ctx.put(PREFAB, EsFixtures.writePrefab("UnlitTest", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, the spheres before the sky", sc -> {
                    PackScenes.lift(sc, DAY);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 6.0);
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, UNLIT) != null);

        // a pack takes seconds to bring its sky and exposure to a new time of day: each measured once it has settled
        for (boolean day : new boolean[] {true, false}) {
            String when = day ? "by day" : "at night";
            s.server("the time " + when, sc -> PackScenes.command(sc, "time set " + (day ? DAY : NIGHT)));
            PackScenes.waitUntilStill(s, "the pack " + when);
            measure(s, day);
        }

        s.group("es:unlit under the pack", g -> g.check("it is as bright at night as by day", ctx -> {
                    double[] day = ctx.get(key(true));
                    double[] night = ctx.get(key(false));
                    double ratio = night[2] / Math.max(day[2], 0.01);
                    double litRatio = night[0] / Math.max(day[0], 0.01);
                    ctx.log(String.format(
                            "unlit %.1f -> %.1f (x%.2f over %d px), lit %.1f -> %.1f (x%.2f)",
                            day[2], night[2], ratio, (int) day[3], day[0], night[0], litRatio));
                    if (litRatio > 0.7) {
                        // the control: a pack whose exposure brings es:lit back up at night cannot tell the two apart
                        ctx.log("not judged: this pack shows es:lit as bright at night too");
                        return day[3] > 1000;
                    }
                    // no upper bound: a pack's exposure rises at night, and lifts what nothing lights with it
                    return day[3] > 1000 && ratio > 0.7;
                })
                .check("it is drawn in its own colour, not added onto the sky", ctx -> {
                    double[] day = ctx.get(key(true));
                    ctx.log("share of its pixels that are green " + day[4]);
                    return day[4] > 0.8;
                })
                .check("it casts a shadow", ctx -> {
                    double[] day = ctx.get(key(true));
                    if (!PackScenes.packShadowsEntities()) {
                        ctx.log("this pack draws no entities into a shadow map");
                        return day[5] == 0 && day[6] == 0;
                    }
                    return day[5] > 0;
                })
                .check("a texel under one tenth of alpha is cut out", ctx -> {
                    double[] day = ctx.get(key(true));
                    ctx.log("the nearly transparent sphere changes " + (int) day[7] + " pixels, the same frames with "
                            + "nothing changed " + (int) day[8] + ", the unlit one " + (int) day[3]);
                    // what changes there regardless is the clouds drifting behind it
                    return day[7] - day[8] < day[3] / 10;
                }));

        s.server("noon, stained glass before them", sc -> {
            PackScenes.command(sc, "time set " + DAY);
            glass(sc, true);
        });
        PackScenes.waitUntilStill(s, "both behind the glass");
        s.step("photograph both", ctx -> ctx.put(BOTH, EsUiTest.screenSnapshot()))
                .screenshot("unlit_behind_glass");
        PackScenes.change(s, "take the unlit one away", ctx -> PackScenes.visible(ctx, UNLIT, false))
                .step("photograph without it", ctx -> ctx.put(NO_UNLIT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, take the lit one away", ctx -> {
                    PackScenes.visible(ctx, UNLIT, true);
                    PackScenes.visible(ctx, LIT, false);
                })
                .check("the unlit one is seen through the glass where the lit one is", ctx -> {
                    int[] both = ctx.get(BOTH);
                    int lit = PackScenes.count(PackScenes.mask(ctx, both, EsUiTest.screenSnapshot(), LIT, RADIUS));
                    int unlit = PackScenes.count(PackScenes.mask(ctx, both, ctx.get(NO_UNLIT), UNLIT, RADIUS));
                    ctx.log("through the glass the unlit one changes " + unlit + " pixels, the lit one " + lit);
                    return unlit > 1000 || unlit > lit / 2;
                })
                .server("no glass", sc -> glass(sc, false));

        PackScenes.change(s, "a hologram alone, which writes no depth", ctx -> {
                    PackScenes.visible(ctx, LIT, false);
                    PackScenes.visible(ctx, UNLIT, false);
                    PackScenes.visible(ctx, FAINT, false);
                    PackScenes.visible(ctx, HOLOGRAM, true);
                })
                .screenshot("unlit_hologram")
                .check("it is drawn, and the shadow pass passes it by", ctx -> {
                    ctx.log(LatePass.drawsLastFrame() + " late draws; in the shadow pass "
                            + IrisDrawCall.shadowEntriesLastFrame() + " times, " + IrisDrawCall.shadowDrawsLastFrame()
                            + " draws");
                    return LatePass.drawsLastFrame() == 1
                            && IrisDrawCall.shadowEntriesLastFrame() == 0
                            && IrisDrawCall.shadowDrawsLastFrame() == 0;
                });
        EsUiTest.clearSubjects(s);
    }

    /** A pane of it two blocks before the spheres, as wide as the picture there. */
    private static void glass(ServerContext sc, boolean there) {
        BlockPos at = BlockPos.containing(sc.<Vec3>get(PackScenes.SUBJECT_AT)).offset(0, 0, -2);
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-8, -4, 0), at.offset(8, 6, 0))) {
            sc.level().setBlockAndUpdate(pos, (there ? Blocks.WHITE_STAINED_GLASS : Blocks.AIR).defaultBlockState());
        }
    }

    /**
     * All three spheres, then each taken away in turn: what each covered, how bright it is there, and — with only the
     * unlit one left — the shadow draws it made.
     */
    private static void measure(ScenarioBuilder s, boolean day) {
        s.step("photograph all three", ctx -> ctx.put(BOTH, EsUiTest.screenSnapshot()))
                .screenshot("unlit_" + (day ? "day" : "night"));
        PackScenes.change(s, "take the faint one away", ctx -> PackScenes.visible(ctx, FAINT, false))
                .step("photograph without it", ctx -> ctx.put(NO_FAINT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "change nothing for as long", ctx -> {})
                .step("photograph that again", ctx -> ctx.put(NO_FAINT_AGAIN, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "take the unlit one away", ctx -> PackScenes.visible(ctx, UNLIT, false))
                .step("photograph without it", ctx -> ctx.put(NO_UNLIT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, take the lit one away", ctx -> {
                    PackScenes.visible(ctx, UNLIT, true);
                    PackScenes.visible(ctx, LIT, false);
                })
                .step("photograph without the lit one, counting the unlit one's shadow", ctx -> {
                    ctx.put(NO_LIT, EsUiTest.screenSnapshot());
                    ctx.put(
                            UNLIT_SHADOWS,
                            new int[] {IrisDrawCall.shadowDrawsLastFrame(), IrisDrawCall.shadowEntriesLastFrame()});
                })
                .step("bring them back, and measure", ctx -> {
                    PackScenes.visible(ctx, LIT, true);
                    PackScenes.visible(ctx, FAINT, true);
                    ctx.put(key(day), measurements(ctx));
                });
        PackScenes.waitUntilStill(s, "all three back");
    }

    /**
     * {lit luminance, lit pixels, unlit luminance, unlit pixels, the unlit's green share, the unlit's shadow draws, the
     * times the shadow pass reached it, the pixels the faint one changes, the pixels there change with nothing changed}.
     *
     * <p>Luminance and colour are read over each sphere's core ({@link PackScenes#core}): a pack that takes what is lit
     * by nothing for emissive blooms it, and the glow, dim and wider at night, would read as the sphere getting darker.
     * Green = its strongest channel by a margin: one the pack over-exposes towards white stays green-tinted, the sky
     * added onto it by day does not.
     */
    private static double[] measurements(TestContext ctx) {
        int[] both = ctx.get(BOTH);
        boolean[] lit = PackScenes.mask(ctx, both, ctx.get(NO_LIT), LIT, RADIUS);
        boolean[] unlit = PackScenes.mask(ctx, both, ctx.get(NO_UNLIT), UNLIT, RADIUS);
        boolean[] unlitCore = PackScenes.core(both, unlit);
        int green = 0;
        int corePixels = 0;
        for (int i = 0; i < unlitCore.length; i++) {
            if (unlitCore[i]) {
                corePixels++;
                int p = both[i];
                if (PackScenes.green(p) > PackScenes.red(p) + 10 && PackScenes.green(p) > PackScenes.blue(p) + 10) {
                    green++;
                }
            }
        }
        return new double[] {
            PackScenes.luminance(both, PackScenes.core(both, lit)),
            PackScenes.count(lit),
            PackScenes.luminance(both, unlitCore),
            PackScenes.count(unlit),
            corePixels == 0 ? 0 : (double) green / corePixels,
            ctx.<int[]>get(UNLIT_SHADOWS)[0],
            ctx.<int[]>get(UNLIT_SHADOWS)[1],
            PackScenes.count(PackScenes.mask(ctx, both, ctx.get(NO_FAINT), FAINT, RADIUS)),
            PackScenes.count(PackScenes.mask(ctx, ctx.get(NO_FAINT_AGAIN), ctx.get(NO_FAINT), FAINT, RADIUS))
        };
    }

    private static String key(boolean day) {
        return "es.iris_unlit." + (day ? "day" : "night");
    }

    private static ESObject sphere(ESObject root, String name, float x, float y, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
        return child;
    }
}

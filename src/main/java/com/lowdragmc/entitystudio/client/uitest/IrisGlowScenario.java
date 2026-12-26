package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.joml.Vector4f;

/**
 * <b>{@code es:lit}'s glow under a shader pack</b>: a pack's entity program reads no {@code EmissionColor}, so a glowing
 * {@code es:lit} pass is drawn again with the pack's glowing-eyes program, over what the pass drew, or by ours once the
 * pack is done where that one would show it wrong ({@code IrisBridge.glowIsOurs}). At night, grey
 * spheres: one without a glow; two glowing orange, one opaque and batched with the rest, one cutout (es:lit's default)
 * and depth-sorted and so drawn alone; one glowing whose texture is cut out whole; a white one glowing orange through a
 * glow map black all over; and a small see-through one before the batched glowing one.
 *
 * <ul>
 *   <li>both ways of drawing draw the glow, and nothing once the glow colour is black;</li>
 *   <li>the glowing spheres are brighter than the plain one and warm, and with their glow switched off as the plain one:
 *       over an opaque pass with depth less-or-equal, over a cutout one equal;</li>
 *   <li>the cut-out one shows nothing: a glow lies only on what its pass drew;</li>
 *   <li>the one with the black glow map is no darker than with its own glow switched off: under a pack whose
 *       glowing-eyes program does not blend (Photon, iterationRP), a glow drawn from the map as it is painted it black
 *       (doc 37 §11);</li>
 *   <li>the batched glow shows through the see-through one before it, which writes depth under a pack: not one of ours,
 *       which that depth hides.</li>
 * </ul>
 *
 * <p>Each sphere is measured over the pixels it covers, found by photographing the same frame without it; the one with
 * the black glow map over where it stands on the screen, against itself with its own glow switched off.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_glow verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_glow",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisGlowScenario implements UIScenario {

    private static final String PLAIN = "PlainSphere";
    private static final String GLOW = "GlowSphere";
    private static final String SORTED = "SortedGlowSphere";
    private static final String CUT = "CutGlowSphere";
    private static final String DARK = "DarkGlowSphere";
    private static final String LENS = "LensSphere";

    private static final String PREFAB = "es.iris_glow.prefab";
    private static final String ALL = "es.iris_glow.all";
    private static final String NO_PLAIN = "es.iris_glow.no_plain";
    private static final String NO_GLOW = "es.iris_glow.no_glow";
    private static final String NO_SORTED = "es.iris_glow.no_sorted";
    private static final String NO_LENS = "es.iris_glow.no_lens";
    private static final String CUT_BACK = "es.iris_glow.cut_back";
    private static final String NO_CUT = "es.iris_glow.no_cut";
    private static final String NO_CUT_AGAIN = "es.iris_glow.no_cut_again";
    private static final String OFF = "es.iris_glow.off";
    /**
     * Glows drawn by the pack, those of them batched, and glows drawn by ours after it: with all, without the batched
     * one, without the sorted one, off.
     */
    private static final String DRAWS = "es.iris_glow.draws";

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_glow_white");
    /** White with no alpha at all: every texel under the cut. */
    private static final ResourceLocation CLEAR =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_glow_clear");
    /**
     * Opaque black: a glow map where nothing glows, as an imported one is between its glowing parts. A file, read as an
     * imported texture is: only those and a resource pack's pictures are copied clear (doc 37 §11).
     */
    private static final String UNLIT_MAP_FILE = "es_uitest_glow/unlit_map.png";

    private static final Vector4f ORANGE = new Vector4f(1f, 0.45f, 0.1f, 1f);
    private static final Vector4f BLACK = new Vector4f(0f, 0f, 0f, 1f);
    /** Below it a sphere is too dark to tell lit from painted black: Derivative's night, 2. */
    private static final double DISCERNIBLE = 6;

    private static final float RADIUS = 0.85f;
    private static final float LENS_RADIUS = 0.35f;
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
        s.teardown("and the glow map file", ctx -> {
            File file = unlitMapFile();
            ESTextureCache.release(new FilePath(file).getPathWithType());
            if (file.delete()) {
                file.getParentFile().delete();
            }
        });
        PackScenes.requirePack(s);

        s.step(
                "author grey es:lit spheres: plain, glowing, glowing depth-sorted, glowing cut out, see-through",
                ctx -> {
                    PackScenes.registerSolidTexture(WHITE, 0xFF_FF_FF_FF);
                    PackScenes.registerSolidTexture(CLEAR, 0x00_FF_FF_FF);
                    File unlitFile = unlitMapFile();
                    unlitFile.getParentFile().mkdirs();
                    try (NativeImage image = new NativeImage(4, 4, false)) {
                        image.fillRect(0, 0, 4, 4, 0xFF_00_00_00);
                        image.writeToFile(unlitFile);
                    } catch (IOException e) {
                        throw new IllegalStateException("could not write " + unlitFile, e);
                    }
                    var white = MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE, false)));
                    var clear = MaterialValue.texture(TextureBinding.of(new GameTextureSource(CLEAR, false)));
                    var unlitMap =
                            MaterialValue.texture(TextureBinding.named(new FilePath(unlitFile).getPathWithType()));
                    var orange = MaterialValue.color(ORANGE.x, ORANGE.y, ORANGE.z, ORANGE.w);
                    String mesh = ShaderGraphScenario.write(
                            ctx,
                            MeshResource.INSTANCE,
                            "GlowSphere",
                            IrisPbrScenario.uvSphere("GlowSphere", RADIUS, 32, 20));
                    String lensMesh = ShaderGraphScenario.write(
                            ctx,
                            MeshResource.INSTANCE,
                            "GlowLens",
                            IrisPbrScenario.uvSphere("GlowLens", LENS_RADIUS, 24, 16));
                    MaterialData plain = MaterialData.defaultMaterial("GlowTestPlain")
                            .withParam(BuiltinShaders.BASE_COLOR, white)
                            .withParam(BuiltinShaders.TINT, MaterialValue.color(0.3f, 0.3f, 0.3f, 1f));
                    String plainRef = ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, "GlowTestPlain", plain);
                    MaterialData cutout =
                            plain.withName("GlowTestCutout").withParam(BuiltinShaders.EMISSION_COLOR, orange);
                    String cutoutRef =
                            ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, "GlowTestCutout", cutout);
                    String opaqueRef = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "GlowTestOpaque",
                            cutout.withName("GlowTestOpaque").withBlend(BlendMode.OPAQUE));
                    String cutRef = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "GlowTestCut",
                            plain.withName("GlowTestCut")
                                    .withParam(BuiltinShaders.BASE_COLOR, clear)
                                    .withParam(BuiltinShaders.EMISSION_COLOR, orange));
                    String darkRef = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "GlowTestDark",
                            // white, as bright under the moon as it gets: black is told from lit the more surely
                            cutout.withName("GlowTestDark")
                                    .withBlend(BlendMode.OPAQUE)
                                    .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 1f, 1f, 1f))
                                    .withParam(BuiltinShaders.EMISSION, unlitMap));
                    String lensRef = ShaderGraphScenario.write(
                            ctx,
                            MaterialResource.INSTANCE,
                            "GlowTestLens",
                            plain.withName("GlowTestLens")
                                    .withParam(BuiltinShaders.TINT, MaterialValue.color(0.6f, 0.6f, 0.6f, 0.35f))
                                    .withBlend(BlendMode.TRANSLUCENT));
                    ESObject root = new ESObject("GlowTest");
                    sphere(root, PLAIN, 2f, 0.9f, 0f, mesh, plainRef, MeshSortMode.NONE);
                    sphere(root, GLOW, 0f, 0.9f, 0f, mesh, opaqueRef, MeshSortMode.NONE);
                    sphere(root, SORTED, -2f, 0.9f, 0f, mesh, cutoutRef, MeshSortMode.DISTANCE);
                    // above them, clear of all
                    sphere(root, CUT, 0f, 2.8f, 0f, mesh, cutRef, MeshSortMode.NONE);
                    // under the batched glowing one, lit by it: Sundial's night lights nothing else, and one unlit is
                    // as black as one painted black. Not above it or the plain one: the moon and the sky shaded from
                    // them, a third darker under NostalgiaVX and Kappa, which also light a glow as a surface, even with
                    // no shadow cast (they shade by what is on the screen)
                    sphere(root, DARK, 0f, -1.0f, 0f, mesh, darkRef, MeshSortMode.NONE);
                    // before the batched glowing one, towards the camera, inside its outline
                    sphere(root, LENS, 0f, 0.9f, -1.3f, lensMesh, lensRef, MeshSortMode.NONE);
                    ctx.put(PREFAB, EsFixtures.writePrefab("GlowTest", root));
                });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at night, the spheres before the sky", sc -> {
                    PackScenes.lift(sc, NIGHT);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 7.0);
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, LENS) != null);
        PackScenes.waitUntilStill(s, "the pack at night");

        s.step("photograph them all", ctx -> {
                    ctx.put(ALL, EsUiTest.screenSnapshot());
                    ctx.put(DRAWS, new int[4][]);
                    count(ctx, 0);
                })
                .screenshot("glow_on");
        PackScenes.change(s, "take the plain one away", ctx -> PackScenes.visible(ctx, PLAIN, false))
                .step("photograph without it", ctx -> ctx.put(NO_PLAIN, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, take the batched glowing one away", ctx -> {
                    PackScenes.visible(ctx, PLAIN, true);
                    PackScenes.visible(ctx, GLOW, false);
                })
                .step("photograph without it, counting the glows", ctx -> {
                    ctx.put(NO_GLOW, EsUiTest.screenSnapshot());
                    count(ctx, 1);
                });
        PackScenes.change(s, "bring it back, take the sorted one away", ctx -> {
                    PackScenes.visible(ctx, GLOW, true);
                    PackScenes.visible(ctx, SORTED, false);
                })
                .step("photograph without it, counting the glows", ctx -> {
                    ctx.put(NO_SORTED, EsUiTest.screenSnapshot());
                    count(ctx, 2);
                });
        PackScenes.change(s, "bring it back, take the see-through one away", ctx -> {
                    PackScenes.visible(ctx, SORTED, true);
                    PackScenes.visible(ctx, LENS, false);
                })
                .step("photograph without it", ctx -> ctx.put(NO_LENS, EsUiTest.screenSnapshot()));
        // its own glow alone switched off: the others glowing light the frame up by a third under some packs (Potato)
        PackScenes.change(s, "bring it back, switch the black-mapped one's glow off", ctx -> {
                    PackScenes.visible(ctx, LENS, true);
                    glow(ctx, DARK, BLACK);
                })
                .step("photograph with the cut-out one", ctx -> ctx.put(CUT_BACK, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "take the cut-out one away", ctx -> PackScenes.visible(ctx, CUT, false))
                .step("photograph without it", ctx -> ctx.put(NO_CUT, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "change nothing for as long", ctx -> {})
                .step("photograph that again", ctx -> ctx.put(NO_CUT_AGAIN, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, every glow switched off", ctx -> {
                    PackScenes.visible(ctx, CUT, true);
                    glow(ctx, GLOW, BLACK);
                    glow(ctx, SORTED, BLACK);
                    glow(ctx, CUT, BLACK);
                })
                .step("photograph them switched off, counting the glows", ctx -> {
                    ctx.put(OFF, EsUiTest.screenSnapshot());
                    count(ctx, 3);
                })
                .screenshot("glow_off");

        s.group("es:lit's glow under the pack", g -> g.check("both ways of drawing draw it, and only while on", ctx -> {
                    int[][] d = ctx.get(DRAWS);
                    ctx.log("glows by the pack, of them batched, by ours after it: all " + Arrays.toString(d[0])
                            + ", without the batched one " + Arrays.toString(d[1]) + ", without the sorted one "
                            + Arrays.toString(d[2]) + ", switched off " + Arrays.toString(d[3]));
                    // all: the batched, the sorted, the cut-out one and the black-mapped one, three of them batched; or
                    // each by ours, under a pack that would show them wrong
                    return d[0][2] == 0
                            ? Arrays.deepEquals(d, new int[][] {{4, 3, 0}, {3, 2, 0}, {3, 3, 0}, {0, 0, 0}})
                            : Arrays.deepEquals(d, new int[][] {{0, 0, 4}, {0, 0, 3}, {0, 0, 3}, {0, 0, 0}});
                })
                .check("the glowing spheres are brighter than the plain one, and warm", ctx -> {
                    double[] m = measurements(ctx);
                    ctx.log(String.format(
                            "plain %.1f, batched %.1f (warm %.2f), sorted %.1f (warm %.2f), over %d / %d / %d px",
                            m[0], m[1], m[2], m[3], m[4], (int) m[5], (int) m[6], (int) m[7]));
                    boolean seen = m[5] > 1000 && m[6] > 1000 && m[7] > 1000;
                    return seen && m[1] > m[0] * 1.5 && m[3] > m[0] * 1.5 && m[2] > 0.6 && m[4] > 0.6;
                })
                .check("switched off, they are as the plain one", ctx -> {
                    double[] m = measurements(ctx);
                    ctx.log(String.format("switched off: plain %.1f, batched %.1f, sorted %.1f", m[8], m[9], m[10]));
                    return m[9] < m[8] * 1.25 + 2 && m[10] < m[8] * 1.25 + 2;
                })
                .check("a glow lies only on what its pass drew: the cut-out one shows nothing", ctx -> {
                    double[] m = measurements(ctx);
                    ctx.log(String.format(
                            "the cut-out one changes %d pixels, the same frames with nothing changed %d, the glowing"
                                    + " one covers %d",
                            (int) m[11], (int) m[12], (int) m[6]));
                    return m[11] - m[12] < m[6] / 10;
                })
                .check("a black glow map paints nothing black: that one is as with its own glow off", ctx -> {
                    double[] m = measurements(ctx);
                    ctx.log(String.format(
                            "black-mapped %.1f, its own glow switched off %.1f, over %d px",
                            m[15], m[17], (int) m[16]));
                    // against itself: the plain one beside it is lit a quarter apart by some packs (Bliss, BSL). Only
                    // darker counts: SEUS PTGI's light gathers over many frames, brighter on one long on screen
                    if (m[17] < DISCERNIBLE) {
                        ctx.log("too dark under this pack at night to tell black from lit; not measured");
                        return m[16] > 1000;
                    }
                    return m[16] > 1000 && m[15] > m[17] * 0.75;
                })
                .check("the batched glow shows through the see-through one before it", ctx -> {
                    double[] m = measurements(ctx);
                    ctx.log(String.format(
                            "through it %.0f warmer than with the glows off, over %d px, beside it %.0f",
                            m[13], (int) m[14], m[18]));
                    if (ctx.<int[][]>get(DRAWS)[0][2] > 0) {
                        ctx.log("not judged: ours comes after the see-through one, which left its depth before it");
                        return m[14] > 200;
                    }
                    // how much of it is the pack's: Kappa's see-through things darken what is behind them
                    return m[14] > 200 && m[13] > 10 && m[13] > m[18] / 5;
                }));
        EsUiTest.clearSubjects(s);
    }

    private static void count(TestContext ctx, int at) {
        ctx.<int[][]>get(DRAWS)[at] = new int[] {
            IrisDrawCall.glowDrawsLastFrame(), IrisDrawCall.batchedGlowDrawsLastFrame(), LatePass.drawsLastFrame()
        };
    }

    /**
     * {plain luminance, batched glowing luminance, its warm share, sorted glowing luminance, its warm share, the three
     * spheres' pixels, the three luminances with the glows switched off, the pixels the cut-out one changes, the pixels
     * there change with nothing changed, how much warmer the glows make what is seen through the see-through one, its
     * pixels, the black-mapped one's luminance, its pixels, its luminance with its own glow switched off, how much
     * warmer the batched one's own makes it}. Read over each sphere's core
     * ({@link PackScenes#core}), where a pack's bloom does not reach past the edge, the black-mapped one's over what is
     * {@linkplain #inside well inside} its outline. Warm = red well over
     * blue and not under green: the orange, or the yellow a pack's exposure clips it to (BSL's), and not the moonlit grey
     * of the plain one, nor the white of a pack whose glowing-eyes program drops the colour (Derivative's).
     */
    private static double[] measurements(TestContext ctx) {
        int[] all = ctx.get(ALL);
        int[] off = ctx.get(OFF);
        boolean[] plain = PackScenes.core(all, PackScenes.mask(ctx, all, ctx.get(NO_PLAIN), PLAIN, RADIUS));
        boolean[] glow = PackScenes.core(all, PackScenes.mask(ctx, all, ctx.get(NO_GLOW), GLOW, RADIUS));
        boolean[] sorted = PackScenes.core(all, PackScenes.mask(ctx, all, ctx.get(NO_SORTED), SORTED, RADIUS));
        boolean[] lens = PackScenes.core(all, PackScenes.mask(ctx, all, ctx.get(NO_LENS), LENS, LENS_RADIUS));
        boolean[] dark = inside(ctx, all.length, DARK);
        int[] noCut = ctx.get(NO_CUT);
        return new double[] {
            PackScenes.luminance(all, plain),
            PackScenes.luminance(all, glow),
            warm(all, glow),
            PackScenes.luminance(all, sorted),
            warm(all, sorted),
            PackScenes.count(plain),
            PackScenes.count(glow),
            PackScenes.count(sorted),
            // the same part of each: the brightest of one that glowed can be its upper edge, lighter in the plain one
            // too
            PackScenes.luminance(off, inside(ctx, all.length, PLAIN)),
            PackScenes.luminance(off, inside(ctx, all.length, GLOW)),
            PackScenes.luminance(off, inside(ctx, all.length, SORTED)),
            PackScenes.count(PackScenes.mask(ctx, ctx.get(CUT_BACK), noCut, CUT, RADIUS)),
            PackScenes.count(PackScenes.mask(ctx, ctx.get(NO_CUT_AGAIN), noCut, CUT, RADIUS)),
            warmth(all, lens) - warmth(off, lens),
            PackScenes.count(lens),
            PackScenes.luminance(all, dark),
            PackScenes.count(dark),
            PackScenes.luminance(ctx.get(CUT_BACK), dark),
            warmth(all, glow) - warmth(off, glow)
        };
    }

    /**
     * Well inside a sphere's outline on the screen, found from where it is and not by taking it away: lit right, it can
     * be the colour of the sky behind it (BSL's night), and then taking it away changes nothing.
     */
    private static boolean[] inside(TestContext ctx, int pixels, String object) {
        MeshRendererBase renderer = PackScenes.renderer(ctx, object);
        ctx.require(object + " is on this side", renderer != null);
        boolean[] everywhere = new boolean[pixels];
        Arrays.fill(everywhere, true);
        // within() reaches 1.25 times the radius and 4 pixels past it: 0.6 keeps to under 0.8 of the outline
        return PackScenes.within(ctx, everywhere, renderer.owner().levelPosition(1f), RADIUS * 0.6);
    }

    private static double warm(int[] frame, boolean[] mask) {
        int warm = 0;
        int pixels = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                pixels++;
                int p = frame[i];
                if (PackScenes.red(p) > PackScenes.blue(p) + 30 && PackScenes.red(p) >= PackScenes.green(p)) {
                    warm++;
                }
            }
        }
        return pixels == 0 ? 0 : (double) warm / pixels;
    }

    /** How far red is over blue, on the mean. */
    private static double warmth(int[] frame, boolean[] mask) {
        double sum = 0;
        int pixels = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                pixels++;
                sum += PackScenes.red(frame[i]) - PackScenes.blue(frame[i]);
            }
        }
        return pixels == 0 ? 0 : sum / pixels;
    }

    private static File unlitMapFile() {
        return new File(Minecraft.getInstance().gameDirectory, UNLIT_MAP_FILE);
    }

    private static void glow(TestContext ctx, String object, Vector4f color) {
        MeshRendererBase renderer = PackScenes.renderer(ctx, object);
        ctx.require(object + " is on this side", renderer != null);
        renderer.setColorParameterValueOnMaterials(BuiltinShaders.EMISSION_COLOR, color);
    }

    private static void sphere(
            ESObject root, String name, float x, float y, float z, String mesh, String material, MeshSortMode sort) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setSortMode(sort);
        root.addChild(child);
    }
}

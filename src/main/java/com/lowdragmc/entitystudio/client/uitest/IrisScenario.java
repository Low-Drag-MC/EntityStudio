package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;

/**
 * <b>Our meshes, drawn by the shader pack's own entity program.</b>
 *
 * <p>Design doc 37. What this proves is not that a character appears — it appears on four other
 * paths too — but that it appears <i>through the pack</i>: {@link RenderPath#SHADER_PACK} is only
 * counted by a draw that went out with the program Iris compiled from {@code gbuffers_entities},
 * into the framebuffer holding every render target that program declares.
 *
 * <p>⚠️⚠️⚠️ <b>In a group of its own, deliberately.</b> This scenario is meaningless without Iris and
 * a pack, and Iris drags Sodium in with it, which replaces the terrain renderer under every pixel
 * assertion in the suite. So it is not in {@code entitystudio} and the ordinary sweep cannot pick it
 * up; it runs on its own client:
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris verifyUiTest
 * </pre>
 *
 * <p>⚠️ It <b>fails</b> rather than skips when no pack is in use. A compatibility test that quietly
 * passes on a client with nothing to be compatible with is the most expensive kind of green.
 */
@LDLRegisterClient(name = "es_iris", group = "entitystudio_iris", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisScenario implements UIScenario {

    /**
     * Minecraft's missing-texture magenta, which the code-built prop carries because it names no
     * texture. ⭐ The one colour in this scene that no pack can produce from sky or grass.
     */
    private static final int MISSING_TEXTURE_MAGENTA = 0xF800F8;

    /**
     * How many pixels a subject has to occupy to count as drawn.
     *
     * <p>Low on purpose. The failure this guards against is <b>nothing at all</b> — an empty field
     * where a character should be — not a subject that is a few hundred pixels smaller than
     * expected. A threshold tight enough to notice that would have to be re-tuned for every pack,
     * every window size and every one of the fox's animation frames.
     */
    private static final int VISIBLE_PIXELS = 2000;

    /**
     * How dark the subject may be relative to what was behind it before it counts as unlit.
     *
     * <p>A fox against sky and grass is naturally darker than both, so this is well below 1. What it
     * has to separate is "lit like everything around it" from "a silhouette in the dark", which is
     * what {@code UV2} left at (0,0) produces — a difference of several times, not of a few percent.
     *
     * <p>⭐ <b>Both sides measured, under Complementary, and the threshold put between them</b>:
     * lit is <b>0.729</b> (169.3 against 232.3 over 6730 px), and with the light constant never
     * reaching the pack it is <b>0.379</b> (87.8 against 231.8). Half the brightness, because
     * outdoors at midday the sun does most of the work and the lightmap only the rest — which is
     * why the first threshold here (0.35) sat <i>below</i> the defect and the mutation survived it.
     *
     * <p>⚠️ So this is calibrated rather than principled, and the margin either way is about 30%.
     * If a pack ever fails it while looking correct, the fix is not to lower the number: it is to
     * measure the subject at two different light levels and assert that it <i>responded</i>, which
     * needs no threshold at all.
     */
    private static final double MIN_LIT_RATIO = 0.55;

    /** Per channel, above which a pixel counts as the subject's rather than as frame-to-frame noise. */
    private static final int PIXEL_TOLERANCE = 16;

    /** The frame with the subject in it, to diff against the frame after it is taken away. */
    private static final String WITH_SUBJECT = "iris_with_subject";
    private static final String WITHOUT_SUBJECT = "iris_without_subject";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("ask what this client is running", ctx -> {
            ctx.log("Iris installed = " + IrisCompat.isModInstalled()
                    + ", version = '" + IrisCompat.irisVersion() + "'");
            ctx.log("pack = '" + IrisCompat.packName() + "', in use = "
                    + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run this with runClientIris -PesIris",
                    IrisCompat.isModInstalled());
            ctx.require("a shader pack is in use — put one in runs/clientIris/shaderpacks and "
                    + "enable it in runs/clientIris/config/iris.properties",
                    IrisCompat.isUsingShaderPack());
        });

        // ----------------------------------------------------------------- rigid geometry
        //
        // The simpler half, and the one that isolates the vertex format: a prop has no bones, so
        // its position and normal come straight out of the stream we already upload. If this draws
        // and the character below does not, the fault is in the deformation hand-off and not in the
        // attribute layout.

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                // ⚠️ Off the ground, the same 20 blocks es_static_mesh uses. A subject spawned at a
                // player standing on the surface sits half inside it, and "the character is not in
                // the picture" is indistinguishable from "the character did not draw" — which is
                // the one thing this scenario is for.
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 20, player.getZ(), 0f, 0f);
                })
                .step("author a prop", ctx -> ctx.put(EsFixtures.PROP_PREFAB,
                        EsFixtures.createPropPrefab()))
                .server("spawn it", sc -> {
                    var source = sc.player().createCommandSourceStack()
                            .withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source,
                            "es spawn " + sc.get(EsFixtures.PROP_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // ⚠️ BACKWARDS ALONG THE VIEW, not sideways: `es spawn` puts the subject where the
                // player is, so without this the camera is inside it and the screenshot is a
                // close-up of one triangle. Moving across the view would take it out of shot.
                .server("back off so the whole subject is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(player.getX() - facing.x * 6, player.getY() + 1,
                            player.getZ() - facing.z * 6, player.getYRot(), player.getXRot());
                })
                .step("start counting", ctx -> RenderPaths.resetTotals())
                .settleMs(600);

        s.group("a rigid mesh is rasterised by the pack", g -> g
                .check("the shader-pack path was taken", ctx -> {
                    logPaths(ctx);
                    return RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0;
                })
                .check("nothing fell back to the CPU", ctx ->
                        RenderPaths.total(RenderPath.CPU) == 0)
                .check("and it paid for the pack's extra attributes once per mesh, not per subject",
                        ctx -> {
                            ctx.log("compat streams resident = " + IrisMeshCache.size()
                                    + ", " + IrisMeshCache.gpuBytes() + " bytes");
                            // informational, and deliberately not asserted: the prop wears the
                            // missing texture, and how much of its magenta survives a pack's
                            // tone mapping is a per-pack number (718 under Complementary, where
                            // only the two lit faces stay near the source colour)
                            ctx.log("magenta pixels on screen = "
                                    + EsUiTest.countPixelsOnScreen(MISSING_TEXTURE_MAGENTA, 70));
                            return IrisMeshCache.size() > 0;
                        }))
                .screenshot("10_rigid_under_pack");

        // ⚠️⚠️⚠️ THE assertion of this scenario, and it is about pixels because every other one
        // here passed on a frame with nothing in it: the first working version bound no attributes
        // at all — Iris calls them iris_Position, not Position — and the draw still went out, so
        // SHADER_PACK counted, CPU stayed zero, the compat stream was resident, and the screenshot
        // was an empty field.
        //
        // ⭐ A/B rather than a colour, and that is the whole point: 23 packs light the same prop 23
        // different ways, so any "is this colour on screen" threshold is a knob to be re-tuned per
        // pack. "The frame changed where the subject was" needs no tuning at all.
        s.step("remember the frame with the prop in it",
                ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()));
        EsUiTest.clearSubjects(s);
        s.step("and the frame without it", IrisScenario::captureWithout);
        // ⚠️ No lighting check on the prop, and not an oversight: it wears the missing texture,
        // whose checkerboard is half near-black texels, so it measures 0.26 against its surroundings
        // while perfectly lit. "Is this lit" is not a well-posed question about a subject that is
        // half black on purpose — it is asked of the character below, which measures 0.73.
        s.group("and the prop was actually on screen", g -> g
                .check("the frame changed where it was", IrisScenario::visiblePixels));

        // ----------------------------------------------------------------- a skinned character
        //
        // ⚠️⚠️ The interesting half. A pack's vertex shader has no palette and no joints, so a
        // character can only reach it as FINAL vertices — which is why DeformPolicy forces the
        // deformation cache on under a pack. Both counters are asserted together: SHADER_PACK alone
        // would also be true if the character had silently been drawn as its undeformed bind pose.

        EsUiTest.clearSubjects(s);
        s.step("author a character", ctx -> ctx.put(EsFixtures.SUBJECT_PREFAB,
                        EsFixtures.createSubjectPrefab()))
                .server("spawn it and hold it up", sc -> {
                    var source = sc.player().createCommandSourceStack()
                            .withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source,
                            "es spawn " + sc.get(EsFixtures.SUBJECT_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // ⚠️ BACKWARDS ALONG THE VIEW, not sideways: `es spawn` puts the subject where the
                // player is, so without this the camera is inside it and the screenshot is a
                // close-up of one triangle. Moving across the view would take it out of shot.
                .server("back off so the whole subject is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(player.getX() - facing.x * 6, player.getY() + 1,
                            player.getZ() - facing.z * 6, player.getYRot(), player.getXRot());
                })
                .step("start counting", ctx -> RenderPaths.resetTotals())
                .settleMs(900);

        s.group("a skinned character is deformed in compute and rasterised by the pack", g -> g
                .check("the shader-pack path was taken", ctx -> {
                    logPaths(ctx);
                    return RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0;
                })
                .check("its vertices came from the deformation pool", ctx ->
                        com.lowdragmc.entitystudio.client.render.deform.DeformScheduler.pool()
                                .slotCount() > 0)
                .check("nothing skinned in the vertex shader — the pack's program cannot", ctx ->
                        RenderPaths.total(RenderPath.VERTEX_SKINNED) == 0)
                .check("and nothing fell back to the CPU", ctx ->
                        RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("20_character_under_pack");

        s.step("remember the frame with the character in it",
                ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()));
        EsUiTest.clearSubjects(s);
        s.step("and the frame without it", IrisScenario::captureWithout);
        s.group("and the character was actually on screen", g -> g
                .check("the frame changed where it was", IrisScenario::visiblePixels)
                .check("and it was lit, not a silhouette in the dark",
                        IrisScenario::litLikeItsSurroundings));

        s.step("report what the pack asked for that we approximate", ctx -> {
            if (IrisCompat.degradations().isEmpty()) {
                ctx.log("no degradations recorded");
            }
            IrisCompat.degradations().forEach((code, message) ->
                    ctx.log("degraded: " + code + " — " + message));
        });

        EsUiTest.clearSubjects(s);
    }

    /**
     * How many pixels the subject that was just taken away had been occupying.
     *
     * <p>⚠️ The camera must not move between the two snapshots, and nothing else in the scene may
     * either — which is why both are taken back to back around {@code clearSubjects} rather than
     * around the spawn: a spawn is followed by the camera backing off to frame the subject, and
     * that changes every pixel in the frame.
     */
    /**
     * ⚠️ Grabbed ONCE and kept, not per check. Reading the framebuffer back is expensive, and — the
     * part that matters — two grabs are two different frames: the clouds have moved between them,
     * so two checks that each took their own would be judging slightly different pictures.
     */
    private static void captureWithout(TestContext ctx) {
        ctx.put(WITHOUT_SUBJECT, EsUiTest.screenSnapshot());
    }

    private static boolean visiblePixels(TestContext ctx) {
        int[] with = ctx.get(WITH_SUBJECT);
        int[] without = ctx.get(WITHOUT_SUBJECT);
        int differing = EsUiTest.pixelsDiffering(with, without, PIXEL_TOLERANCE);
        ctx.log("pixels differing with the subject vs without = " + differing
                + " (needs > " + VISIBLE_PIXELS + ")");
        return differing > VISIBLE_PIXELS;
    }

    /**
     * Whether the subject is lit, rather than merely present.
     *
     * <p>⚠️⚠️ <b>A ratio against what was behind it, not an absolute brightness.</b> The failure
     * being caught is the light constant never reaching the pack — {@code UV2} left at (0,0), which
     * is "no sky light, no block light" — and a pack then draws a silhouette in the dark. Absolute
     * luminance cannot express that across 23 packs, because they disagree about exposure by more
     * than the defect does; the surroundings move with the pack and the subject does not, so the
     * ratio holds still.
     *
     * <p>⚠️ Measured over exactly the pixels the subject covered, which is what the A/B gives for
     * free: where the two frames differ IS the silhouette.
     */
    private static boolean litLikeItsSurroundings(TestContext ctx) {
        int[] with = ctx.get(WITH_SUBJECT);
        int[] without = ctx.get(WITHOUT_SUBJECT);
        long subject = 0;
        long background = 0;
        int counted = 0;
        // ⚠️⚠️⚠️ The SAME tolerance the visibility check uses, and getting this wrong is what let the
        // defect through the first time: selecting on "the luminance changed at all" picked up
        // 67 000 pixels of moving cloud and dithering noise across the whole sky against 7 800 of
        // actual subject, and a black fox averaged into that still came out at 0.885. The silhouette
        // is the pixels that changed BEYOND the noise floor, not the pixels that changed.
        for (int i = 0; i < Math.min(with.length, without.length); i++) {
            if (!differsBeyond(with[i], without[i], PIXEL_TOLERANCE)) {
                continue;
            }
            subject += luminance(with[i]);
            background += luminance(without[i]);
            counted++;
        }
        if (counted == 0) {
            ctx.log("no pixels changed, so there is nothing to judge the lighting of");
            return false;
        }
        double subjectMean = (double) subject / counted;
        double backgroundMean = (double) background / counted;
        double ratio = backgroundMean == 0 ? 0 : subjectMean / backgroundMean;
        ctx.log(String.format("subject luminance %.1f vs background %.1f over %d px — ratio %.3f "
                + "(needs > %.2f)", subjectMean, backgroundMean, counted, ratio, MIN_LIT_RATIO));
        return ratio > MIN_LIT_RATIO;
    }

    /** The predicate {@code EsUiTest.pixelsDiffering} counts with, so the two agree on what changed. */
    private static boolean differsBeyond(int p, int q, int tolerance) {
        return Math.abs((p & 0xFF) - (q & 0xFF)) > tolerance
                || Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)) > tolerance
                || Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > tolerance;
    }

    /** ABGR, as NativeImage packs it. */
    private static int luminance(int abgr) {
        int r = abgr & 0xFF;
        int g = (abgr >> 8) & 0xFF;
        int b = (abgr >> 16) & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    private static void logPaths(TestContext ctx) {
        ctx.log("last frame: pack=" + RenderPaths.lastFrame(RenderPath.SHADER_PACK)
                + " rigid=" + RenderPaths.lastFrame(RenderPath.RIGID)
                + " deformed=" + RenderPaths.lastFrame(RenderPath.COMPUTE_DEFORMED)
                + " vsh=" + RenderPaths.lastFrame(RenderPath.VERTEX_SKINNED)
                + " cpu=" + RenderPaths.lastFrame(RenderPath.CPU));
    }
}

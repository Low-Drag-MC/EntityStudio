package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshCache;
import com.lowdragmc.entitystudio.client.render.iris.IrisMeshData;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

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
@LDLRegisterClient(
        name = "es_iris",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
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

    /**
     * Turns the fox {@code es spawn} just set down, facing its caller, to show the camera its back: {@link
     * #MIN_LIT_RATIO} was measured on its back, and face-on its white chest and dark legs measure about 0.16 lower in
     * every pack.
     */
    private static final String TURN_AWAY =
            "execute as @e[type=es:studio_entity,sort=nearest,limit=1] at @s run tp @s ~ ~ ~ ~180 ~";

    /** Per channel, above which a pixel counts as the subject's rather than as frame-to-frame noise. */
    private static final int PIXEL_TOLERANCE = 16;

    /** The frame with the subject in it, to diff against the frame after it is taken away. */
    private static final String WITH_SUBJECT = "iris_with_subject";

    private static final String WITHOUT_SUBJECT = "iris_without_subject";
    /** Where the subject actually is, so the camera is aimed at it rather than near it. */
    private static final String SUBJECT_POS = "iris_subject_pos";
    /** Counters sampled while the subject is still there — see {@link #captureWith}. */
    private static final String SHADOW_DRAWS = "iris_shadow_draws";

    private static final String SHADOW_ENTRIES = "iris_shadow_entries";

    /** What the batch and the deformation pool held on the GPU while the last character was drawn. */
    private static final String HELD_BYTES = "iris_held_bytes";

    @Override
    public void configure(ScenarioOptions options) {
        // the fox comes from dev-assets
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // before the player is taken home: a prop left behind in an unloaded chunk is a later scenario's subject
        s.teardownServer("the props gone", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("the props' assets out of the library", ctx -> {
            EsFixtures.removeMeshPair(ctx);
            EsFixtures.removeGlassProp(ctx);
        });
        s.step("ask what this client is running", ctx -> {
            ctx.log("Iris installed = " + IrisCompat.isModInstalled() + ", version = '" + IrisCompat.irisVersion()
                    + "'");
            ctx.log("pack = '" + IrisCompat.packName() + "', in use = " + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run this with runClientIris -PesIris", IrisCompat.isModInstalled());
            ctx.require(
                    "a shader pack is in use — put one in runs/clientIris/shaderpacks and "
                            + "enable it in runs/clientIris/config/iris.properties",
                    IrisCompat.isUsingShaderPack());
        });
        // a library seeded with the files alone has no source the character can be built from
        EsUiTest.reimportSources(s);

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
                .step("author a prop", ctx -> ctx.put(EsFixtures.PROP_PREFAB, EsFixtures.createPropPrefab()))
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.PROP_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // ⚠️ BACKWARDS ALONG THE VIEW, not sideways: `es spawn` puts the subject where the
                // player is, so without this the camera is inside it and the screenshot is a
                // close-up of one triangle. Moving across the view would take it out of shot.
                .server("back off so the whole subject is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(
                            player.getX() - facing.x * 6,
                            player.getY() + 1,
                            player.getZ() - facing.z * 6,
                            player.getYRot(),
                            player.getXRot());
                })
                .settleMs(600)
                .step("start counting", ctx -> RenderPaths.resetTotals());

        s.group("a rigid mesh is rasterised by the pack", g -> g.check("the shader-pack path was taken", ctx -> {
                            logPaths(ctx);
                            return RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0;
                        })
                        .check("nothing fell back to the CPU", ctx -> RenderPaths.total(RenderPath.CPU) == 0)
                        .check("and it paid for the pack's extra attributes once per mesh, not per subject", ctx -> {
                            ctx.log("compat streams resident = " + IrisMeshCache.size()
                                    + ", " + IrisMeshCache.gpuBytes() + " bytes"
                                    + ", vertex arrays rebuilt last frame = "
                                    + IrisMeshData.rebuildsLastFrame());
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
        s.step("remember the frame with the prop in it", ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()));
        EsUiTest.clearSubjects(s);
        s.step("and the frame without it", IrisScenario::captureWithout);
        // ⚠️ No lighting check on the prop, and not an oversight: it wears the missing texture,
        // whose checkerboard is half near-black texels, so it measures 0.26 against its surroundings
        // while perfectly lit. "Is this lit" is not a well-posed question about a subject that is
        // half black on purpose — it is asked of the character below, which measures 0.73.
        s.group(
                "and the prop was actually on screen",
                g -> g.check("the frame changed where it was", IrisScenario::visiblePixels));

        // ----------------------------------------------------------------- two meshes, one material
        //
        // One draw takes both (IrisBatch groups by material, not by mesh), each subject reading its own mesh's indices
        // and posed from its own mesh's geometry, both from shared pools. Counted; then the batched frame against the
        // same pair drawn one by one (IrisDrawCall, each mesh's own buffers), which must look the same. Not "each side
        // changed and the gap did not" alone: these two meshes drawn with each other's indices stay inside their own
        // outlines, so only a comparison with the right picture catches it.
        s.step(
                        "author two different meshes in one material",
                        ctx -> ctx.put(EsFixtures.MESH_PAIR_PREFAB, EsFixtures.createMeshPairPrefab()))
                .server("spawn them", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.MESH_PAIR_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("they reach the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .server("back off so both are in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(
                            player.getX() - facing.x * 6,
                            player.getY() + 1,
                            player.getZ() - facing.z * 6,
                            player.getYRot(),
                            player.getXRot());
                });
        PackScenes.waitUntilStill(s, "the pair in shot");
        s.group(
                        "both meshes go out in one draw a pass",
                        g -> g.check("one for the level, and one for the shadow map if it took them", ctx -> {
                            int shadowSubjects = IrisDrawCall.shadowDrawsLastFrame();
                            int levelSections = RenderPaths.lastFrame(RenderPath.SHADER_PACK) - shadowSubjects;
                            int expected = 1 + (shadowSubjects > 0 ? 1 : 0);
                            ctx.log("draws last frame = " + RenderPaths.drawCallsLastFrame()
                                    + ", sections in the level = " + levelSections + ", subjects in the shadow pass = "
                                    + shadowSubjects + " (expects 2 sections in " + expected + " draws)");
                            // both drawn, or one draw says nothing about batching
                            return levelSections == 2 && RenderPaths.drawCallsLastFrame() == expected;
                        }))
                .screenshot("12_two_meshes_one_draw");
        s.step("remember the frame with them in it", ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()))
                // sorted by distance, a subject is drawn on its own with its mesh's own buffers (MeshDrawing)
                .step("have them drawn one by one instead", ctx -> pairRenderers(ctx)
                        .forEach(renderer -> renderer.setSortMode(MeshSortMode.DISTANCE)));
        PackScenes.waitUntilStill(s, "drawn one by one");
        s.group("drawn one by one, the pair looks the same", g -> g.check("they went out one by one", ctx -> {
                    int shadowSubjects = IrisDrawCall.shadowDrawsLastFrame();
                    int expected = 2 + (shadowSubjects > 0 ? 2 : 0);
                    ctx.log("draws last frame = " + RenderPaths.drawCallsLastFrame() + ", subjects in the shadow "
                            + "pass = " + shadowSubjects + " (expects " + expected + " draws)");
                    ctx.put(ONE_BY_ONE, EsUiTest.screenSnapshot());
                    return RenderPaths.drawCallsLastFrame() == expected;
                })
                .check("and the batched frame matches it", IrisScenario::batchedMatchesOneByOne));
        EsUiTest.clearSubjects(s);
        s.step("and the frame without them", IrisScenario::captureWithout);
        s.group(
                "and each was drawn where it stands, nothing between",
                g -> g.check("both sides changed and the band between them did not", IrisScenario::pairInPlace));

        // ----------------------------------------------------------------- an overlay glint
        //
        // A glint is a second program, not a second texture: under a pack it goes through the pack's
        // own glint program (ShaderKey.GLINT, gbuffers_armor_glint), as vanilla's armor glint does —
        // doc 48 §5.7. Counted rather than seen: 23 packs draw a glint 23 ways, and a faint purple
        // shimmer is not a pixel threshold anybody should have to tune per pack.
        s.server("spawn the prop again", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.PROP_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .server("back off so it is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(
                            player.getX() - facing.x * 6,
                            player.getY() + 1,
                            player.getZ() - facing.z * 6,
                            player.getYRot(),
                            player.getXRot());
                })
                .waitUntil("its tree is up", ctx -> propRenderer(ctx) != null)
                .settleMs(900)
                .step("give its renderer the enchantment glint as an overlay", ctx -> propRenderer(ctx)
                        .setOverlayMaterial(RuntimeMaterials.ENCHANT_GLINT, false, 0));
        // Not "the pack has one" first: the program is handed out only while the level is drawn
        // (IrisBridge.entityShader), and every pack has one, as Iris compiles each of its keys from
        // fallback sources when a pack does not
        s.group("the glint goes through the pack's glint program", g -> g.check(
                                "the overlay was drawn with it", ctx -> {
                                    ctx.log("glint draws last frame = " + IrisDrawCall.glintDrawsLastFrame());
                                    return IrisDrawCall.glintDrawsLastFrame() > 0;
                                })
                        .check("over a base the pack drew", ctx -> RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0))
                .screenshot("15_glint_under_pack");

        // ----------------------------------------------------------------- a see-through prop
        //
        // Blended, so it goes out with the pack's translucent program, and after everything opaque in the batch
        // (IrisBatch, doc 37 §8). A/B as the prop above.
        EsUiTest.clearSubjects(s);
        s.step(
                        "author a see-through prop",
                        ctx -> ctx.put(EsFixtures.GLASS_PROP_PREFAB, EsFixtures.createGlassPropPrefab()))
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.GLASS_PROP_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(900)
                .server("back off so it is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(
                            player.getX() - facing.x * 6,
                            player.getY() + 1,
                            player.getZ() - facing.z * 6,
                            player.getYRot(),
                            player.getXRot());
                })
                .step("remember the frame with it", ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()))
                .screenshot("17_see_through_under_pack");
        EsUiTest.clearSubjects(s);
        s.step("and the frame without it", IrisScenario::captureWithout);
        s.group(
                "a see-through prop is drawn too",
                g -> g.check("the frame changed where it was", IrisScenario::visiblePixels));

        // ----------------------------------------------------------------- a skinned character
        //
        // ⚠️⚠️ The interesting half. A pack's vertex shader has no palette and no joints, so a
        // character can only reach it as FINAL vertices — which is why DeformPolicy forces the
        // deformation cache on under a pack. Both counters are asserted together: SHADER_PACK alone
        // would also be true if the character had silently been drawn as its undeformed bind pose.

        EsUiTest.clearSubjects(s);
        s.step("author a character", ctx -> ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()))
                .server("spawn it and hold it up", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.SUBJECT_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    sc.server().getCommands().performPrefixedCommand(source, TURN_AWAY);
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // ⚠️ BACKWARDS ALONG THE VIEW, not sideways: `es spawn` puts the subject where the
                // player is, so without this the camera is inside it and the screenshot is a
                // close-up of one triangle. Moving across the view would take it out of shot.
                .server("back off so the whole subject is in shot", sc -> {
                    var player = sc.player();
                    var facing = player.getLookAngle();
                    player.connection.teleport(
                            player.getX() - facing.x * 6,
                            player.getY() + 1,
                            player.getZ() - facing.z * 6,
                            player.getYRot(),
                            player.getXRot());
                })
                .settleMs(900)
                .step("start counting", ctx -> RenderPaths.resetTotals());

        s.group("a skinned character is deformed in compute and rasterised by the pack", g -> g.check(
                                "the shader-pack path was taken", ctx -> {
                                    logPaths(ctx);
                                    return RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0;
                                })
                        .check(
                                "its vertices came from the deformation pool",
                                ctx -> DeformScheduler.pool().slotCount() > 0)
                        .check(
                                "nothing skinned in the vertex shader — the pack's program cannot",
                                ctx -> RenderPaths.total(RenderPath.VERTEX_SKINNED) == 0)
                        .check("and nothing fell back to the CPU", ctx -> RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("20_character_under_pack");

        s.step("remember the frame with the character in it", ctx -> ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot()));
        EsUiTest.clearSubjects(s);
        s.step("and the frame without it", IrisScenario::captureWithout);
        s.group("and the character was actually on screen", g -> g.check(
                        "the frame changed where it was", IrisScenario::visiblePixels)
                .check("and it was lit, not a silhouette in the dark", IrisScenario::litLikeItsSurroundings));

        // ----------------------------------------------------------------- the shadow map
        //
        // ⚠️⚠️⚠️ This section exists because a claim was made without measuring it. Iris does not
        // fire RenderLevelStageEvent during the shadow pass on NeoForge — true — and the conclusion
        // drawn from that was "so our meshes cast no shadow". Wrong: only the batched flush lives on
        // that event, and under a shader pack batching is off, so every draw comes from the entity
        // renderer instead — which ShadowRenderer DOES call (renderEntities, via
        // EntityRenderDispatcher). Whether a shadow lands is therefore a question about pixels, and
        // it is asked here rather than reasoned about.
        //
        // ⭐ The subject is held in the air and the camera looks DOWN at the ground under it, so the
        // shadow falls on pixels the subject itself does not cover. That separation is the whole
        // design: with the subject overlapping its own shadow, "something changed" cannot tell the
        // two apart.

        s.step(
                        "author a character to cast a shadow",
                        ctx -> ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()))
                // ⚠️ ABSOLUTE positions, computed from where the subject will be. Every earlier
                // section teleports the player relative to where it already was, and by here those
                // offsets have accumulated into a viewpoint nobody chose — the first version of this
                // step framed an empty hillside.
                .server("spawn it and pick a time of day that throws a shadow sideways", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.SUBJECT_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    // ⚠️ Not midday: the sun overhead puts the shadow directly under the subject,
                    // where the subject is drawn too. Mid-morning throws it sideways onto ground
                    // the subject does not cover, which is the only way to see it as its own thing.
                    sc.server().getCommands().performPrefixedCommand(source, "time set 2000");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                // ⚠️⚠️ Framed from where the SUBJECT actually is, read off the entity, not from an
                // offset applied to wherever the player happened to end up. Two versions of this
                // step framed empty hillsides before the position was simply logged and looked at.
                .step("find it, and say where it is", ctx -> {
                    var subject = EsUiTest.studioEntity(ctx);
                    ctx.require("the subject reached the client", subject != null);
                    ctx.log(String.format(
                            "subject at %.2f %.2f %.2f, camera at %.2f %.2f %.2f",
                            subject.getX(),
                            subject.getY(),
                            subject.getZ(),
                            ctx.mc().player.getX(),
                            ctx.mc().player.getY(),
                            ctx.mc().player.getZ()));
                    ctx.put(SUBJECT_POS, new double[] {subject.getX(), subject.getY(), subject.getZ()});
                })
                // ⚠️⚠️ A CONTROL, and the scenario is worth nothing here without it. "Our character
                // casts no shadow" has two completely different causes with one symptom: the pack or
                // the settings have shadows off, or the pack has them on and we are the ones missing
                // from the shadow map. A stone pillar beside the subject separates them in one
                // screenshot — vanilla geometry that Iris shadows without our involvement.
                .server("stand a control pillar beside it", sc -> {
                    double[] at = sc.get(SUBJECT_POS);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    int x = (int) Math.floor(at[0]) + 2;
                    int y = (int) Math.floor(at[1]);
                    int z = (int) Math.floor(at[2]);
                    for (int i = 0; i < 3; i++) {
                        sc.server()
                                .getCommands()
                                .performPrefixedCommand(
                                        source, "setblock " + x + " " + (y + i) + " " + z + " minecraft:stone");
                    }
                })
                // ⚠️ A control on the CONTROL. The first version of the step below framed the subject
                // from above and it came out as a pale triangle rather than a fox, which could mean
                // either "our geometry is wrong here" or "that is what a fox looks like from above".
                // Shooting the identical framing the character section uses — known good — answers
                // which, in the same run, without changing anything else.
                .settleMs(800)
                .server("first, the framing that is known to work", sc -> {
                    double[] at = sc.get(SUBJECT_POS);
                    sc.player().connection.teleport(at[0], at[1] + 1, at[2] - 6, 0f, 0f);
                })
                .screenshot("29_same_subject_known_framing")
                .settleMs(1200)
                .server("stand off from it and look slightly down", sc -> {
                    double[] at = sc.get(SUBJECT_POS);
                    // yaw 0 faces +Z, so standing back along -Z looks straight at it; the pitch is
                    // atan(2 / 6) so the line of sight lands on the subject with ground beyond it
                    sc.player().connection.teleport(at[0], at[1] + 2, at[2] - 6, 0f, 18f);
                })
                .step("remember the frame with it casting", IrisScenario::captureWith)
                .screenshot("30_shadow_under_pack")
                .step(
                        "note what is held for it",
                        ctx -> ctx.put(HELD_BYTES, new long[] {
                            IrisBatch.gpuBytes(), DeformScheduler.pool().bytes()
                        }));

        EsUiTest.clearSubjects(s);
        s.step("and the frame with nothing to cast", IrisScenario::captureWithout)
                .screenshot("31_shadow_gone");

        s.group("the character is in the pack's shadow map", g -> g
                // ⭐ The decisive one, and it is a counter rather than a pixel on purpose: a shadow
                // lands on ground the subject may also cover, in a colour the pack chooses. Whether
                // Iris ASKED US TO DRAW into its shadow map is a fact, and this is it.
                .check("Iris drew us into the shadow map", ctx -> {
                    int shadow = ctx.get(SHADOW_DRAWS);
                    int reached = ctx.get(SHADOW_ENTRIES);
                    ctx.log("while it was there: the shadow pass reached us " + reached + " time(s) and drew "
                            + shadow);
                    ctx.log("pack shadow pass = " + IrisCompat.hasShadowPass()
                            + ", shadow.entities = " + IrisCompat.shadowRendersEntities()
                            + ", entity shadow distance x" + IrisCompat.entityShadowDistanceMul());
                    // ⚠️⚠️ A pack that asks for no entity shadows never calls an entity renderer, so
                    // "we were never asked" and "we declined" are the same zero here. Only the pack
                    // can tell them apart, so the pack is asked.
                    //
                    // ⚠️ It is `shadow.entities`, NOT whether a shadow-entity program exists —
                    // measured: rethinking-voxels reports the program present and the directive off,
                    // because Iris compiles every ShaderKey from fallback sources. The first version
                    // of this branched on the program and would have failed exactly as before.
                    // And a pack with no shadow program at all (Potato) runs no shadow pass, whatever the
                    // directive says.
                    if (!IrisCompat.hasShadowPass() || !IrisCompat.shadowRendersEntities()) {
                        ctx.log("this pack draws no entities into a shadow map — a zero here is "
                                + "its answer, not ours");
                        return reached == 0 && shadow == 0;
                    }
                    return shadow > 0;
                })
                .check("something changed when it was taken away", IrisScenario::visiblePixels));

        s.step("report what the pack asked for that we approximate", ctx -> {
            if (IrisCompat.degradations().isEmpty()) {
                ctx.log("no degradations recorded");
            }
            IrisCompat.degradations().forEach((code, message) -> ctx.log("degraded: " + code + " — " + message));
        });

        EsUiTest.clearSubjects(s);

        // Nothing of ours is drawn any more: the stretches go after 60 frames unasked, the buffers with the last of
        // them, the passes' tables after 30 (doc 79 §6.6). What a shader pack turned off leaves is the same: nothing
        // asks.
        s.timeoutMs(20_000)
                .waitUntil(
                        "what nothing draws any more is given back",
                        ctx -> IrisBatch.residentSubjects() == 0
                                && IrisBatch.gpuBytes() == 0
                                && DeformScheduler.pool().bytes() == 0);
        s.group(
                "the GPU memory goes back once nothing uses it",
                g -> g.check("the batch and the deformation pool had held some while the character was drawn", ctx -> {
                    long[] held = ctx.get(HELD_BYTES);
                    ctx.log("held " + held[0] + " B in the batch, " + held[1] + " B in the deformation pool; now "
                            + IrisBatch.gpuBytes() + " B and "
                            + DeformScheduler.pool().bytes() + " B");
                    return held[0] > 0 && held[1] > 0;
                }));

        // and taken up again from nothing: the pool, the arrays naming it and the passes' tables made afresh
        s.server("the prop once more", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.PROP_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> propRenderer(ctx) != null)
                .timeoutMs(10_000)
                .waitUntil(
                        "drawn through the batch again",
                        ctx -> IrisBatch.residentSubjects() > 0
                                && IrisBatch.gpuBytes() > 0
                                && RenderPaths.lastFrame(RenderPath.SHADER_PACK) > 0);
        EsUiTest.clearSubjects(s);
    }

    /** The spawned prop's renderer on this client, or null while its tree has not arrived. */
    @Nullable
    private static MeshRendererBase propRenderer(TestContext ctx) {
        var entity = EsUiTest.studioEntity(ctx);
        var tree = entity == null ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
        return tree == null ? null : tree.root().getComponentInChildren(MeshRendererBase.class);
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

    /**
     * ⚠️⚠️⚠️ The counters are read <b>here</b>, while the subject is still in the world — not in the
     * check below, which runs after it has been taken away. Reading them there gave "the shadow pass
     * reached us 0 times" and "0 dispatched, 0 skipped", both perfectly true of a frame with nothing
     * in it, and both about to be reported as a defect in the renderer.
     */
    private static void captureWith(TestContext ctx) {
        ctx.put(WITH_SUBJECT, EsUiTest.screenSnapshot());
        ctx.put(SHADOW_DRAWS, IrisDrawCall.shadowDrawsLastFrame());
        ctx.put(SHADOW_ENTRIES, IrisDrawCall.shadowEntriesLastFrame());
        var pool = DeformScheduler.pool();
        ctx.log("with the subject present — shadow pass reached us "
                + IrisDrawCall.shadowEntriesLastFrame() + " time(s), drew "
                + IrisDrawCall.shadowDrawsLastFrame() + "; pool " + pool.used() + " vertices in "
                + pool.slotCount() + " slot(s), " + DeformScheduler.dispatchedLastFrame()
                + " dispatched, " + DeformScheduler.skippedLastFrame() + " skipped");
        logPaths(ctx);
    }

    /**
     * The mesh pair's A/B by columns, over the lower half of the frame only: the pair stands below the camera, and
     * the clouds that move between two snapshots are above the horizon. The pair is centred on the view (spawned where
     * the player stood, who then backed straight off), with five blocks between the two meshes: some 400 pixels at the
     * 85 or so to a block measured at 1920 wide, against a band of 96.
     */
    private static boolean pairInPlace(TestContext ctx) {
        int[] with = ctx.get(WITH_SUBJECT);
        int[] without = ctx.get(WITHOUT_SUBJECT);
        var target = Minecraft.getInstance().getMainRenderTarget();
        int width = target.width;
        int height = target.height;
        if (with.length != width * height || without.length != width * height) {
            ctx.log("snapshots are " + with.length + " / " + without.length + " pixels, the frame " + width + "x"
                    + height);
            return false;
        }
        int band = width / 40;
        int left = 0;
        int right = 0;
        int between = 0;
        for (int y = height / 2; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (!differsBeyond(with[i], without[i], PIXEL_TOLERANCE)) {
                    continue;
                }
                if (x < width / 2 - band) {
                    left++;
                } else if (x >= width / 2 + band) {
                    right++;
                } else {
                    between++;
                }
            }
        }
        ctx.log("pixels changed: left " + left + ", right " + right + ", between " + between + " (needs each side > "
                + PAIR_SIDE_PIXELS + ", between < " + PAIR_GAP_PIXELS + ")");
        return left > PAIR_SIDE_PIXELS && right > PAIR_SIDE_PIXELS && between < PAIR_GAP_PIXELS;
    }

    /** The mesh pair's renderers on this client. */
    private static List<MeshRendererComponent> pairRenderers(TestContext ctx) {
        var entity = EsUiTest.studioEntity(ctx);
        var tree = entity == null ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
        return tree == null
                ? List.of()
                : tree.root().getComponentsInChildren(MeshRendererComponent.class, new ArrayList<>());
    }

    /**
     * The pair batched against the pair drawn one by one, over the lower half of the frame (the clouds above move
     * between the two). The same program draws the same vertices either way; what may differ is an edge pixel or two
     * where the two ways round the positions differently, and a pack's temporal filter.
     *
     * <p>Counted only where a pixel and its eight neighbours all differ: a temporal filter's jitter is a line one pixel
     * wide along every edge and specks over the ground, 965–1329 pixels under photon with the two frames alike
     * everywhere else, while a mesh posed or indexed from the other's is a patch thousands of pixels across, of which
     * this takes off only the rim.
     */
    private static boolean batchedMatchesOneByOne(TestContext ctx) {
        int[] batched = ctx.get(WITH_SUBJECT);
        int[] oneByOne = ctx.get(ONE_BY_ONE);
        int width = Minecraft.getInstance().getMainRenderTarget().width;
        int rows = Math.min(batched.length, oneByOne.length) / width;
        int top = rows / 2;
        boolean[] differs = new boolean[(rows - top) * width];
        int differing = 0;
        for (int y = top; y < rows; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (differsBeyond(batched[i], oneByOne[i], PIXEL_TOLERANCE)) {
                    differs[(y - top) * width + x] = true;
                    differing++;
                }
            }
        }
        int solid = 0;
        for (int y = 1; y < rows - top - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                if (differsAround(differs, width, x, y)) {
                    solid++;
                }
            }
        }
        ctx.log("pixels differing batched vs one by one = " + differing + ", " + solid
                + " of them with every neighbour differing too (needs < " + PAIR_MATCH_PIXELS + ")");
        return solid < PAIR_MATCH_PIXELS;
    }

    private static boolean differsAround(boolean[] differs, int width, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (!differs[(y + dy) * width + x + dx]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static final String ONE_BY_ONE = "iris_one_by_one";

    /** The pyramid alone is some 5 000 pixels; either mesh posed or indexed from the other's is thousands off. */
    private static final int PAIR_MATCH_PIXELS = 500;

    /** A side of the pair is some 9 000 pixels for the cube, 5 000 for the pyramid. */
    private static final int PAIR_SIDE_PIXELS = 1000;

    /** The band between them is sky-free ground, still between two snapshots; a stray triangle is thousands. */
    private static final int PAIR_GAP_PIXELS = 200;

    private static boolean visiblePixels(TestContext ctx) {
        int[] with = ctx.get(WITH_SUBJECT);
        int[] without = ctx.get(WITHOUT_SUBJECT);
        int differing = EsUiTest.pixelsDiffering(with, without, PIXEL_TOLERANCE);
        ctx.log("pixels differing with the subject vs without = " + differing + " (needs > " + VISIBLE_PIXELS + ")");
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
        ctx.log(String.format(
                "subject luminance %.1f vs background %.1f over %d px — ratio %.3f " + "(needs > %.2f)",
                subjectMean, backgroundMean, counted, ratio, MIN_LIT_RATIO));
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

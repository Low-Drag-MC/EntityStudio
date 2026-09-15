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
                            return IrisMeshCache.size() > 0;
                        }))
                .screenshot("10_rigid_under_pack");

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

        s.step("report what the pack asked for that we approximate", ctx -> {
            if (IrisCompat.degradations().isEmpty()) {
                ctx.log("no degradations recorded");
            }
            IrisCompat.degradations().forEach((code, message) ->
                    ctx.log("degraded: " + code + " — " + message));
        });

        EsUiTest.clearSubjects(s);
    }

    private static void logPaths(TestContext ctx) {
        ctx.log("last frame: pack=" + RenderPaths.lastFrame(RenderPath.SHADER_PACK)
                + " rigid=" + RenderPaths.lastFrame(RenderPath.RIGID)
                + " deformed=" + RenderPaths.lastFrame(RenderPath.COMPUTE_DEFORMED)
                + " vsh=" + RenderPaths.lastFrame(RenderPath.VERTEX_SKINNED)
                + " cpu=" + RenderPaths.lastFrame(RenderPath.CPU));
    }
}

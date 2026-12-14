package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.joml.Quaternionf;

/**
 * <b>A health bar under a shader pack</b> — the world-UI half of doc 37.
 *
 * <p>A world UI draws through vanilla's text shader, the one name tags use, so under a pack it is
 * whatever program the pack substitutes for that — and packs disagree about everything that could
 * make it disappear: which gbuffer program it lands in, whether that program is lit, what blend it
 * forces, whether it runs in a deferred pass at all. So the question is only whether it is drawn — and the same for
 * the two other ways into the pack: with a material, as a mesh, and casting a shadow, in its shadow pass.
 *
 * <h2>Measured by A/B, not by colour</h2>
 *
 * <p>{@code es_iris}' method and its reason: a pack tone-maps, grades and lights, so "is bar red on
 * screen" would be a threshold to re-tune per pack. The frame with the bar and the frame with the
 * component switched off are compared instead, and the bar has to account for a region of pixels —
 * which needs no knowledge of what the pack did to its colour.
 *
 * <p>⚠️ In {@code es_iris}' group, for the same reason: meaningless without Iris and a pack, and
 * Sodium under the ordinary sweep would move every pixel assertion in it.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_world_ui verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_world_ui",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisWorldUIScenario implements UIScenario {

    /** Per channel, above which a pixel counts as changed rather than as frame-to-frame noise — {@code es_iris}'. */
    private static final int PIXEL_TOLERANCE = 16;

    /**
     * How many pixels the bar has to account for. Low on purpose, as in {@code es_iris}: what this
     * guards against is nothing at all. In the 1920×1080 window the pack sweep uses, the bar and its
     * label change 7272 pixels under Complementary.
     */
    private static final int VISIBLE_PIXELS = 2000;

    /**
     * How many pixels a four-by-one-and-a-quarter block shadow on the ground has to account for: low, as
     * {@link #VISIBLE_PIXELS} is, against nothing at all.
     */
    private static final int SHADOW_PIXELS = 1000;

    private static final String WITH_UI = "es.iris_world_ui.with";
    private static final String WITHOUT_UI = "es.iris_world_ui.without";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "ui")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("ask what this client is running", ctx -> {
            ctx.log("Iris installed = " + IrisCompat.isModInstalled() + ", pack = '" + IrisCompat.packName()
                    + "', in use = " + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run this with runClientIris -PesIris", IrisCompat.isModInstalled());
            ctx.require(
                    "a shader pack is in use — put one in runs/clientIris/shaderpacks and "
                            + "enable it in runs/clientIris/config/iris.properties",
                    IrisCompat.isUsingShaderPack());
        });
        WorldUIFixture.spawnSubject(s);
        // Both depth settings, because they are two different draws to a pack: through walls, the
        // bar writes no depth; tested against the world, it does.
        measure(s, "through walls", false, "iris_world_ui_see_through");
        measure(s, "against the world", true, "iris_world_ui_depth");
        s.step("draw it with the World UI material", ctx -> component(ctx).setMaterial(MaterialData.WORLD_UI));
        measure(s, "with a material", true, "iris_world_ui_material");
        s.step("back to the built-in drawing", ctx -> component(ctx).setMaterial(""));
        shadow(s);
        WorldUIFixture.cleanUp(s);
    }

    /**
     * Its shadow, both ways it is drawn: a big panel lying flat over the villager's head at noon, so the shadow is a
     * rectangle on the ground before the camera and the panel itself is seen edge-on; the frame with it casting against
     * the frame with it not.
     */
    private static void shadow(ScenarioBuilder s) {
        PackScenes.restoreTimeOnTeardown(s);
        s.server("noon", sc -> {
                    if (sc.get(PackScenes.DAY_TIME) == null) {
                        sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
                    }
                    PackScenes.command(sc, "time set 6000");
                })
                .step("lay the panel flat over its head, four blocks across", ctx -> {
                    WorldUIComponent ui = component(ctx);
                    ui.setFacing(WorldUIFacing.COMPONENT);
                    ui.setPixelsPerBlock(16f);
                    // its front, -z, turned up to the sun
                    ui.owner().transform().rotation(new Quaternionf().rotationX((float) (Math.PI / 2)));
                });
        for (boolean material : new boolean[] {false, true}) {
            String how = material ? "drawn with a material" : "drawn the built-in way";
            s.step("not casting, " + how, ctx -> {
                        WorldUIComponent ui = component(ctx);
                        ui.setMaterial(material ? MaterialData.WORLD_UI : "");
                        ui.setCastShadow(false);
                    })
                    .settleMs(1500)
                    .step("let the pack settle on it", ctx -> {})
                    .step(
                            "remember the frame without its shadow",
                            ctx -> ctx.put(WITHOUT_UI, EsUiTest.screenSnapshot()))
                    .step("cast", ctx -> component(ctx).setCastShadow(true))
                    .settleMs(1500)
                    .step("let the pack settle on the shadow", ctx -> {})
                    .screenshot("iris_world_ui_shadow" + (material ? "_material" : ""))
                    .step("and the frame with it", ctx -> ctx.put(WITH_UI, EsUiTest.screenSnapshot()))
                    .check("its shadow, " + how + ", accounted for a region of the frame", ctx -> {
                        int changed = EsUiTest.pixelsDiffering(ctx.get(WITH_UI), ctx.get(WITHOUT_UI), PIXEL_TOLERANCE);
                        ctx.log("pixels that changed when the panel " + how + " cast its shadow: " + changed
                                + " (pack '" + IrisCompat.packName() + "')");
                        if (!PackScenes.packShadowsEntities()) {
                            // Complementary's every profile turns shadow.entities off, Potato runs no shadow pass:
                            // the villager casts none either, and what changed is the frame's own drift
                            ctx.log("this pack draws no entities into a shadow map: no shadow of it is its answer");
                            return changed < SHADOW_PIXELS;
                        }
                        return changed > SHADOW_PIXELS;
                    });
        }
        s.step("stand the panel back up, casting nothing", ctx -> {
            WorldUIComponent ui = component(ctx);
            ui.setCastShadow(false);
            ui.setMaterial("");
            ui.setPixelsPerBlock(40f);
            ui.setFacing(WorldUIFacing.BILLBOARD);
            ui.owner().transform().rotation(new Quaternionf());
        });
    }

    /** The A/B for one depth setting: the frame with the bar, the frame with the component off. */
    private static void measure(ScenarioBuilder s, String label, boolean depthTest, String screenshot) {
        s.step("draw the bar " + label, ctx -> {
                    WorldUIComponent ui = component(ctx);
                    ui.setDepthTest(depthTest);
                    ui.setEnabled(true);
                })
                // ⚠️ Waits hang off empty steps: settleMs binds to the NEXT step and waits after it.
                .settleMs(1500)
                .step("let the pack settle on it", ctx -> {})
                .screenshot(screenshot)
                .step("remember the frame with the bar", ctx -> ctx.put(WITH_UI, EsUiTest.screenSnapshot()))
                .step("switch the World UI off", ctx -> component(ctx).setEnabled(false))
                .settleMs(600)
                .step("let the frame lose it", ctx -> {})
                .step("and the frame without it", ctx -> ctx.put(WITHOUT_UI, EsUiTest.screenSnapshot()))
                .check("the bar drawn " + label + " accounted for a region of the frame", ctx -> {
                    int changed = EsUiTest.pixelsDiffering(ctx.get(WITH_UI), ctx.get(WITHOUT_UI), PIXEL_TOLERANCE);
                    ctx.log("pixels that changed when the World UI drawn " + label + " was switched off: " + changed
                            + " (pack '" + IrisCompat.packName() + "')");
                    return changed > VISIBLE_PIXELS;
                })
                .step("switch it back on", ctx -> component(ctx).setEnabled(true));
    }

    private static WorldUIComponent component(TestContext ctx) {
        WorldUIComponent ui = WorldUIFixture.component(ctx);
        ctx.require("the client's copy of the component was found", ui != null);
        return ui;
    }
}

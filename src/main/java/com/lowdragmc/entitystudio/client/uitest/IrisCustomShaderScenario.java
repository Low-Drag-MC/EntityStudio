package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisCustomPass;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.ShaderGraphMaterial;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;

/**
 * Verifies Track A native {@code es:unlit} ({@code ShaderKey.TEXT}) and Track B instanced KilaGraph
 * {@code es:shader_graph} ({@code ESShaderGraphResource} built-in {@code hologram_checker}) under Iris shader packs
 * (design doc 75).
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_custom_shader verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_custom_shader",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisCustomShaderScenario implements UIScenario {

    private static final String GRAPH_ID = "hologram_checker";
    private static final String PREFAB_KEY = "custom_shader_prefab";
    private static final String CUSTOM_DRAWS = "custom_draws";
    private static final String CUSTOM_BATCHES = "custom_batches";
    private static final String COMPOSITES = "custom_composites";

    private static final ResourceLocation WHITE_TEX =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_cs_white");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.step("check Iris and pack", ctx -> {
            ctx.log("pack = '" + IrisCompat.packName() + "', in use = " + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run with runClientIris -PesIris", IrisCompat.isModInstalled());
            ctx.require("a shader pack is in use", IrisCompat.isUsingShaderPack());
        });

        s.step("author 4-sphere showcase prefab using ESShaderGraphResource hologram_checker", ctx -> {
            registerSolidTexture(WHITE_TEX, 0xFF_FF_FF_FF);

            String meshRef = CharacterExample.writeAsset(
                    MeshResource.INSTANCE,
                    "CustomShaderSphere",
                    IrisPbrScenario.uvSphere("CustomShaderSphere", 0.85f, 32, 20));

            MaterialData litMat = MaterialData.defaultMaterial("CsLitSphere")
                    .withParam(
                            BuiltinShaders.BASE_COLOR,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE_TEX, false))));

            MaterialData unlitMat = MaterialData.defaultMaterial("CsUnlitSphere")
                    .withShader(BuiltinShaders.UNLIT_ID)
                    .withParam(
                            BuiltinShaders.BASE_COLOR,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE_TEX, false))))
                    .withParam(BuiltinShaders.TINT, MaterialValue.color(1.0f, 0.92f, 0.2f, 1.0f));

            ShaderGraphMaterial graphMat = (ShaderGraphMaterial)
                    new ShaderGraphMaterial(GRAPH_ID).setCastShadow(true).withName("CsGraphSphere");
            String graphMatRef = CharacterExample.writeAsset(MaterialResource.INSTANCE, graphMat.name(), graphMat);

            ESObject root = new ESObject("CustomShaderShowcase");
            addSphere(
                    root,
                    "LitSphere",
                    -3.0f,
                    meshRef,
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, litMat.name(), litMat));
            addSphere(
                    root,
                    "UnlitSphere",
                    -1.0f,
                    meshRef,
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, unlitMat.name(), unlitMat));
            addSphere(root, "GraphSphereA", 1.0f, meshRef, graphMatRef);
            addSphere(root, "GraphSphereB", 3.0f, meshRef, graphMatRef);
            ctx.put(PREFAB_KEY, EsFixtures.writePrefab("CustomShaderShowcase", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn showcase at night", sc -> {
                    var player = sc.player();
                    double x = player.getX();
                    double y = player.getY() + 20;
                    double z = player.getZ();
                    player.connection.teleport(x, y, z, 0f, 0f);
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set 18000");
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + sc.get(PREFAB_KEY));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    player.connection.teleport(x, y + 1.4, z - 6.0, 0f, 6f);
                })
                .waitUntil("showcase reaches client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .step("wait for night exposure to settle", ctx -> {})
                .settleMs(1200)
                .step("record Track B counters", ctx -> {
                    ctx.put(CUSTOM_DRAWS, IrisCustomPass.customDrawsLastFrame());
                    ctx.put(CUSTOM_BATCHES, IrisCustomPass.customBatchesLastFrame());
                    ctx.put(COMPOSITES, IrisCustomPass.compositesLastFrame());
                    ctx.log("shaderPack=" + RenderPaths.lastFrame(RenderPath.SHADER_PACK)
                            + ", customDraws=" + IrisCustomPass.customDrawsLastFrame()
                            + ", customBatches=" + IrisCustomPass.customBatchesLastFrame()
                            + ", composites=" + IrisCustomPass.compositesLastFrame());
                })
                .screenshot("10_custom_shader_night");

        s.group("Track A unlit and Track B instanced KilaGraph Shader Graph work under Iris", g -> g.check(
                        "IrisCustomPass batched both KilaGraph Shader Graph spheres into 1 instanced draw and composited",
                        ctx -> {
                            int draws = ctx.get(CUSTOM_DRAWS);
                            int batches = ctx.get(CUSTOM_BATCHES);
                            int comps = ctx.get(COMPOSITES);
                            return draws == 2 && batches == 1 && comps > 0;
                        })
                .check("es:unlit yellow sphere stays bright at night", ctx -> {
                    int yellowPx = EsUiTest.countPixelsOnScreen(0xFFE830, 90);
                    ctx.log("bright yellow pixels (es:unlit sphere) = " + yellowPx);
                    return yellowPx > 2000;
                })
                .check("KilaGraph Shader Graph renders procedural magenta & cyan pixels under Iris", ctx -> {
                    int[] snap = EsUiTest.screenSnapshot();
                    int magentaPx = 0;
                    int cyanPx = 0;
                    for (int rgb : snap) {
                        int red = (rgb >> 16) & 0xFF;
                        int green = (rgb >> 8) & 0xFF;
                        int blue = rgb & 0xFF;
                        if (red > 150 && blue > 150 && (red - green) > 35 && (blue - green) > 35) {
                            magentaPx++;
                        } else if (green > 150 && blue > 150 && (green - red) > 35 && (blue - red) > 35) {
                            cyanPx++;
                        }
                    }
                    ctx.log("KilaGraph sphere pixels: magenta=" + magentaPx + ", cyan=" + cyanPx);
                    return magentaPx > 1000 && cyanPx > 1000;
                }));

        s.server("switch to daylight for day screenshot", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set 2000");
                })
                .step("wait for day lighting", ctx -> {})
                .settleMs(1000)
                .screenshot("20_custom_shader_day");

        EsUiTest.clearSubjects(s);
    }

    private static void addSphere(ESObject root, String name, float x, String meshRef, String matRef) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, 0.9f, 0f);
        var renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(meshRef);
        renderer.setMaterials(new String[] {matRef});
        root.addChild(child);
    }

    private static void registerSolidTexture(ResourceLocation id, int abgr) {
        NativeImage image = new NativeImage(4, 4, true);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                image.setPixelRGBA(x, y, abgr);
            }
        }
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
    }
}

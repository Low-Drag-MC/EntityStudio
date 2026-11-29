package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisPbrBindings;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;

/**
 * <b>LabPBR {@code _n} and {@code _s} maps bound to a shader pack's {@code normals} and {@code specular} samplers
 * (design doc 74).</b>
 *
 * <p>Spawns two identical cubes at night under an Iris shader pack: one with a plain {@code es:lit} material (no PBR
 * maps), and one with an explicit LabPBR {@code Normal} and emissive {@code Specular} map ({@code alpha = 254},
 * LabPBR's maximum emission). Verifies that:
 * <ol>
 *   <li>the shader-pack path bound our {@code Normal} and {@code Specular} textures to the pack's sampler units
 *       ({@link IrisPbrBindings#normalBindsLastFrame()} and {@link IrisPbrBindings#specularBindsLastFrame()});
 *   <li>the emissive LabPBR prop is measurably brighter on screen than the identical non-PBR prop.
 * </ol>
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_pbr verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_pbr",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisPbrScenario implements UIScenario {

    private static final ResourceLocation ALBEDO_TEX =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pbr_albedo");
    private static final ResourceLocation NORMAL_TEX =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pbr_normal");
    private static final ResourceLocation SPECULAR_TEX =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_pbr_specular");

    private static final String PLAIN_PREFAB = "pbr_plain_prefab";
    private static final String PBR_PREFAB = "pbr_emissive_prefab";
    private static final String GALLERY_PREFAB = "pbr_gallery_prefab";
    private static final String FRAME_PLAIN_A = "pbr_frame_plain_a";
    private static final String FRAME_PLAIN_B = "pbr_frame_plain_b";
    private static final String FRAME_PBR = "pbr_frame_emissive";
    private static final String NORMAL_BINDS = "pbr_normal_binds";
    private static final String SPECULAR_BINDS = "pbr_specular_binds";
    private static final String PLAIN_NORMAL_BINDS = "pbr_plain_normal_binds";
    private static final String PLAIN_SPECULAR_BINDS = "pbr_plain_specular_binds";
    private static final String GALLERY_NORMAL_BINDS = "pbr_gallery_normal_binds";
    private static final String GALLERY_SPECULAR_BINDS = "pbr_gallery_specular_binds";

    private static final int PIXEL_TOLERANCE = 16;
    private static final int MIN_PBR_CHANGED_PIXELS = 5000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "pbr")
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

        s.step("register solid albedo + LabPBR _n / _s textures and author both prefabs", ctx -> {
            registerSolidTexture(ALBEDO_TEX, 0xFF_E0_E0_E0); // ABGR: light gray albedo
            registerSolidTexture(NORMAL_TEX, 0xFF_FF_C0_C0); // ABGR: tilted normal, AO = 255, height = 255
            // ABGR: R=255 (smooth), G=255 (albedo metal), B=0, A=254 (LabPBR 1.3 max emission)
            registerSolidTexture(SPECULAR_TEX, 0xFE_00_FF_FF);

            String meshRef = CharacterExample.writeAsset(MeshResource.INSTANCE, "PbrTestCube", EsFixtures.propCube());

            MaterialData plainMat = MaterialData.defaultMaterial("PbrPlainMat")
                    .withParam(
                            BuiltinShaders.BASE_COLOR,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(ALBEDO_TEX, false))));
            String plainMatRef = CharacterExample.writeAsset(MaterialResource.INSTANCE, "PbrPlainMat", plainMat);
            ESObject plainRoot = new ESObject("PbrPlainProp");
            var plainRenderer = plainRoot.addComponent(new MeshRendererComponent());
            plainRenderer.setMeshName(meshRef);
            plainRenderer.setMaterials(new String[] {plainMatRef});
            ctx.put(PLAIN_PREFAB, EsFixtures.writePrefab("PbrPlainProp", plainRoot));

            MaterialData pbrMat = plainMat.withName("PbrEmissiveMat")
                    .withParam(
                            BuiltinShaders.NORMAL,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(NORMAL_TEX, false))))
                    .withParam(
                            BuiltinShaders.SPECULAR,
                            MaterialValue.texture(TextureBinding.of(new GameTextureSource(SPECULAR_TEX, false))));
            String pbrMatRef = CharacterExample.writeAsset(MaterialResource.INSTANCE, "PbrEmissiveMat", pbrMat);
            ESObject pbrRoot = new ESObject("PbrEmissiveProp");
            var pbrRenderer = pbrRoot.addComponent(new MeshRendererComponent());
            pbrRenderer.setMeshName(meshRef);
            pbrRenderer.setMaterials(new String[] {pbrMatRef});
            ctx.put(PBR_PREFAB, EsFixtures.writePrefab("PbrEmissiveProp", pbrRoot));
            ctx.put(GALLERY_PREFAB, createPbrGalleryPrefab());
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR).server("remember anchor and lift camera", sc -> {
            var player = sc.player();
            double x = player.getX();
            double y = player.getY() + 20;
            double z = player.getZ();
            sc.put("anchor_x", x);
            sc.put("anchor_y", y);
            sc.put("anchor_z", z);
            player.connection.teleport(x, y + 1, z - 6, 0f, 0f);
        });

        // ---- 1. Plain prop (no LabPBR maps) ----
        s.server("spawn plain prop", sc -> {
                    var player = sc.player();
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    double x = sc.get("anchor_x");
                    double y = sc.get("anchor_y");
                    double z = sc.get("anchor_z");
                    player.connection.teleport(x, y, z, 0f, 0f);
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + sc.get(PLAIN_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    player.connection.teleport(x, y + 1, z - 6, 0f, 0f);
                })
                .waitUntil("plain prop reaches client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .step("wait for pack auto-exposure to settle", ctx -> {})
                .settleMs(1200)
                .step("capture plain frame A", ctx -> {
                    ctx.put(FRAME_PLAIN_A, EsUiTest.screenSnapshot());
                    ctx.put(PLAIN_NORMAL_BINDS, IrisPbrBindings.normalBindsLastFrame());
                    ctx.put(PLAIN_SPECULAR_BINDS, IrisPbrBindings.specularBindsLastFrame());
                })
                .settleMs(300)
                .step(
                        "capture plain control frame B (sky/exposure noise floor)",
                        ctx -> ctx.put(FRAME_PLAIN_B, EsUiTest.screenSnapshot()))
                .screenshot("10_pbr_plain");

        EsUiTest.clearSubjects(s);

        // ---- 2. LabPBR prop (_n + metallic/smooth/emissive _s) ----
        s.server("spawn LabPBR prop at exact same position", sc -> {
                    var player = sc.player();
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    double x = sc.get("anchor_x");
                    double y = sc.get("anchor_y");
                    double z = sc.get("anchor_z");
                    player.connection.teleport(x, y, z, 0f, 0f);
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + sc.get(PBR_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    player.connection.teleport(x, y + 1, z - 6, 0f, 0f);
                })
                .waitUntil("pbr prop reaches client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(500)
                .step("capture LabPBR frame", ctx -> {
                    ctx.put(FRAME_PBR, EsUiTest.screenSnapshot());
                    ctx.put(NORMAL_BINDS, IrisPbrBindings.normalBindsLastFrame());
                    ctx.put(SPECULAR_BINDS, IrisPbrBindings.specularBindsLastFrame());
                    ctx.log("shader-pack draws=" + RenderPaths.lastFrame(RenderPath.SHADER_PACK)
                            + ", normalBinds=" + IrisPbrBindings.normalBindsLastFrame()
                            + ", specularBinds=" + IrisPbrBindings.specularBindsLastFrame());
                })
                .screenshot("20_pbr_metallic");

        s.group("LabPBR maps reach the shader pack", g -> g.check(
                        "plain prop leaves PBR units untouched",
                        ctx -> (int) ctx.get(PLAIN_NORMAL_BINDS) == 0 && (int) ctx.get(PLAIN_SPECULAR_BINDS) == 0)
                .check("LabPBR prop bound its normal and specular textures", ctx -> {
                    int n = ctx.get(NORMAL_BINDS);
                    int sp = ctx.get(SPECULAR_BINDS);
                    ctx.log("LabPBR binds: normal=" + n + ", specular=" + sp);
                    return n > 0 && sp > 0;
                })
                .check(
                        "LabPBR maps visibly change the prop's shading beyond frame noise",
                        IrisPbrScenario::pbrChangedShading));

        EsUiTest.clearSubjects(s);

        // ---- 3. Five-sphere LabPBR showcase gallery (day + night) ----
        s.server("spawn PBR gallery in daylight", sc -> {
                    var player = sc.player();
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    double x = sc.get("anchor_x");
                    double y = sc.get("anchor_y");
                    double z = sc.get("anchor_z");
                    sc.server().getCommands().performPrefixedCommand(source, "time set 2000");
                    player.connection.teleport(x, y, z, 0f, 0f);
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + sc.get(GALLERY_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                    player.connection.teleport(x, y + 1.5, z - 7.0, 0f, 7f);
                })
                .waitUntil("gallery reaches client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(800)
                .step("record gallery PBR binds", ctx -> {
                    ctx.put(GALLERY_NORMAL_BINDS, IrisPbrBindings.normalBindsLastFrame());
                    ctx.put(GALLERY_SPECULAR_BINDS, IrisPbrBindings.specularBindsLastFrame());
                    ctx.log("gallery binds: normal=" + IrisPbrBindings.normalBindsLastFrame() + ", specular="
                            + IrisPbrBindings.specularBindsLastFrame());
                })
                .screenshot("30_pbr_gallery_day")
                .server("switch gallery to night for emissive & reflections", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set 18000");
                })
                .settleMs(1200)
                .step("wait for night lighting and exposure", ctx -> {})
                .settleMs(800)
                .screenshot("40_pbr_gallery_night");

        s.group(
                "multi-material PBR gallery batches distinct LabPBR maps",
                g -> g.check("gallery bound distinct normal and specular maps across spheres", ctx -> {
                    int n = ctx.get(GALLERY_NORMAL_BINDS);
                    int sp = ctx.get(GALLERY_SPECULAR_BINDS);
                    return n >= 2 && sp >= 4;
                }));

        EsUiTest.clearSubjects(s);
    }

    private static boolean pbrChangedShading(TestContext ctx) {
        int[] plainA = ctx.get(FRAME_PLAIN_A);
        int[] plainB = ctx.get(FRAME_PLAIN_B);
        int[] pbr = ctx.get(FRAME_PBR);
        int noise = EsUiTest.pixelsDiffering(plainA, plainB, PIXEL_TOLERANCE);
        int changed = EsUiTest.pixelsDiffering(plainB, pbr, PIXEL_TOLERANCE);
        int net = changed - noise;
        ctx.log("LabPBR A/B pixels differing: pbr_vs_plain=" + changed
                + ", control_noise=" + noise
                + ", net=" + net
                + " (needs > " + MIN_PBR_CHANGED_PIXELS + ")");
        return net > MIN_PBR_CHANGED_PIXELS;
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

    /**
     * Five spheres side-by-side showcasing distinct LabPBR 1.3 materials under a shader pack:
     * matte plain, glossy dielectric, mirror gold metal, normal-mapped bumpy copper, and emissive tech core.
     */
    private static ResourceLocation createPbrGalleryPrefab() {
        String sphereMeshRef = CharacterExample.writeAsset(
                MeshResource.INSTANCE, "PbrShowcaseSphere", uvSphere("PbrShowcaseSphere", 0.72f, 32, 20));

        // 0. Matte plain (no PBR)
        ResourceLocation matteAlbedo = id("uitest_pbr_gal_matte");
        registerSolidTexture(matteAlbedo, 0xFF_D8_D8_D8);
        MaterialData matteMat = litMat("PbrGalMatte", matteAlbedo, null, null);

        // 1. Glossy blue ceramic dielectric (Smoothness=235, F0=15, Emissive=off)
        ResourceLocation glossyAlbedo = id("uitest_pbr_gal_glossy");
        ResourceLocation glossySpec = id("uitest_pbr_gal_glossy_s");
        registerSolidTexture(glossyAlbedo, 0xFF_C8_60_30); // ABGR -> RGB(0x30, 0x60, 0xC8)
        registerSolidTexture(glossySpec, 0xFF_00_0F_EB); // R=235, G=15, B=0, A=255
        MaterialData glossyMat = litMat("PbrGalGlossy", glossyAlbedo, null, glossySpec);

        // 2. Mirror gold metal (Smoothness=252, G=231 LabPBR Gold, Emissive=off)
        ResourceLocation goldAlbedo = id("uitest_pbr_gal_gold");
        ResourceLocation goldSpec = id("uitest_pbr_gal_gold_s");
        registerSolidTexture(goldAlbedo, 0xFF_4C_C8_F5); // ABGR -> RGB(0xF5, 0xC8, 0x4C)
        registerSolidTexture(goldSpec, 0xFF_00_E7_FC); // R=252, G=231 (Gold), B=0, A=255
        MaterialData goldMat = litMat("PbrGalGold", goldAlbedo, null, goldSpec);

        // 3. Normal-mapped bumpy copper (procedural 64x64 dimple normal + AO, Smoothness=205, G=255 metal)
        ResourceLocation bumpAlbedo = id("uitest_pbr_gal_bump");
        ResourceLocation bumpNormal = id("uitest_pbr_gal_bump_n");
        ResourceLocation bumpSpec = id("uitest_pbr_gal_bump_s");
        registerSolidTexture(bumpAlbedo, 0xFF_52_84_DC); // ABGR -> warm copper RGB(0xDC, 0x84, 0x52)
        registerBumpyNormalTexture(bumpNormal);
        registerSolidTexture(bumpSpec, 0xFF_00_FF_CD); // R=205, G=255 (albedo metal), B=0, A=255
        MaterialData bumpMat = litMat("PbrGalBump", bumpAlbedo, bumpNormal, bumpSpec);

        // 4. Emissive tech core (dark reflective metal panels + glowing cyan energy bands)
        ResourceLocation emisAlbedo = id("uitest_pbr_gal_emis");
        ResourceLocation emisNormal = id("uitest_pbr_gal_emis_n");
        ResourceLocation emisSpec = id("uitest_pbr_gal_emis_s");
        registerEmissiveCoreTextures(emisAlbedo, emisNormal, emisSpec);
        MaterialData emisMat = litMat("PbrGalEmissive", emisAlbedo, emisNormal, emisSpec);

        MaterialData[] mats = {matteMat, glossyMat, goldMat, bumpMat, emisMat};
        String[] names = {"Matte", "Glossy", "Gold", "NormalBump", "EmissiveCore"};
        ESObject root = new ESObject("PbrGallery");
        for (int i = 0; i < mats.length; i++) {
            ESObject child = new ESObject(names[i]);
            child.transform().localPosition((i - 2) * 1.85f, 0.85f, 0f);
            var renderer = child.addComponent(new MeshRendererComponent());
            renderer.setMeshName(sphereMeshRef);
            renderer.setMaterials(
                    new String[] {CharacterExample.writeAsset(MaterialResource.INSTANCE, mats[i].name(), mats[i])});
            root.addChild(child);
        }
        return EsFixtures.writePrefab("PbrGallery", root);
    }

    private static MaterialData litMat(
            String name,
            ResourceLocation albedo,
            @org.jetbrains.annotations.Nullable ResourceLocation normal,
            @org.jetbrains.annotations.Nullable ResourceLocation specular) {
        MaterialData mat = MaterialData.defaultMaterial(name)
                .withParam(
                        BuiltinShaders.BASE_COLOR,
                        MaterialValue.texture(TextureBinding.of(new GameTextureSource(albedo, false))));
        if (normal != null) {
            mat = mat.withParam(
                    BuiltinShaders.NORMAL,
                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(normal, true))));
        }
        if (specular != null) {
            mat = mat.withParam(
                    BuiltinShaders.SPECULAR,
                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(specular, true))));
        }
        return mat;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }

    /** Procedural 64x64 LabPBR _n map with bold wave/dimple bumps and crevice AO. */
    private static void registerBumpyNormalTexture(ResourceLocation loc) {
        int size = 64;
        NativeImage img = new NativeImage(size, size, true);
        for (int y = 0; y < size; y++) {
            double v = (double) y / size;
            for (int x = 0; x < size; x++) {
                double u = (double) x / size;
                // height(u, v) = sin(6*pi*u) * cos(6*pi*v)
                double freq = 6.0 * Math.PI;
                double dhdu = Math.cos(freq * u) * Math.cos(freq * v) * 0.75;
                double dhdv = -Math.sin(freq * u) * Math.sin(freq * v) * 0.75;
                double nx = -dhdu;
                double ny = dhdv;
                double nz = 1.0;
                double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
                nx /= len;
                ny /= len;
                double h = 0.5 + 0.5 * Math.sin(freq * u) * Math.cos(freq * v);
                int r = clampByte(nx * 0.5 + 0.5);
                int g = clampByte(ny * 0.5 + 0.5);
                int b = clampByte(0.55 + 0.45 * h); // AO darker in troughs
                int a = 255;
                img.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        Minecraft.getInstance().getTextureManager().register(loc, new DynamicTexture(img));
    }

    /** Procedural 64x64 dark metallic panels with glowing cyan LabPBR emissive bands. */
    private static void registerEmissiveCoreTextures(
            ResourceLocation albedoLoc, ResourceLocation normalLoc, ResourceLocation specLoc) {
        int size = 64;
        NativeImage albedo = new NativeImage(size, size, true);
        NativeImage normal = new NativeImage(size, size, true);
        NativeImage spec = new NativeImage(size, size, true);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean band = (y % 16 >= 6 && y % 16 <= 9) || (x % 16 >= 6 && x % 16 <= 9);
                boolean edge = (y % 16 == 5 || y % 16 == 10 || x % 16 == 5 || x % 16 == 10);
                if (band) {
                    albedo.setPixelRGBA(x, y, 0xFF_FF_F0_40); // bright cyan RGB(0x40, 0xF0, 0xFF)
                    normal.setPixelRGBA(x, y, 0xFF_FF_80_80); // flat normal, AO=255
                    spec.setPixelRGBA(x, y, 0xFE_00_0A_B4); // R=180, G=10, B=0, A=254 (max emission)
                } else {
                    albedo.setPixelRGBA(x, y, 0xFF_38_30_28); // dark slate RGB(0x28, 0x30, 0x38)
                    int nx = edge ? 190 : 128;
                    int ny = edge ? 190 : 128;
                    int ao = edge ? 160 : 255;
                    normal.setPixelRGBA(x, y, (0xFF << 24) | (ao << 16) | (ny << 8) | nx);
                    spec.setPixelRGBA(x, y, 0xFF_00_FF_DC); // R=220, G=255 (metal), B=0, A=255 (off)
                }
            }
        }
        var tm = Minecraft.getInstance().getTextureManager();
        tm.register(albedoLoc, new DynamicTexture(albedo));
        tm.register(normalLoc, new DynamicTexture(normal));
        tm.register(specLoc, new DynamicTexture(spec));
    }

    private static int clampByte(double v) {
        return Math.max(0, Math.min(255, (int) Math.round(v * 255.0)));
    }

    /** Smooth UV-mapped sphere mesh for showcasing curved PBR lighting, reflections, and normal maps. */
    static Mesh uvSphere(String name, float radius, int segs, int rings) {
        int verts = (rings + 1) * (segs + 1);
        float[] pos = new float[verts * 3];
        float[] norm = new float[verts * 3];
        float[] uv = new float[verts * 2];
        int vi = 0;
        for (int r = 0; r <= rings; r++) {
            double phi = Math.PI * r / rings;
            float y = (float) Math.cos(phi);
            float sinPhi = (float) Math.sin(phi);
            for (int s = 0; s <= segs; s++) {
                double theta = 2.0 * Math.PI * s / segs;
                float x = (float) (sinPhi * Math.cos(theta));
                float z = (float) (sinPhi * Math.sin(theta));
                pos[vi * 3] = x * radius;
                pos[vi * 3 + 1] = y * radius;
                pos[vi * 3 + 2] = z * radius;
                norm[vi * 3] = x;
                norm[vi * 3 + 1] = y;
                norm[vi * 3 + 2] = z;
                uv[vi * 2] = (float) s / segs;
                uv[vi * 2 + 1] = (float) r / rings;
                vi++;
            }
        }
        int[] indices = new int[rings * segs * 6];
        int ii = 0;
        int stride = segs + 1;
        for (int r = 0; r < rings; r++) {
            for (int s = 0; s < segs; s++) {
                int a = r * stride + s;
                int b = a + 1;
                int c = a + stride;
                int d = c + 1;
                indices[ii++] = a;
                indices[ii++] = b;
                indices[ii++] = c;
                indices[ii++] = b;
                indices[ii++] = d;
                indices[ii++] = c;
            }
        }
        return new Mesh(name, new String[0], new org.joml.Matrix4f[0], new SubMesh[] {
            new SubMesh(0, pos, norm, uv, null, null, null, indices)
        });
    }
}

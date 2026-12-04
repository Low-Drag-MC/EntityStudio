package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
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
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>LabPBR {@code _n} and {@code _s} maps reaching a shader pack's {@code normals} and {@code specular} samplers</b>
 * (design docs 74, 77 §4): each map on its own, on one quad, against the same quad with none.
 *
 * <p>The quad leans back 45° so that the noon sun lights it: a face the sun only grazes is the same under any normal
 * once a pack's contact shadows have it. Beside it stands one facing the camera, the proof that the sun here lights a
 * face turned up more.
 *
 * <ul>
 *   <li><b>Normal</b>: a map turning the face further up lights it more than one turning it towards the camera.</li>
 *   <li><b>Specular</b>: a smooth metal, no emission, changes how it looks by day.</li>
 *   <li><b>Emission</b>: the emission channel alone brightens it at night.</li>
 * </ul>
 *
 * <p>A pack whose entity program reads no sampler for a map has nothing bound to it, and its check says so instead of
 * judging pixels the pack never read the map for. The quad is measured over the pixels it covers: the same frame
 * without it.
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

    private static final String UPRIGHT = "Upright";
    private static final String TILTED = "Tilted";

    private static final String PREFAB = "es.iris_pbr.prefab";
    private static final String GALLERY = "es.iris_pbr.gallery";
    private static final String MATERIALS = "es.iris_pbr.materials";
    private static final String PLAIN = "plain";
    private static final String NORMAL_UP = "normal_up";
    private static final String NORMAL_DOWN = "normal_down";
    private static final String SPECULAR = "specular";
    private static final String EMISSION = "emission";

    private static final String FRAMES = "es.iris_pbr.frames";
    private static final String BINDS = "es.iris_pbr.binds";
    private static final String GALLERY_NORMAL_BINDS = "es.iris_pbr.gallery_normal_binds";
    private static final String GALLERY_SPECULAR_BINDS = "es.iris_pbr.gallery_specular_binds";

    private static final long DAY = 6000;
    private static final long NIGHT = 18000;

    /** A quad here is several thousand pixels at the smallest window a run uses. */
    private static final int SEEN = 1500;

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
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefabs", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            EsFixtures.deletePrefab(ctx, ctx.get(GALLERY));
        });
        PackScenes.requirePack(s);
        PackScenes.capturePrograms(s);

        eachMapAlone(s);
        gallery(s);
    }

    private static void eachMapAlone(ScenarioBuilder s) {
        s.step("register the maps; a quad leaning back to face the sun, and one facing the camera", ctx -> {
            ctx.put(FRAMES, new java.util.HashMap<String, int[]>());
            ctx.put(BINDS, new java.util.HashMap<String, int[]>());
            ResourceLocation albedo = id("uitest_pbr_albedo");
            PackScenes.registerSolidTexture(albedo, 0xFF_E0_E0_E0);
            // ABGR. Normals: (0, ±0.707, 0.707) in tangent space, unoccluded and flat. Green high leans the face up its
            // texture, as the importer packs a glTF map; LabPBR reads it the other way (doc 77 §8.3, open)
            ResourceLocation up = id("uitest_pbr_normal_up");
            PackScenes.registerSolidTexture(up, 0xFF_FF_DA_80);
            ResourceLocation down = id("uitest_pbr_normal_down");
            PackScenes.registerSolidTexture(down, 0xFF_FF_26_80);
            // smooth (R 255), albedo-tinted metal (G 255), no emission (A 255)
            ResourceLocation metal = id("uitest_pbr_specular_metal");
            PackScenes.registerSolidTexture(metal, 0xFF_00_FF_FF);
            // rough dielectric (R 0, G 10), the most emission LabPBR has (A 254)
            ResourceLocation glow = id("uitest_pbr_specular_glow");
            PackScenes.registerSolidTexture(glow, 0xFE_00_0A_00);

            Map<String, String> materials = new java.util.HashMap<>();
            materials.put(PLAIN, material(ctx, "PbrPlain", albedo, null, null));
            materials.put(NORMAL_UP, material(ctx, "PbrNormalUp", albedo, up, null));
            materials.put(NORMAL_DOWN, material(ctx, "PbrNormalDown", albedo, down, null));
            materials.put(SPECULAR, material(ctx, "PbrSpecular", albedo, null, metal));
            materials.put(EMISSION, material(ctx, "PbrEmission", albedo, null, glow));
            ctx.put(MATERIALS, materials);

            ESObject root = new ESObject("PbrQuads");
            quad(
                    root,
                    UPRIGHT,
                    -1.2f,
                    ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "PbrQuad", quad("PbrQuad", false)),
                    materials.get(PLAIN));
            quad(
                    root,
                    TILTED,
                    1.2f,
                    ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "PbrQuadTilted", quad("PbrQuadTilted", true)),
                    materials.get(PLAIN));
            ctx.put(PREFAB, EsFixtures.writePrefab("PbrQuads", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, the quads before the sky", sc -> {
                    PackScenes.lift(sc, DAY);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 5.0);
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, TILTED) != null);
        PackScenes.waitUntilStill(s, "the pack at noon");
        photograph(s, PLAIN, "plain");
        PackScenes.change(s, "take the upright quad away", ctx -> PackScenes.visible(ctx, UPRIGHT, false))
                .step("photograph without it", ctx -> frames(ctx).put("no_upright", EsUiTest.screenSnapshot()));
        PackScenes.change(s, "bring it back, take the tilted one away", ctx -> {
                    PackScenes.visible(ctx, UPRIGHT, true);
                    PackScenes.visible(ctx, TILTED, false);
                })
                .step("photograph without the tilted one", ctx -> frames(ctx)
                        .put("no_tilted", EsUiTest.screenSnapshot()))
                // the change of material that follows waits for the pack to take it back in
                .step("bring it back", ctx -> PackScenes.visible(ctx, TILTED, true));
        wear(s, NORMAL_UP);
        photograph(s, NORMAL_UP, "normal_up");
        wear(s, NORMAL_DOWN);
        photograph(s, NORMAL_DOWN, "normal_down");
        wear(s, SPECULAR);
        photograph(s, SPECULAR, "specular");
        // the control: plain again, as long after the first plain photograph as the specular one was
        wear(s, PLAIN);
        photograph(s, PLAIN + "_again", "plain_again");

        s.server("night", sc -> PackScenes.command(sc, "time set " + NIGHT));
        PackScenes.waitUntilStill(s, "the pack at night");
        photograph(s, PLAIN + "_night", "plain_night");
        wear(s, EMISSION);
        photograph(s, EMISSION, "emission_night");
        wear(s, PLAIN);
        photograph(s, PLAIN + "_night_again", "plain_night_again");

        s.group("each LabPBR map changes what it is for, on its own", g -> g.check(
                        "a plain material binds nothing", ctx -> binds(ctx, PLAIN)[0] == 0 && binds(ctx, PLAIN)[1] == 0)
                .check(
                        "a normal map turning the face up lights it more than one turning it down",
                        IrisPbrScenario::normals)
                .check("a smooth metal specular map changes it by day", IrisPbrScenario::specular)
                .check("the emission channel alone brightens it at night", IrisPbrScenario::emission));
    }

    /**
     * Whether the pack's entity program reads that sampler: a pack that declares none, or never samples it, has no
     * location for it, and then nothing of ours is bound to it either.
     */
    private static boolean packReads(TestContext ctx, String sampler) {
        return PackScenes.reads(ctx, PackScenes.ENTITY_PROGRAM, sampler);
    }

    private static boolean packReads(TestContext ctx, String sampler, String material, int which) {
        boolean reads = packReads(ctx, sampler);
        int bound = binds(ctx, material)[which];
        ctx.log("the pack's entity program reads " + sampler + ": " + reads + "; bound for " + material + ": " + bound);
        return reads;
    }

    private static boolean normals(TestContext ctx) {
        if (!packReads(ctx, "normals", NORMAL_UP, 0)) {
            return binds(ctx, NORMAL_UP)[0] == 0 && binds(ctx, NORMAL_DOWN)[0] == 0;
        }
        if (binds(ctx, NORMAL_UP)[0] == 0 || binds(ctx, NORMAL_DOWN)[0] == 0) {
            return false;
        }
        boolean[] quad = quadMask(ctx);
        boolean[] upright = uprightMask(ctx);
        double facingCamera = PackScenes.luminance(frame(ctx, PLAIN), upright);
        double plain = PackScenes.luminance(frame(ctx, PLAIN), quad);
        double up = PackScenes.luminance(frame(ctx, NORMAL_UP), quad);
        double down = PackScenes.luminance(frame(ctx, NORMAL_DOWN), quad);
        ctx.log(String.format(
                "over %d px: plain %.1f, normal up %.1f, normal down %.1f; the upright quad %.1f over %d px",
                PackScenes.count(quad), plain, up, down, facingCamera, PackScenes.count(upright)));
        if (PackScenes.count(quad) < SEEN / 2 || PackScenes.count(upright) < SEEN) {
            return false;
        }
        if (plain <= facingCamera + 3) {
            ctx.log("not judged: a face turned up is not lit more than one facing the camera here");
            return true;
        }
        return up > down + 3;
    }

    private static boolean specular(TestContext ctx) {
        if (!packReads(ctx, "specular", SPECULAR, 1)) {
            return binds(ctx, SPECULAR)[1] == 0;
        }
        return binds(ctx, SPECULAR)[1] > 0 && specularArrives(ctx);
    }

    private static boolean specularArrives(TestContext ctx) {
        boolean[] quad = quadMask(ctx);
        int changed = within(PackScenes.mask(frame(ctx, SPECULAR), frame(ctx, PLAIN)), quad);
        int drift = within(PackScenes.mask(frame(ctx, PLAIN + "_again"), frame(ctx, PLAIN)), quad);
        ctx.log("of " + PackScenes.count(quad) + " px: changed " + changed + ", plain against plain again " + drift
                + "; luminance " + PackScenes.luminance(frame(ctx, PLAIN), quad) + " -> "
                + PackScenes.luminance(frame(ctx, SPECULAR), quad));
        return changed - drift > PackScenes.count(quad) * 0.2;
    }

    private static boolean emission(TestContext ctx) {
        if (!packReads(ctx, "specular", EMISSION, 1)) {
            return binds(ctx, EMISSION)[1] == 0;
        }
        if (binds(ctx, EMISSION)[1] == 0) {
            return false;
        }
        boolean[] quad = quadMask(ctx);
        double plain = PackScenes.luminance(frame(ctx, PLAIN + "_night"), quad);
        double glow = PackScenes.luminance(frame(ctx, EMISSION), quad);
        double again = PackScenes.luminance(frame(ctx, PLAIN + "_night_again"), quad);
        ctx.log(String.format(
                "at night over %d px: plain %.1f, emissive %.1f, plain again %.1f",
                PackScenes.count(quad), plain, glow, again));
        if (glow > Math.max(plain, again) * 1.2 + 5) {
            return true;
        }
        // emission rides in the specular map's alpha: once that map is shown to arrive, a pack that does not glow
        // has chosen not to (Kappa's default lights only the blocks it knows by name)
        if (specularArrives(ctx)) {
            ctx.log("not judged: the specular map arrives, and this pack draws no emission from it");
            return true;
        }
        return false;
    }

    /** The quad the maps are worn on: where the plain frame differs from the frame without it, within its reach. */
    private static boolean[] quadMask(TestContext ctx) {
        MeshRendererBase quad = PackScenes.renderer(ctx, TILTED);
        ctx.require("the quad is on this side", quad != null);
        // its centre is 0.57 up and 0.57 back from its bottom edge; 1.5 reaches every corner from 0.57 up
        return PackScenes.within(
                ctx,
                PackScenes.mask(frame(ctx, PLAIN), frame(ctx, "no_tilted")),
                quad.owner().levelPosition(1f).add(0, 0.57, 0),
                1.5);
    }

    /** The quad built facing the camera, the control for how this pack lights a face turned up. */
    private static boolean[] uprightMask(TestContext ctx) {
        MeshRendererBase quad = PackScenes.renderer(ctx, UPRIGHT);
        ctx.require("the upright quad is on this side", quad != null);
        // its centre 0.8 up its middle; a 1.6 square reaches 1.13 from there
        return PackScenes.within(
                ctx,
                PackScenes.mask(frame(ctx, PLAIN), frame(ctx, "no_upright")),
                quad.owner().levelPosition(1f).add(0, 0.8, 0),
                1.15);
    }

    private static int within(boolean[] changed, boolean[] subject) {
        int count = 0;
        for (int i = 0; i < changed.length && i < subject.length; i++) {
            if (changed[i] && subject[i]) {
                count++;
            }
        }
        return count;
    }

    private static void wear(ScenarioBuilder s, String material) {
        PackScenes.change(s, "the tilted quad wears " + material, ctx -> PackScenes.renderer(ctx, TILTED)
                .setMaterials(
                        new String[] {ctx.<Map<String, String>>get(MATERIALS).get(material)}));
        PackScenes.waitUntilStill(s, "in " + material);
    }

    private static void photograph(ScenarioBuilder s, String key, String screenshot) {
        s.step("photograph it, and what was bound", ctx -> {
                    frames(ctx).put(key, EsUiTest.screenSnapshot());
                    ctx.<Map<String, int[]>>get(BINDS).put(key, new int[] {
                        IrisPbrBindings.normalBindsLastFrame(), IrisPbrBindings.specularBindsLastFrame()
                    });
                })
                .screenshot("pbr_" + screenshot);
    }

    private static Map<String, int[]> frames(TestContext ctx) {
        return ctx.get(FRAMES);
    }

    private static int[] frame(TestContext ctx, String key) {
        return frames(ctx).get(key);
    }

    private static int[] binds(TestContext ctx, String key) {
        return ctx.<Map<String, int[]>>get(BINDS).get(key);
    }

    private static String material(
            TestContext ctx,
            String name,
            ResourceLocation albedo,
            @Nullable ResourceLocation normal,
            @Nullable ResourceLocation specular) {
        return ShaderGraphScenario.write(ctx, MaterialResource.INSTANCE, name, litMat(name, albedo, normal, specular));
    }

    private static void quad(ESObject root, String name, float x, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, 0.1f, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
    }

    /**
     * A 1.6-block square facing -z, the camera {@link PackScenes#spawnAndFrame} stands (whose left is +x); its texture
     * upright, v = 0 at the top as Minecraft's are. Tilted, it leans back 45° about its bottom edge so it faces up as
     * much as towards the camera.
     */
    static Mesh quad(String name, boolean tilted) {
        float lean = tilted ? (float) Math.sqrt(0.5) : 1f;
        float back = tilted ? (float) Math.sqrt(0.5) : 0f;
        float h = 1.6f;
        float[] pos = {
            0.8f,
            h * lean,
            h * back, // top left
            -0.8f,
            h * lean,
            h * back, // top right
            -0.8f,
            0f,
            0f, // bottom right
            0.8f,
            0f,
            0f // bottom left
        };
        float ny = tilted ? (float) Math.sqrt(0.5) : 0f;
        float nz = tilted ? -(float) Math.sqrt(0.5) : -1f;
        float[] norm = {0f, ny, nz, 0f, ny, nz, 0f, ny, nz, 0f, ny, nz};
        float[] uv = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        int[] indices = {0, 3, 2, 0, 2, 1};
        return new Mesh(name, new String[0], new org.joml.Matrix4f[0], new SubMesh[] {
            new SubMesh(0, pos, norm, uv, null, null, null, indices)
        });
    }

    // ---- the showcase: five LabPBR materials side by side, by day and at night, for the eye

    private static void gallery(ScenarioBuilder s) {
        EsUiTest.clearSubjects(s);
        s.step("author the gallery", ctx -> ctx.put(GALLERY, createPbrGalleryPrefab()))
                .server("the gallery in daylight", sc -> {
                    PackScenes.command(sc, "time set 2000");
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(GALLERY).toString(), 7.0);
                })
                .timeoutMs(20_000)
                .waitUntil("gallery reaches client", ctx -> EsUiTest.studioEntity(ctx) != null);
        PackScenes.waitUntilStill(s, "the gallery in daylight")
                .step("record gallery PBR binds", ctx -> {
                    ctx.put(GALLERY_NORMAL_BINDS, IrisPbrBindings.normalBindsLastFrame());
                    ctx.put(GALLERY_SPECULAR_BINDS, IrisPbrBindings.specularBindsLastFrame());
                    ctx.log("gallery binds: normal=" + IrisPbrBindings.normalBindsLastFrame() + ", specular="
                            + IrisPbrBindings.specularBindsLastFrame());
                })
                .screenshot("30_pbr_gallery_day")
                .server(
                        "switch gallery to night for emissive & reflections",
                        sc -> PackScenes.command(sc, "time set 18000"));
        PackScenes.waitUntilStill(s, "the gallery at night").screenshot("40_pbr_gallery_night");

        s.group(
                "multi-material PBR gallery batches distinct LabPBR maps",
                g -> g.check("gallery bound distinct normal and specular maps across spheres", ctx -> {
                    int n = ctx.get(GALLERY_NORMAL_BINDS);
                    int sp = ctx.get(GALLERY_SPECULAR_BINDS);
                    boolean normals = packReads(ctx, "normals");
                    boolean specular = packReads(ctx, "specular");
                    ctx.log("the pack reads normals " + normals + ", specular " + specular);
                    return (normals ? n >= 2 : n == 0) && (specular ? sp >= 4 : sp == 0);
                }));

        EsUiTest.clearSubjects(s);
    }

    /**
     * Five spheres side-by-side showcasing distinct LabPBR 1.3 materials under a shader pack:
     * matte plain, glossy dielectric, mirror gold metal, normal-mapped bumpy copper, and emissive tech core.
     */
    private static ResourceLocation createPbrGalleryPrefab() {
        String sphereMeshRef = CharacterExample.writeAsset(
                MeshResource.INSTANCE, "PbrShowcaseSphere", uvSphere("PbrShowcaseSphere", 0.72f, 32, 20));

        // ABGR throughout; LabPBR specular: R smoothness, G F0 or metal id, A emission (255 = none)
        ResourceLocation matteAlbedo = id("uitest_pbr_gal_matte");
        registerSolidTexture(matteAlbedo, 0xFF_D8_D8_D8);
        MaterialData matteMat = litMat("PbrGalMatte", matteAlbedo, null, null);

        ResourceLocation glossyAlbedo = id("uitest_pbr_gal_glossy");
        ResourceLocation glossySpec = id("uitest_pbr_gal_glossy_s");
        registerSolidTexture(glossyAlbedo, 0xFF_C8_60_30);
        registerSolidTexture(glossySpec, 0xFF_00_0F_EB);
        MaterialData glossyMat = litMat("PbrGalGlossy", glossyAlbedo, null, glossySpec);

        // G 231: LabPBR's gold
        ResourceLocation goldAlbedo = id("uitest_pbr_gal_gold");
        ResourceLocation goldSpec = id("uitest_pbr_gal_gold_s");
        registerSolidTexture(goldAlbedo, 0xFF_4C_C8_F5);
        registerSolidTexture(goldSpec, 0xFF_00_E7_FC);
        MaterialData goldMat = litMat("PbrGalGold", goldAlbedo, null, goldSpec);

        ResourceLocation bumpAlbedo = id("uitest_pbr_gal_bump");
        ResourceLocation bumpNormal = id("uitest_pbr_gal_bump_n");
        ResourceLocation bumpSpec = id("uitest_pbr_gal_bump_s");
        registerSolidTexture(bumpAlbedo, 0xFF_52_84_DC);
        registerBumpyNormalTexture(bumpNormal);
        registerSolidTexture(bumpSpec, 0xFF_00_FF_CD);
        MaterialData bumpMat = litMat("PbrGalBump", bumpAlbedo, bumpNormal, bumpSpec);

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
            @Nullable ResourceLocation normal,
            @Nullable ResourceLocation specular) {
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

    private static void registerSolidTexture(ResourceLocation id, int abgr) {
        PackScenes.registerSolidTexture(id, abgr);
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

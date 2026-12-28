package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * <b>A block's texture out of its atlas, under every shader pack in the folder</b>: a material naming the sprite looks as
 * one naming the texture's own file does, where some packs showed the whole atlas (design doc 85). Drawn in one go, one
 * by one, cut out, see-through, glowing, and three to a mesh.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_atlas_sprite verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_atlas_sprite",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisAtlasSpriteScenario implements UIScenario {

    /** A plate, by what its material is and where it hangs. */
    private enum Plate {
        OPAQUE(2.7f, 0f, false, material -> material, "tnt_side"),
        CUTOUT(0.9f, 0f, false, material -> material.withBlend(BlendMode.CUTOUT), "poppy"),
        GLOWS(-0.9f, 0f, false, material -> material, "glowstone"),
        /** Its map says nothing of it glows, black where some packs would paint it. */
        DARK_GLOW(3.6f, 1.8f, false, material -> material, "tnt_side"),
        THREE(-2.7f, 0f, false, material -> material, "furnace_front", "tnt_side", "bookshelf"),
        BLENDS(1.8f, 1.8f, false, Plate::blending, "crafting_table_front"),
        SORTED(0f, 1.8f, true, Plate::blending, "tnt_side"),
        SORTED_THREE(-1.8f, 1.8f, true, material -> material, "tnt_side", "crafting_table_front", "bookshelf");

        final float x;
        final float y;
        final boolean sorted;
        final UnaryOperator<MaterialData> as;
        final String[] blocks;

        Plate(float x, float y, boolean sorted, UnaryOperator<MaterialData> as, String... blocks) {
            this.x = x;
            this.y = y;
            this.sorted = sorted;
            this.as = as;
            this.blocks = blocks;
        }

        private static MaterialData blending(MaterialData material) {
            return material.withBlend(BlendMode.TRANSLUCENT)
                    .withCutoff(0f)
                    .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 1f, 1f, 0.8f));
        }

        /** The block whose texture is the plate's map of what glows. */
        @Nullable
        String glowMap() {
            return switch (this) {
                case GLOWS -> "glowstone";
                case DARK_GLOW -> "black_concrete";
                default -> null;
            };
        }
    }

    /** What the plates' materials name. */
    private enum From {
        SPRITE,
        FILE,
        /** The file of another block's: what a plate showing the wrong texture looks like. */
        OTHER
    }

    private static final String PACK_WAS = "es.iris_atlas_sprite.pack";
    private static final String PREFAB = "es.iris_atlas_sprite.prefab";
    private static final String OTHER_BLOCK = "diamond_ore";
    private static final float SIZE = 1.6f;
    /** Within a plate whichever way: what of it is compared. */
    private static final double RADIUS = 0.55;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the pack back, and the prefab gone", ctx -> {
            if (ctx.get(PACK_WAS) != null) {
                IrisFarVisibilityScenario.OfIris.use(ctx.get(PACK_WAS));
            }
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
        });

        s.step("each plate three times over", ctx -> {
            ctx.put(PACK_WAS, IrisCompat.packName());
            String one = IrisGraphSurfaceScenario.mesh(ctx, "AtlasPlate", plate(1));
            String three = IrisGraphSurfaceScenario.mesh(ctx, "AtlasPlateOfThree", plate(3));
            ESObject root = new ESObject("AtlasSprites");
            for (Plate plate : Plate.values()) {
                for (From from : From.values()) {
                    root.addChild(made(ctx, plate, from, plate.blocks.length == 1 ? one : three));
                }
            }
            ctx.put(PREFAB, EsFixtures.writePrefab("AtlasSprites", root));
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon", sc -> {
                    PackScenes.lift(sc, 6000);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 5.5);
                })
                .timeoutMs(20_000)
                .waitUntil(
                        "they reach the client",
                        ctx -> PackScenes.renderer(ctx, name(Plate.OPAQUE, From.SPRITE)) != null);
        for (String pack : IrisCompat.isModInstalled() ? IrisFarVisibilityScenario.OfIris.packs() : List.<String>of()) {
            under(s, pack);
        }
        EsUiTest.clearSubjects(s);
    }

    private static void under(ScenarioBuilder s, String pack) {
        s.step("turn to " + pack, ctx -> {
            if (!pack.equals(IrisCompat.packName())) {
                IrisFarVisibilityScenario.OfIris.use(pack);
            }
            only(ctx, From.FILE);
        });
        s.timeoutMs(60_000)
                .waitUntil(
                        pack + " draws the level",
                        ctx -> pack.equals(IrisCompat.packName())
                                && IrisCompat.isUsingShaderPack()
                                && ctx.attempt() > 20);
        PackScenes.waitUntilStill(s, pack);
        for (From from : From.values()) {
            PackScenes.change(s, pack + ": those of " + from, ctx -> only(ctx, from))
                    .screenshot(pack.replaceAll("[^A-Za-z0-9]+", "_").toLowerCase(Locale.ROOT) + "_"
                            + from.name().toLowerCase(Locale.ROOT))
                    .step("keep the picture", ctx -> ctx.put(key(from), EsUiTest.screenSnapshot()));
        }
        for (Plate plate : Plate.values()) {
            s.check("⭐ " + pack + ": " + plate + " is the block's texture", ctx -> {
                double sprite = differs(ctx, plate, From.SPRITE);
                double other = differs(ctx, plate, From.OTHER);
                ctx.log(String.format(
                        Locale.ROOT,
                        "%s, %s: %.3f of it is not as the texture's own file, of another block's %.3f",
                        pack,
                        plate,
                        sprite,
                        other));
                return other > 0.2 && sprite < other / 10;
            });
        }
    }

    /** How much of a plate is not as with the texture's own file. */
    private static double differs(TestContext ctx, Plate plate, From from) {
        int[] file = ctx.get(key(From.FILE));
        boolean[] all = new boolean[file.length];
        Arrays.fill(all, true);
        Vec3 centre = PackScenes.renderer(ctx, name(plate, From.FILE)).owner().levelPosition(1f);
        boolean[] looked = PackScenes.within(ctx, all, centre, RADIUS);
        boolean[] changed = PackScenes.within(ctx, PackScenes.mask(file, ctx.get(key(from))), centre, RADIUS);
        return PackScenes.count(changed) / (double) PackScenes.count(looked);
    }

    private static void only(TestContext ctx, From shown) {
        for (Plate plate : Plate.values()) {
            for (From from : From.values()) {
                PackScenes.visible(ctx, name(plate, from), from == shown);
            }
        }
    }

    private static ESObject made(TestContext ctx, Plate plate, From from, String mesh) {
        String name = name(plate, from);
        String[] materials = new String[plate.blocks.length];
        for (int i = 0; i < materials.length; i++) {
            // the middle one of three from its file whichever: a mesh with some UVs its own and some a sprite's
            boolean sprite = from == From.SPRITE && i != 1;
            MaterialData material = MaterialData.defaultMaterial("")
                    .withParam(
                            BuiltinShaders.BASE_COLOR,
                            texture(from == From.OTHER ? OTHER_BLOCK : plate.blocks[i], sprite));
            if (plate.glowMap() != null) {
                material = material.withParam(
                                BuiltinShaders.EMISSION,
                                texture(from == From.OTHER ? OTHER_BLOCK : plate.glowMap(), sprite))
                        .withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(1f, 1f, 1f, 1f));
            }
            materials[i] = IrisGraphSurfaceScenario.material(ctx, "Atlas" + name + i, plate.as.apply(material));
        }
        ESObject object = new ESObject(name);
        object.transform().localPosition(plate.x, plate.y, 0f);
        object.transform().localScale().set(SIZE, SIZE, SIZE);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(materials);
        renderer.setSortMode(plate.sorted ? MeshSortMode.DISTANCE : MeshSortMode.NONE);
        return object;
    }

    private static MaterialValue texture(String name, boolean sprite) {
        ResourceLocation block = ResourceLocation.withDefaultNamespace("block/" + name);
        return MaterialValue.texture(TextureBinding.of(
                sprite
                        ? new AtlasSpriteSource(TextureAtlas.LOCATION_BLOCKS, block)
                        : new GameTextureSource(block.withPath(path -> "textures/" + path + ".png"), false)));
    }

    /** A unit square facing the camera, to the north, cut upright into so many parts, each a whole texture wide. */
    private static Mesh plate(int parts) {
        SubMesh[] submeshes = new SubMesh[parts];
        for (int i = 0; i < parts; i++) {
            float left = 0.5f - i / (float) parts;
            float right = 0.5f - (i + 1) / (float) parts;
            submeshes[i] = new SubMesh(
                    i,
                    new float[] {left, -0.5f, 0, right, -0.5f, 0, right, 0.5f, 0, left, 0.5f, 0},
                    new float[] {0, 0, -1, 0, 0, -1, 0, 0, -1, 0, 0, -1},
                    new float[] {0, 1, 1, 1, 1, 0, 0, 0},
                    null,
                    null,
                    null,
                    new int[] {0, 1, 2, 0, 2, 3});
        }
        return new Mesh("AtlasPlate" + parts, new String[0], new Matrix4f[0], submeshes);
    }

    private static String name(Plate plate, From from) {
        return plate + "_" + from;
    }

    private static String key(From from) {
        return "es.iris_atlas_sprite." + from;
    }
}

package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.entitystudio.core.material.UnknownMaterial;
import com.lowdragmc.entitystudio.core.material.UnknownTextureSource;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.ShaderGraphMaterial;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The material system's registries (design doc 48): kinds of texture source, kinds of material, and
 * shaders are registered, not named — and what an asset says about a kind it does not know survives a
 * save.
 *
 * <p>GameTests because a configured source and a configured material are written by LDLib2's
 * reflective serializer, which needs the accessor registry, and an armor material carries an
 * {@code ItemStack}, which needs the item registry. None of them registers the built-ins itself: that
 * the mod's own setup did is part of what they are checking.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MaterialExtensibilityGameTest {

    private static final String BATCH = "material_extensibility";

    private MaterialExtensibilityGameTest() {}

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBuiltInKindsAreRegisteredLikeAnyOther(GameTestHelper helper) {
        for (String id : List.of("es:player_skin", "es:world_ui", "es:white", "es:game_texture", "es:atlas_sprite")) {
            assertTrue(helper, "texture source " + id + " is registered", TextureSourceTypes.byId(id) != null);
        }
        assertTrue(helper, "the shader kind is registered", MaterialTypes.byId("es:shader") == MaterialTypes.SHADER);
        assertTrue(
                helper,
                "the armor kind is registered",
                MaterialTypes.byId("es:equipped_armor") == EquippedArmorMaterial.TYPE);
        assertTrue(
                helper,
                "the shader_graph kind is registered",
                MaterialTypes.byId("es:shader_graph") == ShaderGraphMaterial.TYPE);
        for (String id : List.of(
                BuiltinShaders.LIT_ID, BuiltinShaders.UNLIT_ID, BuiltinShaders.LIT_DECAL_ID, BuiltinShaders.GLINT_ID)) {
            assertTrue(helper, "shader " + id + " is registered", Shaders.byId(id) != null);
        }
        helper.succeed();
    }

    /**
     * Every kind of ours has its display name in both languages. The keys are made from the ids at runtime
     * ({@code langKey()}), so the lang coverage test, which reads keys written in the code, cannot see them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void everyKindOfOursIsNamedInBothLanguages(GameTestHelper helper) {
        List<String> keys = new ArrayList<>();
        TextureSourceTypes.all().forEach(type -> {
            if (type.id().startsWith("es:")) {
                keys.add(type.langKey());
            }
        });
        MaterialTypes.all().forEach(type -> {
            if (type.id().startsWith("es:")) {
                keys.add(type.langKey());
            }
        });
        Shaders.all().forEach(shader -> {
            if (shader.id().startsWith("es:")) {
                keys.add(shader.langKey());
            }
        });
        for (String language : List.of("en_us", "zh_cn")) {
            JsonObject lang = langFile(helper, language);
            for (String key : keys) {
                assertTrue(helper, language + " names " + key, lang.has(key));
            }
            for (String param : List.of(BuiltinShaders.NORMAL, BuiltinShaders.SPECULAR)) {
                assertTrue(helper, language + " names param " + param, lang.has("es.material.param." + param));
                assertTrue(
                        helper,
                        language + " has tip for param " + param,
                        lang.has("es.material.param." + param + ".tip"));
            }
        }
        helper.succeed();
    }

    private static JsonObject langFile(GameTestHelper helper, String language) {
        String path = "/assets/" + EntityStudio.MODID + "/lang/" + language + ".json";
        try (var in = MaterialExtensibilityGameTest.class.getResourceAsStream(path)) {
            assertTrue(helper, path + " is on the classpath", in != null);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Registering the same one again is nothing; another under a taken id is refused, not silently ignored. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTakenIdIsRefusedToAnotherKind(GameTestHelper helper) {
        assertTrue(
                helper,
                "the same source type again is the same",
                TextureSourceTypes.register(GameTextureSource.TYPE) == GameTextureSource.TYPE);
        assertTrue(
                helper,
                "the same material kind again is the same",
                MaterialTypes.register(EquippedArmorMaterial.TYPE) == EquippedArmorMaterial.TYPE);
        assertTrue(
                helper,
                "the same shader again is the same",
                Shaders.register(BuiltinShaders.LIT) == BuiltinShaders.LIT);
        assertThrows(
                helper,
                "another source type under es:game_texture",
                () -> TextureSourceTypes.register(TextureSourceType.of("es:game_texture", GameTextureSource::new)));
        assertThrows(
                helper,
                "another material kind under es:equipped_armor",
                () -> MaterialTypes.register(MaterialType.of(
                        "es:equipped_armor",
                        MaterialData.class,
                        (name, tag) -> MaterialData.defaultMaterial(name),
                        material -> new CompoundTag())));
        assertThrows(
                helper,
                "another shader under es:lit",
                () -> Shaders.register(
                        new ShaderDescription(BuiltinShaders.LIT_ID, List.of(), BuiltinShaders.LIT.defaults())));
        assertTrue(
                helper,
                "and the registered ones are untouched",
                TextureSourceTypes.byId("es:game_texture") == GameTextureSource.TYPE
                        && Shaders.byId(BuiltinShaders.LIT_ID) == BuiltinShaders.LIT);
        helper.succeed();
    }

    /** A configured source is a value: its settings make the binding, and they survive the file. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aConfiguredSourceRoundTripsAsAValue(GameTestHelper helper) {
        ResourceLocation diamond = ResourceLocation.withDefaultNamespace("textures/models/armor/diamond_layer_1.png");
        TextureBinding game = TextureBinding.of(new GameTextureSource(diamond));
        TextureBinding blurred = TextureBinding.of(new GameTextureSource(diamond, true));
        TextureBinding sprite = TextureBinding.of(new AtlasSpriteSource(
                ResourceLocation.withDefaultNamespace("textures/atlas/armor_trims.png"),
                ResourceLocation.withDefaultNamespace("trims/models/armor/coast_iron")));
        assertEq(
                helper,
                "two bindings of the same settings are equal",
                game,
                TextureBinding.of(new GameTextureSource(diamond)));
        assertTrue(
                helper,
                "and of another location are not",
                !game.equals(TextureBinding.of(new GameTextureSource(
                        ResourceLocation.withDefaultNamespace("textures/models/armor/iron_layer_1.png")))));
        assertTrue(helper, "nor of another filter", !game.equals(blurred));

        MaterialData material = MaterialData.defaultMaterial("armor")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(blurred))
                .withParam(BuiltinShaders.EMISSION, MaterialValue.texture(sprite));
        MaterialData back = (MaterialData) MaterialCodec.read(MaterialCodec.write(material));
        assertEq(helper, "the material reads back equal", material, back);
        assertTrue(
                helper,
                "as a game texture with its location and its filter",
                back.baseColor().source() instanceof GameTextureSource source
                        && source.location().equals(diamond)
                        && source.blur());
        assertTrue(
                helper,
                "and an atlas sprite with its sprite",
                back.emission().source() instanceof AtlasSpriteSource source
                        && source.sprite().getPath().equals("trims/models/armor/coast_iron"));
        assertTrue(
                helper,
                "a built-in with no settings is a source too",
                TextureBinding.PLAYER_SKIN.isSourceOf(BuiltinTextureSources.PLAYER_SKIN));
        helper.succeed();
    }

    /** A kind this build lacks — an add-on not installed — keeps what the asset said through a save. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUnknownKindKeepsItsSettings(GameTestHelper helper) {
        CompoundTag config = new CompoundTag();
        config.putString("camera", "spy_cam");
        MaterialData material = MaterialData.defaultMaterial("screen")
                .withParam(
                        BuiltinShaders.BASE_COLOR,
                        MaterialValue.texture(TextureBinding.source("othermod:camera_view", config)));
        assertTrue(
                helper,
                "an unregistered source reads as unknown",
                material.baseColor().source() instanceof UnknownTextureSource);
        MaterialData back = (MaterialData) MaterialCodec.read(MaterialCodec.write(material));
        assertEq(
                helper,
                "and writes back what it read",
                "spy_cam",
                back.baseColor().sourceConfig().getString("camera"));
        assertEq(
                helper,
                "under its own id",
                "othermod:camera_view",
                back.baseColor().sourceId());

        CompoundTag settings = new CompoundTag();
        settings.putInt("frames", 12);
        CompoundTag file = MaterialCodec.write(new UnknownMaterial("flipbook", "othermod:flipbook", settings));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "an unregistered material kind reads as unknown", read instanceof UnknownMaterial);
        assertEq(helper, "and writes back the same file", file, MaterialCodec.write(read));
        helper.succeed();
    }

    /** Every setting off its default, so a setting the file loses reads back as the default and fails. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anArmorMaterialRoundTripsItsSettings(GameTestHelper helper) {
        ItemStack leggings = new ItemStack(Items.DIAMOND_LEGGINGS);
        EquippedArmorMaterial armor = ((EquippedArmorMaterial)
                        new EquippedArmorMaterial(ArmorSlot.LEGS).withName("my_legs"))
                .withPreviewItem(leggings)
                .withShowTrim(false)
                .withShowGlint(false);
        CompoundTag file = MaterialCodec.write(armor);
        assertEq(helper, "it says its kind", "es:equipped_armor", file.getString("type"));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "and reads back as that kind", read instanceof EquippedArmorMaterial);
        EquippedArmorMaterial back = (EquippedArmorMaterial) read;
        assertEq(helper, "name", "my_legs", back.name());
        assertEq(helper, "slot", ArmorSlot.LEGS, back.slot());
        assertTrue(helper, "preview item", ItemStack.isSameItemSameComponents(leggings, back.previewItem()));
        assertTrue(helper, "trim off", !back.showTrim());
        assertTrue(helper, "glint off", !back.showGlint());
        helper.succeed();
    }

    /** Every ShaderGraphMaterial setting off its default plus scalar, color, and texture overrides round-trip. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShaderGraphMaterialRoundTripsWithOverrides(GameTestHelper helper) {
        ResourceLocation texLoc = ResourceLocation.withDefaultNamespace("textures/block/diamond_block.png");
        ShaderGraphMaterial mat = (ShaderGraphMaterial) new ShaderGraphMaterial("file(fx/hologram.rtgraph)")
                .setBlend(BlendMode.ADDITIVE)
                .setTwoSided(true)
                .setDepthTest(ShaderDescription.DepthTest.ALWAYS)
                .setDepthWrite(false)
                .setCutoff(0.35f)
                .setCastShadow(false)
                .setOverride("Intensity", MaterialValue.scalar(2.5f))
                .setOverride("TintColor", MaterialValue.color(0.2f, 0.8f, 1.0f, 0.9f))
                .setOverride("MaskTex", MaterialValue.texture(TextureBinding.of(new GameTextureSource(texLoc, true))))
                .withName("my_hologram");

        CompoundTag file = MaterialCodec.write(mat);
        assertEq(helper, "it says its kind", "es:shader_graph", file.getString("type"));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "and reads back as ShaderGraphMaterial", read instanceof ShaderGraphMaterial);
        ShaderGraphMaterial back = (ShaderGraphMaterial) read;
        assertEq(helper, "name", "my_hologram", back.name());
        assertEq(helper, "graphRef", "file(fx/hologram.rtgraph)", back.graphRef());
        assertEq(helper, "blend", BlendMode.ADDITIVE, back.blend());
        assertTrue(helper, "twoSided", back.twoSided());
        assertEq(helper, "depthTest", ShaderDescription.DepthTest.ALWAYS, back.depthTest());
        assertTrue(helper, "depthWrite off", !back.depthWrite());
        assertEq(helper, "cutoff", 0.35f, back.cutoff());
        assertTrue(helper, "castShadow off", !back.castShadow());
        assertEq(
                helper,
                "scalar override",
                MaterialValue.scalar(2.5f),
                back.overrides().get("Intensity"));
        assertEq(
                helper,
                "color override",
                MaterialValue.color(0.2f, 0.8f, 1.0f, 0.9f),
                back.overrides().get("TintColor"));
        MaterialValue maskVal = back.overrides().get("MaskTex");
        assertTrue(
                helper,
                "texture override",
                maskVal != null
                        && maskVal.type() == MaterialParamType.TEXTURE
                        && maskVal.asTexture().source() instanceof GameTextureSource src
                        && src.location().equals(texLoc)
                        && src.blur());

        // Option C: unset render-state overrides stay null (follow Shader Graph settings)
        ShaderGraphMaterial plain =
                (ShaderGraphMaterial) new ShaderGraphMaterial("hologram_checker").withName("follow_graph");
        ShaderGraphMaterial plainBack = (ShaderGraphMaterial) MaterialCodec.read(MaterialCodec.write(plain));
        assertTrue(helper, "blend follows graph", plainBack.blend() == null);
        assertTrue(helper, "twoSided follows graph", plainBack.twoSided() == null);
        assertTrue(helper, "depthTest follows graph", plainBack.depthTest() == null);
        assertTrue(helper, "depthWrite follows graph", plainBack.depthWrite() == null);
        helper.succeed();
    }

    /** Overlays persist with the renderer — the whole list, and a slot's own. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void overlaysPersistWithTheRenderer(GameTestHelper helper) {
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setMeshName("file(helmet.es_mesh)");
        renderer.setMaterials(new String[] {"es_armor_head", ""});
        renderer.setOverlayMaterials(List.of("es_enchant_glint", "file(flash.es_material)"), false, 0);
        renderer.setOverlayMaterial("file(gold_glint.es_material)", true, 1);
        renderer.setOverlayMaterialMaxDrawDistance(48f);

        MeshRendererComponent reloaded = (MeshRendererComponent) ESComponents.create(renderer.type());
        reloaded.deserialize(renderer.serialize());
        assertEq(
                helper,
                "the renderer's overlays, in order",
                List.of("es_enchant_glint", "file(flash.es_material)"),
                reloaded.getOverlayMaterials(false, 0));
        assertEq(
                helper, "slot 1's own", List.of("file(gold_glint.es_material)"), reloaded.getOverlayMaterials(true, 1));
        assertEq(helper, "slot 0 has none of its own", List.of(), reloaded.getOverlayMaterials(true, 0));
        assertEq(helper, "the draw distance", 48f, reloaded.getOverlayMaterialMaxDrawDistance());
        renderer.setOverlayMaterial("", false, 0);
        assertEq(helper, "an empty overlay clears the list", List.of(), renderer.getOverlayMaterials(false, 0));
        helper.succeed();
    }

    /**
     * What a script's texture means: a resource-pack location is a game texture, anything else an imported
     * name, and a scalar of the same name stays a scalar. That a draw uses what a script sets is
     * {@code es_ares_wither_queen}'s (her aim circle's tint, as drawn).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptTextureIsAGameTextureOrAName(GameTestHelper helper) {
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData plain = MaterialData.defaultMaterial("plain");
        renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "minecraft:textures/block/stone.png");
        MaterialData drawn = renderer.withParameterValues(plain);
        assertTrue(
                helper,
                "namespace:path.png is a game texture",
                drawn.baseColor().source() instanceof GameTextureSource source
                        && source.location().equals(ResourceLocation.withDefaultNamespace("textures/block/stone.png")));
        assertTrue(helper, "the asset is untouched", plain.baseColor().isEmpty());
        renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "hf_murasama");
        assertEq(
                helper,
                "a bare name is an imported texture",
                "hf_murasama",
                renderer.withParameterValues(plain).baseColor().ref());
        renderer.setScalarParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, 1f);
        assertEq(
                helper,
                "a scalar does not land on a texture parameter",
                "hf_murasama",
                renderer.withParameterValues(plain).baseColor().ref());
        helper.succeed();
    }

    private static void assertThrows(GameTestHelper helper, String what, Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException expected) {
            return;
        }
        assertTrue(helper, what + " is refused", false);
    }
}

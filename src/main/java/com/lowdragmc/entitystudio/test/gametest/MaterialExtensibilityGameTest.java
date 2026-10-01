package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.entitystudio.core.material.UnknownMaterial;
import com.lowdragmc.entitystudio.core.material.UnknownTextureSource;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The material system's registries (design doc 48): kinds of texture source, kinds of material, and
 * shaders are registered, not named — and what an asset says about a kind it does not know survives a
 * save.
 *
 * <p>GameTests because a configured source and a configured material are written by LDLib2's
 * reflective serializer, which needs the accessor registry, and an armor material carries an
 * {@code ItemStack}, which needs the item registry.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MaterialExtensibilityGameTest {

    private MaterialExtensibilityGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInKindsAreRegisteredLikeAnyOther(GameTestHelper helper) {
        RuntimeMaterials.bootstrap();
        for (String id : List.of("es:player_skin", "es:world_ui", "es:white", "es:game_texture", "es:atlas_sprite")) {
            assertTrue(helper, "texture source " + id + " is registered", TextureSourceTypes.byId(id) != null);
        }
        assertTrue(helper, "the shader kind is registered", MaterialTypes.byId("es:shader") == MaterialTypes.SHADER);
        assertTrue(helper, "the armor kind is registered", MaterialTypes.byId("es:equipped_armor") == EquippedArmorMaterial.TYPE);
        for (String id : List.of(BuiltinShaders.LIT_ID, BuiltinShaders.UNLIT_ID, BuiltinShaders.LIT_DECAL_ID, BuiltinShaders.GLINT_ID)) {
            assertTrue(helper, "shader " + id + " is registered", Shaders.byId(id) != null);
        }
        assertTrue(helper, "the glint does not write depth", !Shaders.byId(BuiltinShaders.GLINT_ID).depthWrite());
        assertTrue(helper, "and the decal tests for equality",
                Shaders.byId(BuiltinShaders.LIT_DECAL_ID).depthTest() == com.lowdragmc.entitystudio.core.material
                        .ShaderDescription.DepthTest.EQUAL);
        helper.succeed();
    }

    /** A configured source is a value: its settings make the binding, and they survive the file. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aConfiguredSourceRoundTripsAsAValue(GameTestHelper helper) {
        RuntimeMaterials.bootstrap();
        ResourceLocation diamond = ResourceLocation.withDefaultNamespace("textures/models/armor/diamond_layer_1.png");
        TextureBinding game = TextureBinding.of(new GameTextureSource(diamond));
        TextureBinding sprite = TextureBinding.of(new AtlasSpriteSource(
                ResourceLocation.withDefaultNamespace("textures/atlas/armor_trims.png"),
                ResourceLocation.withDefaultNamespace("trims/models/armor/coast_iron")));
        assertEq(helper, "two bindings of the same settings are equal", game,
                TextureBinding.of(new GameTextureSource(diamond)));
        assertTrue(helper, "and of other settings are not", !game.equals(TextureBinding.of(new GameTextureSource(
                ResourceLocation.withDefaultNamespace("textures/models/armor/iron_layer_1.png")))));

        MaterialData material = MaterialData.defaultMaterial("armor")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(game))
                .withParam(BuiltinShaders.EMISSION, MaterialValue.texture(sprite));
        MaterialData back = MaterialCodec.readData(MaterialCodec.write(material));
        assertEq(helper, "the material reads back equal", material, back);
        assertTrue(helper, "as a game texture with its location",
                back.baseColor().source() instanceof GameTextureSource source && source.location().equals(diamond));
        assertTrue(helper, "and an atlas sprite with its sprite",
                back.emission().source() instanceof AtlasSpriteSource source
                        && source.sprite().getPath().equals("trims/models/armor/coast_iron"));
        assertTrue(helper, "a built-in with no settings is a source too", TextureBinding.PLAYER_SKIN.isSourceOf(
                BuiltinTextureSources.PLAYER_SKIN));
        helper.succeed();
    }

    /** A kind this build lacks — an add-on not installed — keeps what the asset said through a save. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnknownKindKeepsItsSettings(GameTestHelper helper) {
        RuntimeMaterials.bootstrap();
        CompoundTag config = new CompoundTag();
        config.putString("camera", "spy_cam");
        MaterialData material = MaterialData.defaultMaterial("screen")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.source("othermod:camera_view", config)));
        assertTrue(helper, "an unregistered source reads as unknown",
                material.baseColor().source() instanceof UnknownTextureSource);
        MaterialData back = MaterialCodec.readData(MaterialCodec.write(material));
        assertEq(helper, "and writes back what it read", "spy_cam",
                back.baseColor().sourceConfig().getString("camera"));
        assertEq(helper, "under its own id", "othermod:camera_view", back.baseColor().sourceId());

        CompoundTag settings = new CompoundTag();
        settings.putInt("frames", 12);
        CompoundTag file = MaterialCodec.write(new UnknownMaterial("flipbook", "othermod:flipbook", settings));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "an unregistered material kind reads as unknown", read instanceof UnknownMaterial);
        assertEq(helper, "and writes back the same file", file, MaterialCodec.write(read));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anArmorMaterialRoundTripsItsSettings(GameTestHelper helper) {
        RuntimeMaterials.bootstrap();
        ItemStack leggings = new ItemStack(Items.DIAMOND_LEGGINGS);
        EquippedArmorMaterial armor = ((EquippedArmorMaterial) new EquippedArmorMaterial(ArmorSlot.LEGS)
                .withName("my_legs")).withPreviewItem(leggings);
        CompoundTag file = MaterialCodec.write(armor);
        assertEq(helper, "it says its kind", "es:equipped_armor", file.getString("type"));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "and reads back as that kind", read instanceof EquippedArmorMaterial);
        EquippedArmorMaterial back = (EquippedArmorMaterial) read;
        assertEq(helper, "name", "my_legs", back.name());
        assertEq(helper, "slot", ArmorSlot.LEGS, back.slot());
        assertTrue(helper, "the leggings read the inner model", back.slot().innerModel());
        assertTrue(helper, "preview item", ItemStack.isSameItemSameComponents(leggings, back.previewItem()));
        assertTrue(helper, "trim and glint default on", back.showTrim() && back.showGlint());
        assertEq(helper, "the built-in chest piece is named for it", "es_armor_chest",
                RuntimeMaterials.armor(ArmorSlot.CHEST).name());
        helper.succeed();
    }

    /** Overlays persist with the renderer — the whole list, and a slot's own. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void overlaysPersistWithTheRenderer(GameTestHelper helper) {
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setMeshName("file(helmet.es_mesh)");
        renderer.setMaterials(new String[]{"es_armor_head", ""});
        renderer.setOverlayMaterials(List.of("es_enchant_glint", "file(flash.es_material)"), false, 0);
        renderer.setOverlayMaterial("file(gold_glint.es_material)", true, 1);
        renderer.setOverlayMaterialMaxDrawDistance(48f);

        MeshRendererComponent reloaded = (MeshRendererComponent) ESComponents.create(renderer.type());
        reloaded.deserialize(renderer.serialize());
        assertEq(helper, "the renderer's overlays, in order", List.of("es_enchant_glint", "file(flash.es_material)"),
                reloaded.getOverlayMaterials(false, 0));
        assertEq(helper, "slot 1's own", List.of("file(gold_glint.es_material)"), reloaded.getOverlayMaterials(true, 1));
        assertEq(helper, "slot 0 has none of its own", List.of(), reloaded.getOverlayMaterials(true, 0));
        assertEq(helper, "the draw distance", 48f, reloaded.getOverlayMaterialMaxDrawDistance());
        renderer.setOverlayMaterial("", false, 0);
        assertEq(helper, "an empty overlay clears the list", List.of(), renderer.getOverlayMaterials(false, 0));
        helper.succeed();
    }

    /** A script's texture: a resource-pack location is a game texture, anything else an imported name. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptTextureReachesEveryMaterial(GameTestHelper helper) {
        RuntimeMaterials.bootstrap();
        ESCommonComponents.register();
        MeshRendererComponent renderer = new MeshRendererComponent();
        MaterialData plain = MaterialData.defaultMaterial("plain");
        renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "minecraft:textures/block/stone.png");
        MaterialData drawn = renderer.withParameterValues(plain);
        assertTrue(helper, "namespace:path.png is a game texture", drawn.baseColor().source() instanceof GameTextureSource source
                && source.location().equals(ResourceLocation.withDefaultNamespace("textures/block/stone.png")));
        assertTrue(helper, "the asset is untouched", plain.baseColor().isEmpty());
        renderer.setTextureParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, "hf_murasama");
        assertEq(helper, "a bare name is an imported texture", "hf_murasama",
                renderer.withParameterValues(plain).baseColor().ref());
        renderer.setScalarParameterValueOnMaterials(BuiltinShaders.BASE_COLOR, 1f);
        assertEq(helper, "a scalar does not land on a texture parameter", "hf_murasama",
                renderer.withParameterValues(plain).baseColor().ref());
        helper.succeed();
    }
}

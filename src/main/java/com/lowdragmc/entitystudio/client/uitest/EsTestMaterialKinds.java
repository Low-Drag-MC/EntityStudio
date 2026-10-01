package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.MaterialPass;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.entitystudio.runtime.material.ConfiguredMaterial;
import com.lowdragmc.entitystudio.runtime.material.ConfiguredTextureSource;
import net.minecraft.resources.ResourceLocation;

/**
 * A kind of texture source and a kind of material registered the way an add-on registers its own — through
 * the public registries alone, from outside the mod's bootstrap — so a scenario can tell an editor that offers
 * what is registered from one that offers what it knows (design doc 48 §5.1, §5.2).
 *
 * <p>Neither has settings of its own: a setting would be a translated row, and these are not for people.
 */
public final class EsTestMaterialKinds {

    /** Vanilla's diamond block, whatever draws it. */
    public static final class DiamondBlockSource extends ConfiguredTextureSource {
        public static final TextureSourceType<DiamondBlockSource> TYPE =
                TextureSourceType.of("estest:diamond_block", DiamondBlockSource::new);

        @Override
        public TextureSourceType<?> type() {
            return TYPE;
        }
    }

    /** One unlit pass in magenta. */
    public static final class FlatMaterial extends ConfiguredMaterial {
        public static final MaterialType<FlatMaterial> TYPE =
                ConfiguredMaterial.type("estest:flat", FlatMaterial.class, FlatMaterial::new);

        @Override
        public MaterialType<?> materialType() {
            return TYPE;
        }
    }

    public static final ResourceLocation DIAMOND_BLOCK = ResourceLocation.withDefaultNamespace("textures/block/diamond_block.png");

    private static final MaterialData FLAT = MaterialData.defaultMaterial("estest_flat")
            .withShader(BuiltinShaders.UNLIT_ID)
            .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
            .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 0f, 1f, 1f));

    private EsTestMaterialKinds() {
    }

    /** Both kinds, on both halves, as an add-on's common and client setup would; again is nothing. */
    public static void register() {
        TextureSourceTypes.register(DiamondBlockSource.TYPE);
        MaterialTypes.register(FlatMaterial.TYPE);
        TextureSourceResolvers.register(DiamondBlockSource.TYPE,
                (source, context) -> TextureSourceResolvers.whole(DIAMOND_BLOCK, ResolvedTexture.Filter.NEAREST));
        MaterialPassProviders.register(FlatMaterial.TYPE, (material, context, out) -> out.accept(new MaterialPass(FLAT, false, null)));
    }
}

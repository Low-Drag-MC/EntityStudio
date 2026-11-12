package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The gameplay effect asset — {@code .es_effect.nbt} files.
 *
 * <p>An effect is the noun the gameplay layer is built out of: damage is one, a poison is one, a
 * cooldown is one, the cost of an ability is one. Making it an asset rather than a class is the
 * point — doc 33 §4.3 — because the alternative is Unreal's, where adding a new kind of damage to a
 * shipped game is a code change.
 *
 * <p>⚠️ The effect's <b>id is the file's name</b>, not a field inside it. Renaming the asset renames
 * the effect, and nothing in the payload has to be kept in agreement with it — the same rule clips
 * and montages follow.
 */
public class EffectResource extends Resource<EffectDocument> {

    public static final EffectResource INSTANCE = new EffectResource();

    protected EffectResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.GAMEPLAY_EFFECT;
    }

    @Override
    public String getName() {
        return EffectCodec.TYPE;
    }

    /**
     * <b>The effects registered in Java, offered as built-ins</b> — {@code GameplayEffects}.
     *
     * <p>⚠️⚠️ Without this the browser can only show the authored ones, and a field that names an
     * effect had to be a search box instead of the resource row every other asset kind gets: an
     * author lost the icon, the drag from the Resources panel and the double-click to open, for the
     * sake of being able to reach the registered half. The two routes belong in one library, which
     * is the shape {@code InputActionResource} already had.
     *
     * <p>⚠️ Not written into the project's folder: a built-in exists whether or not any code has
     * run, cannot be deleted out from under a prefab that names it, and resolves on a dedicated
     * server that has no browser at all — see {@code GameplayAssets}.
     */
    @Override
    public void buildBuiltin(ResourceInstance<EffectDocument> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>("registered", instance, () -> {
            Map<String, EffectDocument> entries = new LinkedHashMap<>();
            for (String id : GameplayEffects.all()) {
                EffectDef def = GameplayEffects.def(id);
                if (def != null) {
                    entries.put(id, EffectDocument.of(def));
                }
            }
            return entries;
        }));
    }

    @Override
    public ResourceProviderContainer<EffectDocument> createResourceProviderContainer(
            IResourceProvider<EffectDocument> provider) {
        return new InputAssetContainer<>(
                provider, getIcon(), ESIcons.GAMEPLAY_EFFECT_BG, EffectDocument::new, EffectDocument::copy);
    }

    @Override
    public Tag serializeResource(EffectDocument value, HolderLookup.Provider provider) {
        // the id is the file's, so anything will do here — the codec does not write it
        return EffectCodec.write(value.toDef(""));
    }

    @Override
    public EffectDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new EffectDocument();
        }
        return EffectDocument.of(EffectCodec.read("", tag));
    }
}

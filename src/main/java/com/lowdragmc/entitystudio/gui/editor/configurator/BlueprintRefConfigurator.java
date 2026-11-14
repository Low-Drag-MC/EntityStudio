package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInBlueprints;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The Animation Blueprint row: the asset library plus the blueprints registered in Java.
 *
 * <p>The built-ins are not listed as library entries: a {@link BuiltInBlueprints} entry is a Java object with no file
 * and no {@code CompoundTag} value to map back to a path, so listing it would mean inventing an asset, and a synthetic
 * one in an author's file list is what this kind of registry exists to avoid ({@code BuiltInPrefabs}). They are a
 * second source of choices for this field instead. With none registered a click opens the library dialog, as before.
 */
public class BlueprintRefConfigurator extends AssetRefConfigurator<CompoundTag> {

    public BlueprintRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, AnimationBlueprintResource.INSTANCE, CompoundTag.class, ref -> Icons.NODE);
    }

    @Override
    protected List<ResourceLocation> builtIns() {
        return BuiltInBlueprints.ids();
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        showLibraryOrBuiltIns(
                event,
                builtIns(),
                Icons.NODE,
                Component.translatable("es.abp.blueprint.browse"),
                Component.translatable("es.abp.blueprint.built_in"));
    }
}

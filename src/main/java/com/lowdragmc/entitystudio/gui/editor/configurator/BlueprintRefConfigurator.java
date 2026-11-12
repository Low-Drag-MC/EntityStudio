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
 * The Animation Blueprint row: the asset library <b>plus</b> the blueprints registered in Java.
 *
 * <h2>⚠️ Why the built-ins are not simply listed as library entries</h2>
 * A {@link BuiltInBlueprints} entry is a Java object. It has no file, and no {@code CompoundTag}
 * value for {@code AssetRefConfigurator} to map back to a path — so putting one in the library
 * would mean inventing an asset for it, and a synthetic blueprint in an author's file list is
 * precisely what {@code BuiltInPrefabs} explains this kind of registry exists to avoid. They are a
 * second <i>source of choices</i> for this one field instead, which is all they ever were.
 *
 * <p>With none registered the row behaves exactly as before — one click, the library dialog — so
 * the menu appears only where it has something to say.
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

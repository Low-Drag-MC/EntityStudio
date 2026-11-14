package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.client.prefab.WorldUIProviders;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The UI row: LDLib2's UI library plus the interfaces registered in Java ({@link BlueprintRefConfigurator}'s answer,
 * for the same reason). A {@link WorldUIProviders} entry is a factory, not a {@link UITemplate}: it has no file and no
 * value the library dialog could map back to a path, and exists because what it builds cannot be a serialised
 * template. Without this row the built-in health bar showed as a reference the picker could neither offer nor resolve.
 */
public class UIRefConfigurator extends AssetRefConfigurator<UITemplate> {

    public UIRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, UIResource.INSTANCE, UITemplate.class, ref -> Icons.WIDGET_BASIC);
    }

    @Override
    protected List<ResourceLocation> builtIns() {
        return WorldUIProviders.ids();
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        showLibraryOrBuiltIns(
                event,
                builtIns(),
                Icons.WIDGET_BASIC,
                Component.translatable("es.ui.template.browse"),
                Component.translatable("es.ui.template.built_in"));
    }
}

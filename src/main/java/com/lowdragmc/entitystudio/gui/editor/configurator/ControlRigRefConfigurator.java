package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.runtime.controlrig.BuiltInControlRigs;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The Control Rig row: the rig assets in the library, and the rigs registered in Java
 * ({@link BuiltInControlRigs}).
 *
 * <p>As {@link BlueprintRefConfigurator} is for Animation Blueprints, and for the same reason: a rig registered in
 * Java is an object with no file to show as a tile, so it is a second source of choices for this row and not an
 * invented entry in the library. With none registered a click opens the library, like any other asset row.
 */
public class ControlRigRefConfigurator extends AssetRefConfigurator<CompoundTag> {

    public ControlRigRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(
                name,
                supplier,
                onUpdate,
                ControlRigResource.INSTANCE,
                CompoundTag.class,
                ref -> ControlRigResource.INSTANCE.getIcon());
    }

    @Override
    protected List<ResourceLocation> builtIns() {
        return BuiltInControlRigs.ids();
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        showLibraryOrBuiltIns(
                event,
                builtIns(),
                ControlRigResource.INSTANCE.getIcon(),
                Component.translatable("es.control_rig.browse"),
                Component.translatable("es.control_rig.built_in"));
    }
}

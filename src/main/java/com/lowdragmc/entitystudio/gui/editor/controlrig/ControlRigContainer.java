package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.nbt.CompoundTag;

/**
 * The Resources panel's page of Control Rigs: Add makes an empty rig that takes its bones from whatever it is put
 * on, and a tile is dragged onto a Control Rig node's row to choose it.
 */
public class ControlRigContainer extends ResourceProviderContainer<CompoundTag> {

    public ControlRigContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(ControlRigContainer::newPayload);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.CONTROL_RIG_BG)));
    }

    /**
     * What a new rig is: no elements of its own, no graph, and its bones taken from the character it is bound to,
     * which is what a rig that is about to be drawn on some character wants.
     */
    public static CompoundTag newPayload() {
        return ControlRigCodec.write(new ControlRigAsset().setImportBonesOnBind(true));
    }
}

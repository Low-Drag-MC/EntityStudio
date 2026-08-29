package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Project container for {@link Clip} assets (.esanim payloads). Import-only; playback preview arrives with M3. */
public class ClipResource extends Resource<Clip> {
    public static final ClipResource INSTANCE = new ClipResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ANIMATION_CLIP;
    }

    @Override
    public String getName() {
        return "es_animation";
    }

    @Override
    public Tag serializeResource(Clip clip, HolderLookup.Provider provider) {
        return ClipCodec.write(clip);
    }

    @Override
    public Clip deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return ClipCodec.read(compound);
        }
        return new Clip("empty", 1f / 60f, false, new Track[0], new ClipEvent[0], null);
    }

    @Override
    public ResourceProviderContainer<Clip> createResourceProviderContainer(IResourceProvider<Clip> provider) {
        return super.createResourceProviderContainer(provider)
                .setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(ESIcons.ANIMATION_CLIP_BG)));
    }
}

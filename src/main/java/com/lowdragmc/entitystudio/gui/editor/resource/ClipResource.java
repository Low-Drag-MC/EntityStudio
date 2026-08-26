package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Library container for {@link Clip} assets — {@code .es_animation.nbt} files, whose extension is
 * derived from {@link #getName()} by {@link Resource#getFileExtension()}.
 *
 * <p>Most of them are import products under {@code cache/<uuid>/animation/} and are therefore
 * read-only; {@link ClipProviderContainer} is where "double-click opens it, and a copy is how you
 * edit one" lives.
 */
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
        // ⚠️ ClipProviderContainer rather than super's, and master's library background on top of it.
        // The container is what makes a clip open for editing at all (double-click, and "a copy is
        // how you edit a read-only import"); the background is what makes the tile look like the
        // other asset types. Taking either side alone loses a whole feature or the styling.
        return new ClipProviderContainer(provider)
                .setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(ESIcons.ANIMATION_CLIP_BG)));
    }
}

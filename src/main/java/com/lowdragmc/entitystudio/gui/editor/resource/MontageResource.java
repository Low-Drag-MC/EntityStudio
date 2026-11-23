package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.MontageCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Library container for {@link Montage} assets: {@code .es_montage.nbt} files (doc 24 §4.1), the extension derived
 * from {@link #getName()} by {@link Resource#getFileExtension()}.
 *
 * <p>A montage is authored, never imported, so every one is writable where it lives; "new" makes an empty one with
 * the default slot and the {@code Default} section, what Unreal's montage factory produces before a clip is dropped
 * in.
 */
public class MontageResource extends Resource<Montage> {
    public static final MontageResource INSTANCE = new MontageResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.MONTAGE;
    }

    @Override
    public String getName() {
        return "es_montage";
    }

    @Override
    public Tag serializeResource(Montage montage, HolderLookup.Provider provider) {
        return MontageCodec.write(montage);
    }

    @Override
    public Montage deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            try {
                return MontageCodec.read(compound);
            } catch (RuntimeException malformed) {
                // The model's constructors refuse nonsense (an unnamed slot, a segment that loops zero times, two
                // sections of one name), and anything walking the library's values reads every file in a folder:
                // without this one bad file throws out of the walk (a panel listing them came up empty, naming
                // nothing). LDLib2's file provider catches only IO errors.
                EntityStudio.LOGGER.warn("montage: a file could not be read and is listed as empty", malformed);
                return empty("Montage");
            }
        }
        return empty("Montage");
    }

    /** What a new montage is: one default slot with nothing on it, one section at 0. */
    public static Montage empty(String name) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT)),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    @Override
    public ResourceProviderContainer<Montage> createResourceProviderContainer(IResourceProvider<Montage> provider) {
        return RegisteredFolders.decorate(new MontageProviderContainer(provider));
    }
}

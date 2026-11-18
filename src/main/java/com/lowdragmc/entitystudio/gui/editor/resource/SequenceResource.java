package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceProviderContainer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Library container for {@link Sequence} assets: {@code .es_sequence.nbt} files (doc 69), the extension derived from
 * {@link #getName()} by {@link Resource#getFileExtension()} and the same word {@code SequenceCodec.TYPE} files a
 * sequence under for the game.
 *
 * <p>A sequence is authored, never imported, so every one under a file provider is writable; "new" makes one with a
 * camera of its own looked through from start to end, which is what most begin as.
 */
public class SequenceResource extends Resource<Sequence> {

    public static final SequenceResource INSTANCE = new SequenceResource();

    public static final float NEW_DURATION = 5f;

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SEQUENCE;
    }

    @Override
    public String getName() {
        return SequenceCodec.TYPE;
    }

    @Override
    public Tag serializeResource(Sequence sequence, HolderLookup.Provider provider) {
        return SequenceCodec.write(sequence);
    }

    @Override
    public Sequence deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            try {
                return SequenceCodec.read(compound);
            } catch (RuntimeException malformed) {
                // anything walking the library's values reads every file of a folder: one that cannot be read is
                // listed as an empty sequence rather than throwing out of the walk
                EntityStudio.LOGGER.warn("sequence: a file could not be read and is listed as empty", malformed);
            }
        }
        return Sequence.builder().duration(NEW_DURATION).build();
    }

    /** What a new sequence is: a camera of its own, at the origin, looked through for the whole of it. */
    public static Sequence empty() {
        return Sequence.builder()
                .duration(NEW_DURATION)
                .camera("Camera", camera -> camera.transform(keys -> keys.key(0f, 0f, 1.6f, -4f, 0f, 0f)))
                .cameraCut(shots ->
                        shots.shot("Camera", 0f, NEW_DURATION).blendIn(0.5f).blendOut(0.5f))
                .build();
    }

    @Override
    public ResourceProviderContainer<Sequence> createResourceProviderContainer(IResourceProvider<Sequence> provider) {
        return new SequenceProviderContainer(provider);
    }
}

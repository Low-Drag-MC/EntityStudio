package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceProviderContainer;
import com.lowdragmc.entitystudio.runtime.prefab.RegisteredRefs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.LinkedHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Library container for {@link Sequence} assets: {@code .es_sequence.nbt} files (doc 69). The extension is derived
 * from {@link #getName()} by {@link Resource#getFileExtension()}; the name is {@code SequenceCodec.TYPE}, the word the
 * game files a sequence under too.
 *
 * <p>A sequence is authored, never imported, so every one under a file provider is writable.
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

    /**
     * The sequences registered in Java ({@code Sequences.define}), offered as built-ins, so a field naming a sequence
     * (Create Sequence Playback's) picks them as it picks a file. Kept in step with the registry, which a mod fills
     * during loading and may add to afterwards ({@link RegistryBuiltinProvider}). Opened, one is read-only: its source
     * is the code.
     */
    @Override
    public void buildBuiltin(ResourceInstance<Sequence> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>(
                RegisteredRefs.FOLDER, instance, () -> new LinkedHashMap<>(Sequences.defined())));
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
                // whatever walks the library reads every file in a folder: an unreadable one is listed as an empty
                // sequence rather than aborting the walk
                EntityStudio.LOGGER.warn("sequence: a file could not be read and is listed as empty", malformed);
            }
        }
        return Sequence.builder().duration(NEW_DURATION).build();
    }

    /** A new sequence: its own camera at the origin, looked through for the whole length, as most begin. */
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

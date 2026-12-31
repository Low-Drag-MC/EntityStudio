package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Reading and writing {@code .es_sequence.nbt} files, the library's {@code {type, data}} wrapper, with the editor's own
 * segment inside {@code data} where {@code SequenceCodec.read} never looks: the game loads the file as the sequence and
 * nothing else, as a clip file's corrections are kept ({@link ClipDocument#EDITOR_TAG}).
 */
public final class SequenceFiles {

    public static final String EXTENSION = SequenceResource.INSTANCE.getFileExtension();

    private SequenceFiles() {}

    public record Read(Sequence sequence, @Nullable CompoundTag editor) {}

    /** Null when the file is not there or cannot be read as one. */
    @Nullable
    public static Read read(File file) {
        try {
            CompoundTag nbt = AssetFile.readNbt(file);
            if (nbt == null || !nbt.contains("data", Tag.TAG_COMPOUND)) {
                return null;
            }
            CompoundTag data = nbt.getCompound("data");
            CompoundTag editor = data.contains(ClipDocument.EDITOR_TAG, Tag.TAG_COMPOUND)
                    ? data.getCompound(ClipDocument.EDITOR_TAG)
                    : null;
            return new Read(SequenceCodec.read(data), editor);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("sequence editor: cannot read {}", file, e);
            return null;
        }
    }

    /**
     * Writes the sequence, and the editor's segment when it holds anything.
     *
     * @return false when it could not be written, the cause logged
     */
    public static boolean write(File file, Sequence sequence, @Nullable CompoundTag editor) {
        if (AssetFiles.isReadOnly(file)) {
            EntityStudio.LOGGER.error("[es] {} comes from a mod or a resource pack and cannot be written", file);
            return false;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                EntityStudio.LOGGER.error("Cannot create directory {} for a sequence", parent);
                return false;
            }
            CompoundTag data = SequenceCodec.write(sequence);
            if (editor != null && !editor.isEmpty()) {
                data.put(ClipDocument.EDITOR_TAG, editor);
            }
            CompoundTag nbt = new CompoundTag();
            nbt.put("data", data);
            nbt.putString("type", SequenceResource.INSTANCE.getName());
            NbtIo.write(nbt, file.toPath());
            // the provider polls lastModified, but the instance memoises by path and would keep handing out the
            // sequence as it was before this save
            SequenceResource.INSTANCE.getResourceInstance().clearCache();
            AssetLookup.invalidate(SequenceResource.INSTANCE);
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write a sequence to {}", file, e);
            return false;
        }
    }

    /** {@code Walk.es_sequence.nbt -> Walk}. */
    public static String plainName(File file) {
        String name = file.getName();
        return name.endsWith(EXTENSION) ? name.substring(0, name.length() - EXTENSION.length()) : name;
    }
}

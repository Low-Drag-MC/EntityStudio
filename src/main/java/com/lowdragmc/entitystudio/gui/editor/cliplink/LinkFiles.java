package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The editor segment of a library file ({@code {type, data: {…, esEditor}}}), read and rewritten on its own: a link is
 * made or broken in a file whose tab may be open with edits of its own, which must neither be saved for it nor lost.
 */
public final class LinkFiles {

    private LinkFiles() {}

    /** The file's editor segment; empty for one with none, null for a file that is not there or not readable. */
    @Nullable
    public static CompoundTag editorSegment(File file) {
        CompoundTag data = data(file);
        if (data == null) {
            return null;
        }
        return data.contains(ClipDocument.EDITOR_TAG, Tag.TAG_COMPOUND)
                ? data.getCompound(ClipDocument.EDITOR_TAG)
                : new CompoundTag();
    }

    /**
     * Rewrites the file with its editor segment changed and the rest as it was.
     *
     * @return false when the file is not there or could not be written
     */
    public static boolean changeEditorSegment(File file, Consumer<CompoundTag> change) {
        if (AssetFiles.isReadOnly(file)) {
            EntityStudio.LOGGER.error("[es] {} comes from a mod or a resource pack and cannot be written", file);
            return false;
        }
        try {
            CompoundTag nbt = file.isFile() ? NbtFiles.read(file.toPath()) : null;
            if (nbt == null || !nbt.contains("data", Tag.TAG_COMPOUND)) {
                return false;
            }
            CompoundTag data = nbt.getCompound("data");
            CompoundTag editor = data.contains(ClipDocument.EDITOR_TAG, Tag.TAG_COMPOUND)
                    ? data.getCompound(ClipDocument.EDITOR_TAG)
                    : new CompoundTag();
            change.accept(editor);
            if (editor.isEmpty()) {
                data.remove(ClipDocument.EDITOR_TAG);
            } else {
                data.put(ClipDocument.EDITOR_TAG, editor);
            }
            NbtIo.write(nbt, file.toPath());
            return true;
        } catch (IOException | RuntimeException e) {
            EntityStudio.LOGGER.error("Failed to rewrite the editor data of {}", file, e);
            return false;
        }
    }

    /**
     * Copies a file over another as it is. A move in the library writes the asset anew at its new path from what the
     * game reads of it, which leaves out the editor segment (corrections, preview, link); this puts the file back whole.
     */
    public static boolean copyWhole(File from, File to) {
        if (AssetFiles.isReadOnly(to)) {
            EntityStudio.LOGGER.error("[es] {} comes from a mod or a resource pack and cannot be written", to);
            return false;
        }
        if (!AssetFiles.isFile(from)) {
            return false;
        }
        try (InputStream in = AssetFiles.open(from)) {
            Files.copy(in, to.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            EntityStudio.LOGGER.error("Failed to carry {} over to {}", from, to, e);
            return false;
        }
    }

    @Nullable
    private static CompoundTag data(File file) {
        try {
            CompoundTag nbt = AssetFile.readNbt(file);
            return nbt != null && nbt.contains("data", Tag.TAG_COMPOUND) ? nbt.getCompound("data") : null;
        } catch (IOException | RuntimeException e) {
            EntityStudio.LOGGER.warn("Cannot read {}", file, e);
            return null;
        }
    }
}

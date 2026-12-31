package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The montage editor's one touch of the disk — the counterpart of {@code ClipFiles}.
 *
 * <p>A file is {@code {type, data}}, {@code FileResourceProvider}'s own wrapper, so every reader
 * in the library accepts it. The editor's own segment travels inside {@code data}, where
 * {@code MontageCodec.read} does not look; the game loads the file as a plain montage and the
 * editor gets its preview rig back.
 */
public final class MontageFiles {

    private MontageFiles() {}

    /** The document behind a file, editor segment and all; null when it cannot be read as one. */
    @Nullable
    public static MontageDocument read(File file) {
        try {
            CompoundTag nbt = AssetFile.readNbt(file);
            if (nbt == null || !nbt.contains("data", Tag.TAG_COMPOUND)) {
                return null;
            }
            return MontageDocument.fromFileTag(nbt.getCompound("data"));
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("montage editor: cannot read {} for its editor data", file, e);
            return null;
        }
    }

    /** @return false when it could not be written; the caller reports it, this logs the cause. */
    public static boolean write(File file, MontageDocument document) {
        if (AssetFiles.isReadOnly(file)) {
            EntityStudio.LOGGER.error("[es] {} comes from a mod or a resource pack and cannot be written", file);
            return false;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                EntityStudio.LOGGER.error("Cannot create directory {} for montage {}", parent, document.name());
                return false;
            }
            CompoundTag nbt = new CompoundTag();
            nbt.put("data", document.toFileTag());
            nbt.putString("type", MontageResource.INSTANCE.getName());
            NbtIo.write(nbt, file.toPath());
            // the panel's provider polls lastModified, but the instance memoises by path and would
            // otherwise keep handing out the montage as it was before this save
            MontageResource.INSTANCE.getResourceInstance().clearCache();
            AssetLookup.invalidate(MontageResource.INSTANCE);
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write montage to {}", file, e);
            return false;
        }
    }
}

package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import java.io.File;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Setting a clip of an import ({@link SourceClipSettings}): kept by its source for every import after, and written
 * into the one cache file now. Nothing is imported again for it, and nothing else in the cache is rewritten.
 */
public final class ImportedClips {

    private ImportedClips() {}

    /**
     * The import a cache's clip file came from.
     *
     * @param provider where the source's record is kept
     * @param path     the record's path there
     * @param clip     the clip's name in the import, as its file is named
     */
    public record Owner(IResourceProvider<SourceModel> provider, IResourcePath path, SourceModel source, String clip) {

        /** Whether its record can be written: not a mod's, nor one whose cache a mod ships. */
        public boolean canEdit() {
            return provider.canEdit(path) && !SourceCache.isReadOnly(source);
        }
    }

    /** The import {@code clipFile} is a clip of, or null for a file that is not one. */
    @Nullable
    public static Owner ownerOf(@Nullable File clipFile) {
        File folder = clipFile == null ? null : clipFile.getParentFile();
        File cache = folder == null ? null : folder.getParentFile();
        String extension = ImportedKind.ANIMATION.extension();
        if (cache == null
                || !ImportedKind.ANIMATION.folder.equals(folder.getName())
                || !SourceCache.isCacheRoot(cache.getParentFile())
                || !clipFile.getName().endsWith(extension)) {
            return null;
        }
        String clip = clipFile.getName().substring(0, clipFile.getName().length() - extension.length());
        Path cachePath = normalized(cache);
        for (var entry : AssetLookup.listResourceEntries(SourceModelResource.INSTANCE)) {
            SourceModel source = entry.getResource();
            if (source != null
                    && source.uuid().equals(cache.getName())
                    && normalized(SourceCache.cacheDir(source)).equals(cachePath)) {
                return new Owner(entry.provider(), entry.path(), source, clip);
            }
        }
        return null;
    }

    /** Where an import of {@code source} writes its clip called {@code clip}: no file there when it wrote none. */
    public static File fileOf(SourceModel source, String clip) {
        return new File(
                new File(SourceCache.cacheDir(source), ImportedKind.ANIMATION.folder),
                clip + ImportedKind.ANIMATION.extension());
    }

    /**
     * Sets the clip's Enable Root Motion and Force Root Lock.
     *
     * @return false when it could not be: no import owns the file, its record cannot be written, or the file could
     *     not; nothing is left half-set
     */
    public static boolean setRootMotion(File clipFile, boolean enableRootMotion, boolean forceRootLock) {
        Owner owner = ownerOf(clipFile);
        if (owner == null) {
            EntityStudio.LOGGER.error("[es] {} is not a clip of an import", clipFile);
            return false;
        }
        return set(owner, clipFile, new SourceClipSettings.ClipFlags(enableRootMotion, forceRootLock));
    }

    /**
     * Forgets what was set on the owner's clip: its record keeps nothing for it, and the clip, when the import wrote
     * one, has both off, as an import of a source that kept nothing writes it. A name the import no longer writes (the
     * clip was renamed or taken out of the file, or is left out of the import) is otherwise kept for good, and laid
     * over any clip of that name that comes back.
     *
     * @return false when it could not be, as for {@link #setRootMotion}
     */
    public static boolean forget(Owner owner) {
        File clipFile = fileOf(owner.source(), owner.clip());
        return set(owner, clipFile.isFile() ? clipFile : null, SourceClipSettings.ClipFlags.NONE);
    }

    /** The record, then {@code clipFile} when there is one; the record put back if the file cannot be written. */
    private static boolean set(Owner owner, @Nullable File clipFile, SourceClipSettings.ClipFlags flags) {
        if (!owner.canEdit()) {
            EntityStudio.LOGGER.error("[es] the source of clip {} cannot be written", owner.clip());
            return false;
        }
        SourceModel before = owner.source();
        if (!owner.provider()
                .addResource(owner.path(), before.withClips(before.clips().with(owner.clip(), flags)))) {
            EntityStudio.LOGGER.error("[es] could not write the source of clip {}", owner.clip());
            return false;
        }
        if (clipFile != null) {
            try {
                CompoundTag file = NbtFiles.read(clipFile.toPath());
                if (file == null || !file.contains("data", Tag.TAG_COMPOUND)) {
                    throw new IllegalStateException("not a clip file");
                }
                CompoundTag data = file.getCompound("data");
                // as the clip's codec writes them: present only when on
                putFlag(data, "enableRootMotion", flags.enableRootMotion());
                putFlag(data, "forceRootLock", flags.forceRootLock());
                NbtFiles.writeReplacing(file, clipFile.toPath(), false);
            } catch (Exception e) {
                EntityStudio.LOGGER.error("[es] could not write {}", clipFile, e);
                owner.provider().addResource(owner.path(), before);
                return false;
            }
            // the library memoises clips by path, and would go on handing out the one from before
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        }
        AssetLookup.invalidate();
        return true;
    }

    private static void putFlag(CompoundTag data, String key, boolean on) {
        if (on) {
            data.putBoolean(key, true);
        } else {
            data.remove(key);
        }
    }

    private static Path normalized(File file) {
        return file.getAbsoluteFile().toPath().normalize();
    }
}

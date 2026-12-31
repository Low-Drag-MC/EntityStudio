package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Reading and writing {@code .es_animation.nbt} files — the one place the clip editor touches disk.
 *
 * <p>Saving always writes the file, never {@code provider.addResource}. Not a shortcut: every provider that can own
 * a clip is a {@link FileResourceProvider} whose {@code addResource} is itself an {@code NbtIo.write} of this exact
 * wrapper, and it polls {@code lastModified} to notice changes either way. Going through a provider would need a
 * second mechanism for a copy the author parked outside every provider, which the copy dialog allows.
 */
public final class ClipFiles {

    /** {@code .es_animation.nbt}, derived from the resource name rather than written out. */
    public static final String EXTENSION = ClipResource.INSTANCE.getFileExtension();

    private ClipFiles() {}

    /** {@code <gamedir>/ldlib2/assets} — everything the library can address lives under here. */
    public static File libraryRoot() {
        return LDLib2.getAssetsDir();
    }

    /**
     * Where the copy dialog starts: the writable provider's own folder, so the default lands somewhere the
     * {@code es_animation} panel will list it. Asked of the provider, because the path is LDLib2's to choose.
     */
    public static File defaultSaveDir() {
        IResourceProvider<Clip> writable = writableProvider();
        if (writable != null && writable.createSubPath("probe") instanceof FilePath path) {
            File dir = path.file.getParentFile();
            if (dir != null) {
                return dir;
            }
        }
        return libraryRoot();
    }

    /** The library's own folder — by name, see {@code ResourceFolders}. */
    @Nullable
    private static IResourceProvider<Clip> writableProvider() {
        return ResourceFolders.library(ClipResource.INSTANCE);
    }

    /**
     * True for anything under a derived-import library's cache ({@link SourceCache#cacheRoots}).
     *
     * <p>The copy dialog refuses these because {@code SourceCache.ensureParsed} deletes the whole
     * {@code cache/<uuid>} folder and re-parses whenever the source model or its import settings change: a clip
     * edited in there disappears at the next re-import, a loss impossible to explain after the fact.
     *
     * <p>That folder and no other: an author's own folder that happens to be called {@code cache} is rebuilt by
     * nobody, and this used to refuse it for its name.
     */
    public static boolean isInsideCache(@Nullable File file) {
        return SourceCache.cacheRoots().stream().anyMatch(root -> isInside(file, root));
    }

    /** Whether {@code file} is {@code root} or anywhere under it — path arithmetic, no disk. */
    static boolean isInside(@Nullable File file, File root) {
        return file != null
                && file.getAbsoluteFile()
                        .toPath()
                        .normalize()
                        .startsWith(root.getAbsoluteFile().toPath().normalize());
    }

    /** Appends the resource extension unless the name already carries it. */
    public static File withExtension(File file) {
        return file.getName().endsWith(EXTENSION) ? file : new File(file.getParentFile(), file.getName() + EXTENSION);
    }

    /** {@code Walk.es_animation.nbt -> Walk} — the name to suggest when copying. */
    public static String plainName(File file) {
        String name = file.getName();
        return name.endsWith(EXTENSION) ? name.substring(0, name.length() - EXTENSION.length()) : name;
    }

    /**
     * The document behind a file, layer and all.
     *
     * <p>Read off disk, not out of the library: the library hands back a parsed {@link Clip}, which by construction
     * has no editor segment. Opening through it would silently drop every correction when an author re-opened their
     * own file, and the clip would still look right, because the baked tracks are right; only the ability to edit or
     * remove the correction would be gone.
     *
     * @return null when the file cannot be read as one; the caller falls back to the parsed clip.
     */
    @Nullable
    public static ClipDocument read(File file) {
        try {
            CompoundTag nbt = AssetFile.readNbt(file);
            if (nbt == null || !nbt.contains("data", Tag.TAG_COMPOUND)) {
                return null;
            }
            return ClipDocument.fromFileTag(nbt.getCompound("data"));
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("clip editor: cannot read {} for its editor data", file, e);
            return null;
        }
    }

    /**
     * The clip as the game reads the file: its corrections in the keys, the editor segment left out.
     *
     * @return null when the file cannot be read as one
     */
    @Nullable
    public static Clip readPlayed(File file) {
        try {
            CompoundTag nbt = AssetFile.readNbt(file);
            return nbt == null || !nbt.contains("data", Tag.TAG_COMPOUND)
                    ? null
                    : ClipCodec.read(nbt.getCompound("data"));
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("clip editor: cannot read {}", file, e);
            return null;
        }
    }

    /**
     * Writes a clip as {@code {type, data}} — {@link FileResourceProvider}'s own on-disk wrapper,
     * so every reader in the library (the file providers, the direct-file fallback, the pack tier,
     * a dropped-file import) accepts it without knowing who wrote it.
     *
     * @return false when it could not be written; the caller reports it, this logs the cause.
     */
    public static boolean write(File file, Clip clip) {
        return write(file, clip.name(), ClipCodec.write(clip));
    }

    /**
     * Writes a document — the baked clip plus its editor-only segment. The segment travels inside the {@code data}
     * compound, where {@code ClipCodec.read} does not look, so the game loads the file as an ordinary clip and the
     * editor gets its layer back out of one file, with no version flag and no second reader.
     */
    public static boolean write(File file, ClipDocument document) {
        return write(file, document.name(), document.toFileTag());
    }

    private static boolean write(File file, String name, CompoundTag data) {
        if (AssetFiles.isReadOnly(file)) {
            EntityStudio.LOGGER.error("[es] {} comes from a mod or a resource pack and cannot be written", file);
            return false;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                EntityStudio.LOGGER.error("Cannot create directory {} for clip {}", parent, name);
                return false;
            }
            CompoundTag nbt = new CompoundTag();
            nbt.put("data", data);
            nbt.putString("type", ClipResource.INSTANCE.getName());
            NbtIo.write(nbt, file.toPath());
            // the panel's provider polls lastModified, but the instance memoises by path and would
            // otherwise keep handing out the clip as it was before this save
            ClipResource.INSTANCE.getResourceInstance().clearCache();
            AssetLookup.invalidate(ClipResource.INSTANCE);
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write clip to {}", file, e);
            return false;
        }
    }
}

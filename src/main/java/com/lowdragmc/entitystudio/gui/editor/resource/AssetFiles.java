package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.List;

/**
 * Reading and writing an asset library file, for the editors that own a document rather than a row
 * in a panel.
 *
 * <p><b>Saving always writes the file, never {@code provider.addResource}.</b> Every provider that
 * can own one of these is a {@link FileResourceProvider} whose {@code addResource} is itself an
 * {@code NbtIo.write} of this exact wrapper, and it polls {@code lastModified} to notice changes
 * either way. Going through a provider would mean a copy parked outside every provider — which is
 * allowed, the copy dialog lets you pick any folder — had to be saved by a second, different
 * mechanism.
 *
 * <p>Generic over the resource type because {@code ClipFiles} had all of this and the blend profile
 * editor needed the same five answers. What is genuinely per-type stays with the type: clips have
 * {@code cache/} to refuse, which is a fact about import products and about nothing else here.
 */
public final class AssetFiles {

    private AssetFiles() {
    }

    /** {@code <gamedir>/ldlib2/assets} — everything the library can address lives under here. */
    public static File libraryRoot() {
        return LDLib2.getAssetsDir();
    }

    /**
     * Where a save dialog should start: the writable provider's own folder, so the default lands
     * somewhere the resource's panel will list it.
     *
     * <p>Asked of the provider rather than spelled out, because the path is LDLib2's to choose.
     */
    public static <T> File defaultSaveDir(Resource<T> resource) {
        IResourceProvider<T> writable = writableProvider(resource);
        if (writable != null && writable.createSubPath("probe") instanceof FilePath path) {
            File dir = path.file.getParentFile();
            if (dir != null) {
                return dir;
            }
        }
        return libraryRoot();
    }

    @Nullable
    public static <T> IResourceProvider<T> writableProvider(Resource<T> resource) {
        var instance = resource.getResourceInstance();
        for (var byType : List.of(instance.getCustomProviders(), instance.getBuiltinProviders())) {
            for (var providers : byType.values()) {
                for (var candidate : providers) {
                    if (candidate instanceof FileResourceProvider<T>) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    /** Appends the resource extension unless the name already carries it. */
    public static File withExtension(Resource<?> resource, File file) {
        String extension = resource.getFileExtension();
        return file.getName().endsWith(extension) ? file
                : new File(file.getParentFile(), file.getName() + extension);
    }

    /** {@code UpperBody.es_blendprofile.nbt -> UpperBody} — the name to suggest when copying. */
    public static String plainName(Resource<?> resource, File file) {
        String extension = resource.getFileExtension();
        String name = file.getName();
        return name.endsWith(extension) ? name.substring(0, name.length() - extension.length()) : name;
    }

    /**
     * Writes an asset as {@code {type, data}} — {@link FileResourceProvider}'s own on-disk wrapper,
     * so every reader in the library accepts it without knowing who wrote it.
     *
     * @return false when it could not be written; the caller reports it, this logs the cause.
     */
    public static boolean write(Resource<?> resource, File file, CompoundTag data) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                EntityStudio.LOGGER.error("Cannot create directory {} for {}", parent, resource.getName());
                return false;
            }
            CompoundTag nbt = new CompoundTag();
            nbt.put("data", data);
            nbt.putString("type", resource.getName());
            NbtIo.write(nbt, file.toPath());
            // the panel's provider polls lastModified, but the instance memoises by path and would
            // otherwise keep handing out the asset as it was before this save
            resource.getResourceInstance().clearCache();
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write {} to {}", resource.getName(), file, e);
            return false;
        }
    }

    /**
     * The {@code data} compound of such a file, or null when it cannot be read as one.
     *
     * <p>⚠️ Read off disk, not out of the library: the resource instance hands back a parsed asset,
     * and an editor that wants anything the parsed form drops has to see the tag itself.
     */
    @Nullable
    public static CompoundTag readData(File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            CompoundTag nbt = NbtIo.read(file.toPath());
            if (nbt == null || !nbt.contains("data", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                return null;
            }
            return nbt.getCompound("data");
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("cannot read {}", file, e);
            return null;
        }
    }
}

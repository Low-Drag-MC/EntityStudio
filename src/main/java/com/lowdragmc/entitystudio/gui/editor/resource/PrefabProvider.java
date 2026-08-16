package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceProviderType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Surfaces the {@code .esprefab} files in {@code <assets>/entitystudio/prefabs} as resources
 * (design doc 17).
 *
 * <p>Modelled on {@code CacheResourceProvider}: it owns no storage and invents no entries — it
 * scans a folder and reports what is there. The files are the truth; this is the index that makes
 * them referenceable.
 *
 * <p>The folder sits under the asset library rather than in a project directory on purpose: the
 * client has to read these at runtime to draw an entity, and it should not need the editor's
 * project machinery to find them.
 */
public final class PrefabProvider implements IResourceProvider<PrefabFile> {

    private final ResourceInstance<PrefabFile> resourceInstance;
    private final File root;
    private final Map<IResourcePath, PrefabFile> contents = new LinkedHashMap<>();
    private long lastScan;

    public PrefabProvider(ResourceInstance<PrefabFile> resourceInstance) {
        this.resourceInstance = resourceInstance;
        this.root = prefabsDir();
        checkAndUpdateResourceProvider();
    }

    /** {@code <gamedir>/ldlib2/assets/entitystudio/prefabs} — readable without the editor. */
    public static File prefabsDir() {
        return new File(LDLib2.getAssetsDir(), "entitystudio/prefabs");
    }

    @Override
    public String getName() {
        return "prefabs";
    }

    @Override
    public ResourceInstance<PrefabFile> getResourceInstance() {
        return resourceInstance;
    }

    /** Reuses the file provider type so {@link FilePath} resolves back to this provider. */
    @Override
    public ResourceProviderType getType() {
        return FileResourceProvider.TYPE;
    }

    @Override
    public boolean hasResource(IResourcePath key) {
        return contents.containsKey(key);
    }

    @Override
    public @Nullable PrefabFile getResource(IResourcePath path) {
        PrefabFile known = contents.get(path);
        if (known != null) {
            return known;
        }
        // a path may arrive before the next scan (just written, or referenced by an entity)
        if (path instanceof FilePath filePath && filePath.file.getName().endsWith(PrefabFile.EXTENSION)
                && filePath.file.isFile()) {
            PrefabFile file = new PrefabFile(filePath.file);
            contents.put(path, file);
            return file;
        }
        return null;
    }

    @Override
    public IResourcePath createSubPath(String name) {
        return new FilePath(new File(root, name + PrefabFile.EXTENSION));
    }

    @Override
    public String getResourceName(IResourcePath path) {
        PrefabFile file = contents.get(path);
        return file != null ? file.name() : path.getResourceName();
    }

    /** Creating a prefab writes a real file — the panel's {@code +} lands here. */
    @Override
    public boolean addResource(IResourcePath path, PrefabFile resource) {
        if (!(path instanceof FilePath filePath)) {
            return false;
        }
        PrefabFile target = new PrefabFile(filePath.file);
        if (!target.file().isFile() && !target.write(new ESObject("Root"))) {
            return false;
        }
        contents.put(path, target);
        return true;
    }

    @Override
    public @Nullable PrefabFile removeResource(IResourcePath path) {
        PrefabFile removed = contents.remove(path);
        if (removed != null && removed.file().isFile() && !removed.file().delete()) {
            EntityStudio.LOGGER.warn("Could not delete prefab {}", removed.file());
        }
        return removed;
    }

    @Override
    public boolean checkAndUpdateResourceProvider() {
        long now = System.currentTimeMillis();
        if (now - lastScan < 500) {
            return false;
        }
        lastScan = now;
        File[] files = root.listFiles((dir, name) -> name.endsWith(PrefabFile.EXTENSION));
        Map<IResourcePath, PrefabFile> found = new LinkedHashMap<>();
        if (files != null) {
            java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName));
            for (File file : files) {
                found.put(new FilePath(file), new PrefabFile(file));
            }
        }
        if (found.keySet().equals(contents.keySet())) {
            return false;
        }
        contents.clear();
        contents.putAll(found);
        return true;
    }

    @Override
    public @NotNull Iterator<Map.Entry<IResourcePath, PrefabFile>> iterator() {
        return contents.entrySet().iterator();
    }
}

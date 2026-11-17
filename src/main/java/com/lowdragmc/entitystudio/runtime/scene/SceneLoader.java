package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where scenes live, by id, as {@link PrefabLoader} keeps prefabs:
 *
 * <pre>{@code
 * es:arenas/wither  ->  <assets>/es/scenes/arenas/wither.esscene
 * }</pre>
 */
public final class SceneLoader {

    public static final String FOLDER = "scenes";

    /** The namespace a new scene lands in. */
    public static final String DEFAULT_NAMESPACE = PrefabLoader.DEFAULT_NAMESPACE;

    private SceneLoader() {}

    public static File fileFor(ResourceLocation id) {
        return new File(folderFor(id.getNamespace()), id.getPath() + SceneFile.EXTENSION);
    }

    /** Where a save dialog opens. */
    public static File folderFor(String namespace) {
        return new File(PrefabLoader.assetsRoot(), namespace + "/" + FOLDER);
    }

    /** The id a file under a scene folder would have, or null when it is not one — a name nothing could load. */
    @Nullable
    public static ResourceLocation idFor(File file) {
        String root = PrefabLoader.assetsRoot().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/") || !path.endsWith(SceneFile.EXTENSION)) {
            return null;
        }
        String relative = path.substring(root.length() + 1, path.length() - SceneFile.EXTENSION.length());
        int folder = relative.indexOf('/' + FOLDER + '/');
        if (folder < 0) {
            return null;
        }
        String namespace = relative.substring(0, folder);
        String id = relative.substring(folder + FOLDER.length() + 2);
        return ResourceLocation.isValidNamespace(namespace) && ResourceLocation.isValidPath(id)
                ? ResourceLocation.fromNamespaceAndPath(namespace, id)
                : null;
    }

    /** What a name has to look like, for the one place a human sees the refusal. */
    public static final String NAMING_RULE = PrefabLoader.NAMING_RULE.replace("a prefab name", "a scene name");

    /** Every scene on this side, for a command's suggestions. Scans; called when a human is choosing. */
    public static List<ResourceLocation> list() {
        List<ResourceLocation> found = new ArrayList<>();
        File[] namespaces = PrefabLoader.assetsRoot().listFiles(File::isDirectory);
        if (namespaces == null) {
            return found;
        }
        for (File namespace : namespaces) {
            if (ResourceLocation.isValidNamespace(namespace.getName())) {
                collect(new File(namespace, FOLDER), namespace.getName(), "", found);
            }
        }
        return found;
    }

    private static void collect(File dir, String namespace, String prefix, List<ResourceLocation> out) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                collect(entry, namespace, prefix + entry.getName() + "/", out);
            } else if (entry.getName().endsWith(SceneFile.EXTENSION)) {
                String path =
                        prefix + entry.getName().substring(0, entry.getName().length() - SceneFile.EXTENSION.length());
                if (ResourceLocation.isValidPath(path)) {
                    out.add(ResourceLocation.fromNamespaceAndPath(namespace, path));
                }
            }
        }
    }
}

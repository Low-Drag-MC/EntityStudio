package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import java.io.File;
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

    public static final String DEFAULT_NAMESPACE = PrefabLoader.DEFAULT_NAMESPACE;

    private SceneLoader() {}

    /**
     * {@code id} when its file is inside its namespace's scene folder: an id's path may hold {@code ..}, and one a client
     * names must not reach past it.
     *
     * @throws IllegalArgumentException otherwise
     */
    public static ResourceLocation checkId(ResourceLocation id) {
        for (String segment : id.getPath().split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("not a scene id: " + id);
            }
        }
        return id;
    }

    public static File fileFor(ResourceLocation id) {
        return new File(folderFor(id.getNamespace()), id.getPath() + SceneFile.EXTENSION);
    }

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
}

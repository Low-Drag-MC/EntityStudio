package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import java.io.File;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which folder of the library a type's files go in.</b>
 *
 * <p>LDLib2 gives every resource type a provider on the library's own folder, {@code global}
 * ({@code Resource.buildBuiltin}), and lets a person add a file provider on a folder of their own —
 * "New → file" in a resource panel, remembered in that type's {@code .meta.nbt}; the panel then lists
 * each provider under its own name. {@link #folder} is that second thing done from code: assets that
 * belong together — one character's — kept in a folder of their own, with a provider on it for each
 * type they are, rather than spread through {@code global} among everything else.
 *
 * <p>⚠️ <b>A writer asks for the folder it means.</b> "The first file provider, custom ones first" is
 * how code used to find the library, and it is the order the providers happen to have been added in:
 * the first folder registered for one character would have taken every other example, test fixture,
 * clip copy and import with it.
 */
public final class ResourceFolders {

    /** {@code Resource.buildBuiltin}'s name for the provider on {@code <assets>/ldlib2/resources/global}. */
    public static final String LIBRARY = "global";

    private ResourceFolders() {}

    /** Where {@link #folder}'s folders are: beside {@code global}, where LDLib2's own per-effect folders go too. */
    public static File root() {
        return new File(LDLib2.getAssetsDir(), "ldlib2/resources");
    }

    /** The type's provider on the library's own folder, or null for a type built without one. */
    @Nullable
    public static <T> FileResourceProvider<T> library(Resource<T> resource) {
        for (var providers :
                resource.getResourceInstance().getBuiltinProviders().values()) {
            for (var provider : providers) {
                if (provider instanceof FileResourceProvider<T> files && LIBRARY.equals(files.getName())) {
                    return files;
                }
            }
        }
        return null;
    }

    /**
     * The type's provider on {@code root()/name}, added the first time it is asked for — the call the
     * resource panel's "New → file" makes, so it is remembered and listed as one a person added would be.
     *
     * <p>⚠️ Found by its folder before one is made: two providers on one folder list every file twice.
     */
    public static <T> FileResourceProvider<T> folder(Resource<T> resource, String name) {
        return at(resource, new File(root(), name));
    }

    /**
     * The type's provider on {@code dir}, wherever that folder is, added the first time it is asked for —
     * what makes files a person chose to write there show up in the type's panel (an import's separate assets,
     * when the author ticks "List in resource panels").
     */
    public static <T> FileResourceProvider<T> at(Resource<T> resource, File dir) {
        var found = find(resource, dir);
        if (found != null) {
            return found;
        }
        FileResourceProvider<T> made = new FileResourceProvider<>(resource.getResourceInstance(), dir);
        resource.getResourceInstance().addCustomProvider(made);
        return made;
    }

    /** The type's provider on {@code dir}, or null when the folder is not one — asked without making one. */
    @Nullable
    public static <T> FileResourceProvider<T> find(Resource<T> resource, File dir) {
        var instance = resource.getResourceInstance();
        for (var byType : List.of(instance.getCustomProviders(), instance.getBuiltinProviders())) {
            for (var providers : byType.values()) {
                for (var provider : providers) {
                    if (provider instanceof FileResourceProvider<T> files && sameFolder(files.resourceLocation, dir)) {
                        return files;
                    }
                }
            }
        }
        return null;
    }

    private static boolean sameFolder(File a, File b) {
        return a.getAbsoluteFile()
                .toPath()
                .normalize()
                .equals(b.getAbsoluteFile().toPath().normalize());
    }
}

package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.AssetMounts;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import com.lowdragmc.lowdraglib2.utils.PackAssets;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where each namespace's files are: in its mount when it has one ({@link AssetMounts}: in a mod's dev run, its source
 * folder), else in {@code ldlib2/assets/<namespace>/}, over what the packs hold for it — the resource packs, then the
 * mods' jars ({@link AssetFiles}). What the loaders that name files by id ({@code PrefabLoader}, {@code SceneLoader})
 * and the asset listing go through, so a mod's files are found by the same ids on both sides.
 */
public final class AssetFolders {

    /** The namespace imports go in unless they are made in another's folder. */
    public static final String IMPORT_NAMESPACE = "es";

    private static final String ASSETS = "./ldlib2/assets/";
    private static final String SOURCES = "sources";
    private static final String CACHE = "cache";

    private AssetFolders() {}

    /** The folder a namespace's files are in, whether or not it exists. */
    public static File of(String namespace) {
        return AssetMounts.directoryOf(namespace);
    }

    /**
     * Every namespace folder that is read, by namespace: those under the assets directory — the mods' jars' among them,
     * read through the layers — then the mounts. A mounted namespace's folder under the assets directory is left out,
     * as nothing reads it.
     */
    public static Map<String, File> all() {
        Map<String, File> folders = under(LDLib2.getAssetsDir());
        folders.keySet().removeIf(namespace -> AssetMounts.get(namespace) != null);
        for (AssetMounts.Mount mount : AssetMounts.all()) {
            folders.put(mount.getNamespace(), mount.getDirectory());
        }
        return folders;
    }

    /**
     * The file at a path in the library, {@code <namespace>/<path>}: in the namespace's mount when it has one, else
     * under the assets directory. What a reference {@code file(./ldlib2/assets/<namespace>/<path>)} names.
     */
    public static File fileAt(String libraryPath) {
        File mounted = AssetMounts.resolve(ASSETS + libraryPath);
        return mounted != null ? mounted : new File(LDLib2.getAssetsDir(), libraryPath);
    }

    /**
     * A file's path in the library, {@code <namespace>/<path>}, or null when it is in no namespace's folder, or in a
     * mounted namespace's folder under the assets directory, which nothing reads.
     */
    @Nullable
    public static String libraryPathOf(File file) {
        String mounted = AssetMounts.toAssetPath(file.getAbsolutePath().replace('\\', '/'));
        if (mounted != null) {
            return mounted.substring(ASSETS.length());
        }
        String root = LDLib2.getAssetsDir().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/") || path.length() == root.length() + 1) {
            return null;
        }
        String relative = path.substring(root.length() + 1);
        int slash = relative.indexOf('/');
        return AssetMounts.get(slash < 0 ? relative : relative.substring(0, slash)) == null ? relative : null;
    }

    /**
     * The id of a file at {@code <namespace's folder>/<folder>/<path><extension>}, or null when it is not one: in no
     * namespace's folder ({@link #libraryPathOf}), not under {@code folder}, or not a valid id.
     */
    @Nullable
    public static ResourceLocation idFor(File file, String folder, String extension) {
        String path = libraryPathOf(file);
        if (path == null || !path.endsWith(extension)) {
            return null;
        }
        String relative = path.substring(0, path.length() - extension.length());
        int at = relative.indexOf('/' + folder + '/');
        if (at < 0) {
            return null;
        }
        String namespace = relative.substring(0, at);
        String id = relative.substring(at + folder.length() + 2);
        return ResourceLocation.isValidNamespace(namespace) && ResourceLocation.isValidPath(id)
                ? ResourceLocation.fromNamespaceAndPath(namespace, id)
                : null;
    }

    /**
     * Where a namespace keeps the models imported into it, the managed {@code sources/} and their {@code cache/}:
     * {@code es}'s own folder for {@code es}, as it always was, and an {@code es} folder inside any other namespace's,
     * so they keep clear of the author's own folders there.
     */
    public static File importFolder(String namespace) {
        File folder = of(namespace);
        return IMPORT_NAMESPACE.equals(namespace) ? folder : new File(folder, IMPORT_NAMESPACE);
    }

    /**
     * Every namespace that can hold imports: {@code es}, then every mount, then every namespace whose imports a mod's
     * jar ships (read-only there, see {@link #isShipped}).
     */
    public static List<String> importNamespaces() {
        List<String> namespaces = new ArrayList<>();
        namespaces.add(IMPORT_NAMESPACE);
        for (AssetMounts.Mount mount : AssetMounts.all()) {
            if (!namespaces.contains(mount.getNamespace())) {
                namespaces.add(mount.getNamespace());
            }
        }
        for (String namespace : PackAssets.namespaces()) {
            if (!namespaces.contains(namespace) && AssetFiles.isDirectory(importCache(namespace))) {
                namespaces.add(namespace);
            }
        }
        return namespaces;
    }

    /**
     * Whether {@code file} is only in the packs — what a mod's jar or a resource pack ships — and so read-only: it is
     * read and copied from there, and a file of the same path of one's own lies over it ({@link AssetFiles}).
     */
    public static boolean isShipped(File file) {
        return AssetFiles.isReadOnly(file);
    }

    /**
     * What a file picker that finds assets by id shows, by the label of its row: the assets directory, then each
     * mount's folder under its namespace.
     */
    public static Map<File, String> pickerRoots() {
        Map<File, String> roots = new LinkedHashMap<>();
        File assets = LDLib2.getAssetsDir();
        roots.put(assets, assets.getName());
        for (AssetMounts.Mount mount : AssetMounts.all()) {
            roots.putIfAbsent(mount.getDirectory(), mount.getNamespace());
        }
        return roots;
    }

    /** The mods whose files can be written here: the mounted ones, those whose source folder this dev run reads. */
    public static List<String> writableMods() {
        List<String> namespaces = new ArrayList<>();
        for (AssetMounts.Mount mount : AssetMounts.all()) {
            namespaces.add(mount.getNamespace());
        }
        return namespaces;
    }

    /**
     * The namespace a model imported into {@code folder} keeps its file and cache in: the mounted mod's whose folder it
     * is in, so what a mod ships names nothing outside it; {@code es} for any other folder, as before mods had folders.
     */
    public static String importNamespaceOf(@Nullable File folder) {
        if (folder != null) {
            AssetMounts.Mount mount = AssetMounts.containing(folder);
            if (mount != null) {
                return mount.getNamespace();
            }
        }
        return IMPORT_NAMESPACE;
    }

    /** The folder a namespace's imported model files are copied into. */
    public static File importSources(String namespace) {
        return new File(importFolder(namespace), SOURCES);
    }

    /** The folder a namespace's imports are parsed into, a folder per source model. */
    public static File importCache(String namespace) {
        return new File(importFolder(namespace), CACHE);
    }

    /** Every {@link #importCache}, {@code es}'s first. */
    public static List<File> importCaches() {
        return importNamespaces().stream().map(AssetFolders::importCache).toList();
    }

    /**
     * Whether a folder, by its path in the library ({@code <namespace>/<path>}), is an import folder's {@code sources}
     * or {@code cache}: generated or binary, never an asset table. Those folders and no other: a folder of an author's
     * own that happens to be called {@code cache} is read.
     */
    public static boolean isImportData(String libraryPath) {
        int slash = libraryPath.indexOf('/');
        if (slash < 0) {
            return false;
        }
        String namespace = libraryPath.substring(0, slash);
        String rest = libraryPath.substring(slash + 1);
        String imports = IMPORT_NAMESPACE.equals(namespace) ? "" : IMPORT_NAMESPACE + "/";
        return rest.equals(imports + SOURCES) || rest.equals(imports + CACHE);
    }

    /**
     * The folders directly under {@code root}, by name: a library laid out as the assets directory is, the namespaces
     * the mods' jars hold assets in among them when it is that directory ({@link AssetFiles#list}). Every folder, a
     * name no id could hold included, since a file there is still named by its path; what looks things up by id skips
     * those itself.
     */
    public static Map<String, File> under(@Nullable File root) {
        Map<String, File> folders = new LinkedHashMap<>();
        if (root != null) {
            for (FileUtility.DirEntry entry : AssetFiles.list(root)) {
                if (entry.directory()) {
                    folders.put(entry.file().getName(), entry.file());
                }
            }
        }
        return folders;
    }

    /**
     * Every file whose name ends with {@code suffix} in the namespaces' folders, through the layers, by its path in the
     * library ({@code <namespace>/<path>}), in path order, which is the same on every machine. Imports' sources and
     * cache are not looked in ({@link #isImportData}).
     */
    public static TreeMap<String, File> collect(Map<String, File> namespaces, String suffix) {
        TreeMap<String, File> found = new TreeMap<>();
        namespaces.forEach((namespace, folder) -> collect(folder, namespace, suffix, found));
        return found;
    }

    private static void collect(File dir, String libraryPath, String suffix, Map<String, File> into) {
        for (FileUtility.DirEntry entry : AssetFiles.list(dir)) {
            File child = entry.file();
            String path = libraryPath + "/" + child.getName();
            if (entry.directory()) {
                if (!isImportData(path)) {
                    collect(child, path, suffix, into);
                }
            } else if (entry.regularFile() && child.getName().endsWith(suffix)) {
                into.put(path, child);
            }
        }
    }
}

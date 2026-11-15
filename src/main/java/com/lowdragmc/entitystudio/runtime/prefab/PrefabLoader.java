package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabTemplates;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where a {@link ResourceLocation} naming a prefab lives. One mapping, used by both sides and by the editor.
 *
 * <p>A prefab used to be named by LDLib2's editor path form ({@code file(./ldlib2/assets/.../Character.esprefab)}),
 * which sent a filesystem path over the wire and into saves (a server and client with different game directories
 * could not agree), could name nothing in a datapack or resourcepack, accepted names that can never become a
 * {@link ResourceLocation} ({@code AssetNames.fileSafe} allows a much larger set), and named a file rather than a
 * thing.
 *
 * <pre>{@code
 * es:character        ->  <assets>/es/prefabs/character.esprefab
 * es:mobs/dragon      ->  <assets>/es/prefabs/mobs/dragon.esprefab
 * }</pre>
 *
 * <p>The {@code prefabs/} segment and the extension are the loader's business, not part of the id, as with Minecraft's
 * own loaders ({@code minecraft:block/stone} is {@code assets/minecraft/models/block/stone.json}).
 *
 * <p>Resolved against the disk, deliberately, for now. The layout is the one {@code PathPackResources} uses for
 * {@code PackType.CLIENT_RESOURCES}, so reading through a {@code ResourceManager} later moves no asset. Doing it today
 * would mean choosing between {@code assets/} (which the server cannot see) and {@code data/} (which is not sent to
 * clients), a decision with a network-sync question attached; reading the folder works on both sides and prejudges
 * nothing.
 *
 * <p>Stateless. Each side's library keeps its own {@link Cache}, invalidated by the file's timestamp. One shared cache
 * would be a static table of trees reachable from both sides of a single-player game, with "callers copy it; they never
 * mutate it" the only thing keeping a template safe.
 */
public final class PrefabLoader {

    /** The folder inside a namespace, the way {@code models} or {@code textures} is. */
    public static final String FOLDER = "prefabs";

    private PrefabLoader() {}

    /** {@code <gamedir>/ldlib2/assets} — the root a namespace folder sits directly under. */
    public static File assetsRoot() {
        return LDLib2.getAssetsDir();
    }

    /** The file an id names, whether or not it exists. */
    public static File fileFor(ResourceLocation id) {
        return new File(folderFor(id.getNamespace()), id.getPath() + PrefabFile.EXTENSION);
    }

    /** The folder one namespace's prefabs live in. Where a save dialog should open. */
    public static File folderFor(String namespace) {
        return new File(assetsRoot(), namespace + "/" + FOLDER);
    }

    /**
     * The id a file under a prefab folder would have, or null when it is not one. The inverse of {@link #fileFor}, for
     * a save dialog's file; null is how the editor knows to refuse the name rather than write a file nothing can load.
     */
    @Nullable
    public static ResourceLocation idFor(File file) {
        String root = assetsRoot().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/") || !path.endsWith(PrefabFile.EXTENSION)) {
            return null;
        }
        String relative = path.substring(root.length() + 1, path.length() - PrefabFile.EXTENSION.length());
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

    /**
     * One side's baked templates over the prefab files (doc 42 §4.2): its {@link ESAssetKinds#PREFAB}
     * source, and the editor's writable library. {@code lastModified} can be second-granular: writes through
     * {@link #write} invalidate at once, but two external saves within a second may go unseen.
     */
    public static final class Cache implements PrefabUtility.Library, AssetSource {

        private final PrefabTemplates templates = new PrefabTemplates(FILES);

        @Nullable
        @Override
        public ESObject template(ResourceLocation id) {
            return templates.template(id);
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            ResourceLocation id = kind == ESAssetKinds.PREFAB ? ResourceLocation.tryParse(ref) : null;
            return id == null ? null : kind.cast(template(id));
        }

        @Override
        public void release(ESAssetKind<?> kind, String ref) {
            ResourceLocation id = kind == ESAssetKinds.PREFAB ? ResourceLocation.tryParse(ref) : null;
            if (id != null) {
                templates.release(id);
            }
        }

        @Override
        public void keep(ESAssetKind<?> kind, String ref) {
            ResourceLocation id = kind == ESAssetKinds.PREFAB ? ResourceLocation.tryParse(ref) : null;
            if (id != null) {
                templates.keep(id);
            }
        }

        @Nullable
        @Override
        public CompoundTag read(ResourceLocation id) {
            return FILES.read(id);
        }

        /** Writes the file and drops every template built from it at once. */
        @Override
        public boolean write(ResourceLocation id, CompoundTag file) {
            boolean written = new PrefabFile(fileFor(id)).writeTag(file);
            templates.invalidate(id);
            return written;
        }

        @Override
        public Collection<ResourceLocation> list() {
            return PrefabLoader.list();
        }

        @Override
        public boolean exists(ResourceLocation id) {
            return fileFor(id).isFile();
        }

        public void clear() {
            templates.clear();
        }
    }

    /** The prefab files, as a baker's source: read from {@link #fileFor}, stamped by modification time. */
    private static final PrefabTemplates.Source FILES = new PrefabTemplates.Source() {
        @Nullable
        @Override
        public CompoundTag read(ResourceLocation id) {
            return new PrefabFile(fileFor(id)).readTag();
        }

        @Override
        public long stamp(ResourceLocation id) {
            File file = fileFor(id);
            return file.isFile() ? file.lastModified() : -1L;
        }
    };

    /**
     * Every prefab installed on this side, for a command's suggestions and the editor's browser. Scans rather than
     * indexes, since an index could be stale; called when a human is choosing, never per tick.
     */
    public static List<ResourceLocation> list() {
        List<ResourceLocation> found = new ArrayList<>();
        File[] namespaces = assetsRoot().listFiles(File::isDirectory);
        if (namespaces == null) {
            return found;
        }
        for (File namespace : namespaces) {
            if (!ResourceLocation.isValidNamespace(namespace.getName())) {
                continue;
            }
            collect(new File(namespace, FOLDER), namespace.getName(), "", found);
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
            } else if (entry.getName().endsWith(PrefabFile.EXTENSION)) {
                String path =
                        prefix + entry.getName().substring(0, entry.getName().length() - PrefabFile.EXTENSION.length());
                if (ResourceLocation.isValidPath(path)) {
                    out.add(ResourceLocation.fromNamespaceAndPath(namespace, path));
                } else {
                    // put there by hand or written before the naming rule; logged rather than silently skipped, or
                    // "my prefab does not appear in the list" has nothing to go on
                    EntityStudio.LOGGER.warn(
                            "[es] {} cannot be named by a ResourceLocation, so it " + "is not loadable — {}",
                            entry.getName(),
                            NAMING_RULE);
                }
            }
        }
    }

    /** What a name has to look like, in words, for the one place a human sees the refusal. */
    public static final String NAMING_RULE =
            "a prefab name may only contain a-z, 0-9, _, -, . and / (Minecraft's ResourceLocation "
                    + "rule — capitals are not allowed)";

    /**
     * Whether {@code path} could be the path half of an id. Exposed so the save dialog can say no while the author is
     * typing, not after a library of unloadable names has been built.
     */
    public static boolean isValidName(String path) {
        return !path.isEmpty() && ResourceLocation.isValidPath(path);
    }

    /**
     * The name an automatically generated prefab would take from {@code displayName}, or null when it cannot make one.
     *
     * <p>Lowercases and refuses everything else: case is a normalisation ({@code Mannequin} and {@code mannequin} are
     * the same word), but replacing spaces, punctuation or a Chinese name invents a name the author cannot recognise or
     * search for. So the importer says so and skips, and the author names it.
     */
    @Nullable
    public static String nameFrom(String displayName) {
        String lower = displayName.toLowerCase(Locale.ROOT);
        return isValidName(lower) ? lower : null;
    }

    /** The namespace anything this mod generates lands in. */
    public static final String DEFAULT_NAMESPACE = EntityStudio.MODID;

    /** {@code es:<name>} — where a generated or newly-authored prefab goes by default. */
    public static ResourceLocation defaultId(String name) {
        return ResourceLocation.fromNamespaceAndPath(DEFAULT_NAMESPACE, name);
    }

    /** What the editor calls a prefab — its file's name, as Unity calls an asset: no namespace, no folder. */
    public static String displayName(ResourceLocation id) {
        String path = id.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Writes a tree to the file an id names, creating the folders.
     *
     * @return false when it could not be written, having said why
     */
    public static boolean write(ResourceLocation id, ESObject root) {
        File file = fileFor(id);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            EntityStudio.LOGGER.error("[es] could not create {}", parent);
            return false;
        }
        return new PrefabFile(file).write(root);
    }
}

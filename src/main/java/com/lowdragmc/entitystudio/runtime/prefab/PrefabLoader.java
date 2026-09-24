package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabTemplates;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.LDLib2;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Where a {@link ResourceLocation} naming a prefab lives.</b> One mapping, used by both sides and
 * by the editor.
 *
 * <p>A prefab used to be named by a string like {@code file(./ldlib2/assets/entitystudio/prefabs/
 * Character.esprefab)} — LDLib2's {@code IResourcePath.getPathWithType()} form. That is an
 * <i>editor</i> concept, and it was travelling over the network and into save data, which is four
 * problems in one:
 *
 * <ul>
 *   <li>a <b>filesystem path</b> crossed the wire, so a server and a client with different game
 *       directories could not agree — it worked only because single-player is one directory;</li>
 *   <li>nothing in a datapack or resourcepack could ever be named, because the parser accepted the
 *       {@code file(...)} form and nothing else;</li>
 *   <li>there was <b>no character discipline</b>: {@code AssetNames.fileSafe} keeps a name legal for
 *       a filesystem, which is a different and much larger set than a
 *       {@link ResourceLocation}'s — so names were accepted that could never become one, and the
 *       bill would arrive after a library had been built;</li>
 *   <li>and it named a file rather than a thing, so two libraries could not hold the same prefab.</li>
 * </ul>
 *
 * <h2>The mapping</h2>
 *
 * <pre>{@code
 * entitystudio:character        ->  <assets>/entitystudio/prefabs/character.esprefab
 * entitystudio:mobs/dragon      ->  <assets>/entitystudio/prefabs/mobs/dragon.esprefab
 * }</pre>
 *
 * <p>The {@code prefabs/} segment and the extension are the <b>loader's</b> business and are not
 * part of the id, which is how Minecraft's own loaders work: {@code minecraft:block/stone} is a
 * model at {@code assets/minecraft/models/block/stone.json}. So an id names a prefab, not a file.
 *
 * <p><b>Resolved against the disk, deliberately, for now.</b> The layout above is exactly the one
 * {@code PathPackResources} uses for {@code PackType.CLIENT_RESOURCES}, so the day this reads
 * through a {@code ResourceManager} instead, not one asset moves — only this class changes. Going
 * through the resource manager today would mean choosing between {@code assets/} (which the
 * <b>server</b> cannot see: {@code PackType.SERVER_DATA} resolves {@code data/}) and {@code data/}
 * (which is not sent to clients), and that is a decision with a network-sync question attached to
 * it. Reading the folder works on both sides and prejudges nothing.
 *
 * <p><b>Stateless.</b> Callers cache — {@code ServerPrefabAssets} and the editor's bridge each keep
 * their own, invalidated by the file's timestamp. One shared cache would be a static table holding
 * trees reachable from both sides of a single-player game, and the rule that keeps a template safe
 * ("callers copy it; they never mutate it") is a comment rather than a structure.
 */
public final class PrefabLoader {

    /** The folder inside a namespace, the way {@code models} or {@code textures} is. */
    public static final String FOLDER = "prefabs";

    private PrefabLoader() {
    }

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
     * The id a file under a prefab folder would have, or null when it is not one.
     *
     * <p>The inverse of {@link #fileFor}, for the editor: what a save dialog hands back is a file
     * the author picked, and what everything downstream needs is an id. Doing that arithmetic in the
     * one place that owns the mapping is what stops the two drifting apart — and answering
     * <b>null</b> is how the editor knows to refuse a name, rather than writing a file nothing can
     * ever load.
     */
    @Nullable
    public static ResourceLocation idFor(File file) {
        String root = assetsRoot().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/") || !path.endsWith(PrefabFile.EXTENSION)) {
            return null;
        }
        String relative = path.substring(root.length() + 1,
                path.length() - PrefabFile.EXTENSION.length());
        int folder = relative.indexOf('/' + FOLDER + '/');
        if (folder < 0) {
            return null;
        }
        String namespace = relative.substring(0, folder);
        String id = relative.substring(folder + FOLDER.length() + 2);
        return ResourceLocation.isValidNamespace(namespace) && ResourceLocation.isValidPath(id)
                ? ResourceLocation.fromNamespaceAndPath(namespace, id) : null;
    }

    /**
     * A resolver's baked prefabs — every nested prefab placed — rebuilt when any file one was built
     * from changes (doc 42 §4.2). {@link PrefabTemplates} over the files this class maps ids to.
     *
     * <p><b>An instance per resolver, not one static table.</b> The two sides of a single-player
     * game each hold one, which is the same arrangement they had before this class existed — a
     * shared table would put trees reachable from both sides behind one map, and the rule that keeps
     * a template safe ("callers copy it; they never mutate it") is a comment rather than a
     * structure. What is shared is the <i>code</i>.
     *
     * <p>⚠️ {@code lastModified} is second-granular on some filesystems, so two saves inside one
     * second can leave the second one unseen until something else moves the timestamp. Worth knowing
     * before spending an afternoon on "my edit did not take".
     */
    public static final class Cache implements PrefabUtility.Library {

        private final PrefabTemplates templates = new PrefabTemplates(FILES);

        /** The baked template for {@code id}, or null when there is none or it contains itself. */
        @Nullable
        @Override
        public ESObject template(ResourceLocation id) {
            return templates.template(id);
        }

        @Nullable
        @Override
        public net.minecraft.nbt.CompoundTag read(ResourceLocation id) {
            return FILES.read(id);
        }

        /**
         * Writes {@code id}'s file and drops every template built from it at once — see
         * {@link PrefabTemplates#invalidate}, and the warning on this class about timestamps.
         */
        @Override
        public boolean write(ResourceLocation id, net.minecraft.nbt.CompoundTag file) {
            boolean written = new PrefabFile(fileFor(id)).writeTag(file);
            templates.invalidate(id);
            return written;
        }

        @Override
        public java.util.Collection<ResourceLocation> list() {
            return PrefabLoader.list();
        }

        @Override
        public boolean exists(ResourceLocation id) {
            return fileFor(id).isFile();
        }

        /** Drops everything. For a server shutting down, so one world does not feed the next. */
        public void clear() {
            templates.clear();
        }
    }

    /** The prefab files, as a baker's source: read from {@link #fileFor}, stamped by modification time. */
    private static final PrefabTemplates.Source FILES = new PrefabTemplates.Source() {
        @Nullable
        @Override
        public net.minecraft.nbt.CompoundTag read(ResourceLocation id) {
            return new PrefabFile(fileFor(id)).readTag();
        }

        @Override
        public long stamp(ResourceLocation id) {
            File file = fileFor(id);
            return file.isFile() ? file.lastModified() : -1L;
        }
    };

    /**
     * Every prefab installed on this side, for a command's suggestions and the editor's browser.
     *
     * <p>Scans rather than indexes: the files are the truth, and an index would be a second answer
     * that can be stale. It is called when a human is choosing something, never per tick.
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

    private static void collect(File dir, String namespace, String prefix,
                                List<ResourceLocation> out) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                collect(entry, namespace, prefix + entry.getName() + "/", out);
            } else if (entry.getName().endsWith(PrefabFile.EXTENSION)) {
                String path = prefix + entry.getName()
                        .substring(0, entry.getName().length() - PrefabFile.EXTENSION.length());
                if (ResourceLocation.isValidPath(path)) {
                    out.add(ResourceLocation.fromNamespaceAndPath(namespace, path));
                } else {
                    // a file somebody put there by hand, or written before the naming rule existed.
                    // Said once rather than silently skipped: "my prefab does not appear in the list"
                    // is otherwise a bug report with nothing to go on
                    EntityStudio.LOGGER.warn("[es] {} cannot be named by a ResourceLocation, so it "
                            + "is not loadable — {}", entry.getName(), NAMING_RULE);
                }
            }
        }
    }

    /** What a name has to look like, in words, for the one place a human sees the refusal. */
    public static final String NAMING_RULE =
            "a prefab name may only contain a-z, 0-9, _, -, . and / (Minecraft's ResourceLocation "
                    + "rule — capitals are not allowed)";

    /**
     * Whether {@code path} could be the path half of an id.
     *
     * <p>Exposed so the save dialog can say no <b>while the author is typing</b> rather than after
     * they have committed to a name. A rule enforced only at the far end of a pipeline is a rule
     * that gets discovered by having a library full of things that cannot be loaded.
     */
    public static boolean isValidName(String path) {
        return !path.isEmpty() && ResourceLocation.isValidPath(path);
    }

    /**
     * The name an automatically-generated prefab would take from {@code displayName}, or null when
     * that name cannot make one.
     *
     * <p><b>Lowercases, and refuses everything else.</b> Case is the one difference that is a
     * normalisation rather than a rename — {@code Mannequin} and {@code mannequin} are the same word
     * and a person reading the folder is not surprised. Anything beyond that (spaces, punctuation,
     * a Chinese name) is a <i>different</i> name, and inventing one produces files whose names the
     * author cannot recognise and cannot search for. So the importer says so and skips, and the
     * author names it themselves.
     */
    @Nullable
    public static String nameFrom(String displayName) {
        String lower = displayName.toLowerCase(java.util.Locale.ROOT);
        return isValidName(lower) ? lower : null;
    }

    /** The namespace anything this mod generates lands in. */
    public static final String DEFAULT_NAMESPACE = "entitystudio";

    /** {@code entitystudio:<name>} — where a generated or newly-authored prefab goes by default. */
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

    /**
     * Writes what an <b>import</b> produced for {@code id} — unless a person has saved that file,
     * which is never overwritten ({@link PrefabFile#mayBeRegenerated}).
     *
     * <p>{@code build} runs only once the answer is yes, because building a character's tree is the
     * expensive half of an import and most imports of a known model end here with "no".
     *
     * @return true when a file was written
     */
    public static boolean writeGenerated(ResourceLocation id, java.util.function.Supplier<ESObject> build) {
        PrefabFile prefab = new PrefabFile(fileFor(id));
        if (!prefab.mayBeRegenerated()) {
            return false;
        }
        ESObject root = build.get();
        return root != null && prefab.writeGenerated(root);
    }
}

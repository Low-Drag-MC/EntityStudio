package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabWriter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * Reading and writing a {@code .esprefab} — a document whose whole content is one object tree
 * (design doc 17).
 *
 * <p>Deliberately a handle plus static IO rather than "the tree itself is the resource value":
 * the resource panel lists every prefab in the library and would otherwise deserialise all of
 * them just to draw a row of names. The tree is read when something actually needs it.
 *
 * <p>Lives in {@code runtime} because the entity path has to load these without the editor —
 * a client that has never opened the editor still has to draw its entities.
 */
public record PrefabFile(File file) {

    public static final String EXTENSION = ".esprefab";
    private static final String VERSION_KEY = "version";
    private static final String ROOT_KEY = "root";
    /**
     * Present, and true, only on a file an import wrote and nobody has saved since.
     *
     * <p>It is what makes "regenerate an outdated import" safe. That rule used to be decided by the
     * file's <b>path</b> — anything at a source's default id with an older version was rewritten from
     * the model — and a path cannot tell an import's output from the prefab the author has spent a week
     * on under the same name. So bumping {@link #VERSION} would have overwritten every one of those the
     * next time its source was opened. The editor writes {@link #toTag}, which never carries this key,
     * so the first save by a person is also what takes the file out of the importer's hands.
     */
    private static final String GENERATED_KEY = "generated";
    /**
     * 8 — a child entry may be a <b>nested prefab</b>: a record naming another prefab and how this
     * occurrence of it differs, instead of a subtree (doc 42 §3). A build that does not know records
     * would read one as a nameless object and drop it on its next save, so it has to refuse the file
     * instead — which {@link #fromTag} does for any version above its own. (Components carry their
     * own id since the same line of work; a build without them simply ignores the key.)
     *
     * <p>7 — every distance in a tree is in blocks, because the import scale is baked <b>through</b> the
     * skeleton, the vertices and the clips rather than left on the rig's root joint. So a bone is a
     * fifth of a block long, a collider radius of 0.3 is 0.3 blocks, and nothing needs a conversion.
     *
     * <p>4: asset references are paths, and components name the objects they drive: a skinned
     * renderer carries its {@code bones[]} and an animation its rig, both baked at import.
     *
     * <p>An older tree still loads. Its name references still resolve while nothing collides, and
     * unbound bones show as unbound in the inspector with a warning to match. An older file that an
     * import generated <b>and nobody has saved since</b> ({@link #GENERATED_KEY}) is regenerated
     * instead, since re-deriving it costs nothing and leaving it would mean a character in its bind
     * pose — or, worse, another model's geometry. A file a person saved is never regenerated.
     */
    public static final int VERSION = 8;

    /**
     * <b>What an import writes, by generation</b> — apart from {@link #VERSION}, which is the format.
     *
     * <p>1 — a source's default prefab is a <b>variant</b> of its model prefab (doc 42 §8): a record
     * of the model and nothing else, where it used to be a copy of the model's whole tree. A default
     * an import wrote at an earlier generation and nobody has saved since is written again, as the
     * variant; one a person saved never is.
     */
    public static final int IMPORT_GENERATION = 1;
    private static final String IMPORT_GENERATION_KEY = "importGeneration";
    /**
     * Present, and true, on a <b>model prefab</b>: what an import makes of a model, written again at
     * every import — derived data, like the cache it is built from. Nobody edits one; a variant of it
     * is what an author works on (doc 42 §8, Unity's model prefab).
     */
    private static final String MODEL_KEY = "model";

    /** Display name: the file name without the extension. */
    public String name() {
        String fileName = file.getName();
        return fileName.endsWith(EXTENSION)
                ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
    }

    /** The version this file was written with, or 0 when it is missing or unreadable. */
    public int version() {
        CompoundTag tag = readQuietly();
        return tag == null ? 0 : tag.getInt(VERSION_KEY);
    }

    /** Whether an import wrote this file and nobody has saved it since. See {@link #GENERATED_KEY}. */
    public boolean isGenerated() {
        return isGenerated(readQuietly());
    }

    /** Whether a saved prefab's tag is an import's output that nobody has saved since. */
    public static boolean isGenerated(@Nullable CompoundTag tag) {
        return tag != null && tag.getBoolean(GENERATED_KEY);
    }

    /**
     * <b>Whether an import may write this file</b>: when it does not exist, or when an import wrote it
     * with an older {@link #VERSION} and nobody has saved it since.
     *
     * <p>Never a file a person saved, however old — that one is read and migrated instead
     * ({@link #fromTag}), because it may be the only copy of their work.
     */
    public boolean mayBeRegenerated() {
        if (!file.isFile()) {
            return true;
        }
        CompoundTag tag = readQuietly();
        return tag != null && tag.getBoolean(GENERATED_KEY)
                && (tag.getInt(VERSION_KEY) < VERSION || tag.getInt(IMPORT_GENERATION_KEY) < IMPORT_GENERATION);
    }

    /** Whether this is a model prefab — an import's derived output, see {@link #MODEL_KEY}. */
    public boolean isModel() {
        CompoundTag tag = readQuietly();
        return tag != null && isModel(tag);
    }

    /** Whether a saved prefab's tag is a model prefab's. */
    public static boolean isModel(@Nullable CompoundTag tag) {
        return tag != null && tag.getBoolean(MODEL_KEY);
    }

    /**
     * A model prefab's saved form: {@code root} as a prefab, marked as an import's derived output.
     * Whoever writes it compares first ({@code SourceCache}): written again only when what it says
     * changed, so a re-import that changes nothing does not look like a changed source to every
     * document holding a variant — and never over a file a person made at that path.
     *
     * @param source the model file it was imported from, as the source library names it — what "Open
     *               Model" hands to the operating system (Unity opens an FBX in its external tool)
     */
    public static CompoundTag modelTag(ESObject root, String source) {
        CompoundTag tag = toTag(root);
        tag.putBoolean(GENERATED_KEY, true);
        tag.putBoolean(MODEL_KEY, true);
        tag.putString(MODEL_SOURCE_KEY, source);
        return tag;
    }

    private static final String MODEL_SOURCE_KEY = "modelSource";

    /** The model file a model prefab was imported from, or null for any other prefab. */
    @Nullable
    public static String modelSource(@Nullable CompoundTag tag) {
        return isModel(tag) && tag.contains(MODEL_SOURCE_KEY) ? tag.getString(MODEL_SOURCE_KEY) : null;
    }

    @Nullable
    private CompoundTag readQuietly() {
        try {
            return file.isFile() ? NbtIo.read(file.toPath()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Reads the object tree with no library to place nested prefabs from: each one it holds becomes
     * a stand-in that keeps its record. For a caller that only looks; anything that uses the tree
     * reads it through {@link #readTree(PrefabBaker.Templates)}.
     *
     * @return null when the file is missing or unreadable — callers degrade rather than throw,
     *         because a prefab referenced by an entity may simply not be installed on this client
     */
    @Nullable
    public ESObject readTree() {
        return readTree(id -> null);
    }

    /** Reads the object tree, placing every nested prefab it names from {@code templates}. */
    @Nullable
    public ESObject readTree(PrefabBaker.Templates templates) {
        CompoundTag tag = readTag();
        return tag == null ? null : fromTag(tag, templates);
    }

    /** The file as saved, or null when it is missing or unreadable. */
    @Nullable
    public CompoundTag readTag() {
        if (!file.isFile()) {
            return null;
        }
        try {
            return NbtIo.read(file.toPath());
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read prefab {}", file, e);
            return null;
        }
    }

    public boolean write(ESObject root) {
        return writeTag(toTag(root));
    }

    /**
     * Writes a tree <b>as an import's output</b>, which an import may later regenerate
     * ({@link #mayBeRegenerated}). Only the importer calls this; anything a person saves goes
     * through {@link #write} and loses the mark.
     */
    public boolean writeGenerated(ESObject root) {
        CompoundTag tag = toTag(root);
        tag.putBoolean(GENERATED_KEY, true);
        tag.putInt(IMPORT_GENERATION_KEY, IMPORT_GENERATION);
        return writeTag(tag);
    }

    /** Writes a prefab's saved form as it is — for an Apply, which has the tag already. */
    boolean writeTag(CompoundTag tag) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new java.io.IOException("cannot create " + parent);
            }
            NbtIo.write(tag, file.toPath());
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write prefab {}", file, e);
            return false;
        }
    }

    /**
     * <b>The whole of the {@code .esprefab} format, in one place.</b>
     *
     * <p>Static and separate from the file IO because two things produce this shape: the runtime
     * writer above, and the editor, whose <i>document</i> is a prefab ({@code ESPrefabProject}).
     * A project would otherwise be serialized in LDLib2's {@code {meta, data}} envelope, which would
     * make {@code .esprefab} mean one thing when the editor wrote it and another when an import did
     * — and the failure would not be an exception, it would be a prefab that draws nothing.
     */
    public static CompoundTag toTag(ESObject root) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(VERSION_KEY, VERSION);
        // every occurrence of a nested prefab as a record, not as the objects it placed (doc 42 §3)
        tag.put(ROOT_KEY, new PrefabWriter().write(root));
        return tag;
    }

    /**
     * The inverse, with no library to place nested prefabs from — each becomes a stand-in that keeps
     * its record. See {@link #fromTag(CompoundTag, PrefabBaker.Templates)}.
     */
    @Nullable
    public static ESObject fromTag(@Nullable CompoundTag tag) {
        return fromTag(tag, id -> null);
    }

    /**
     * The inverse: the tree, with every nested prefab placed from {@code templates}. Null for a tag
     * that is not a prefab, or is from a build newer than this one.
     */
    @Nullable
    public static ESObject fromTag(@Nullable CompoundTag tag, PrefabBaker.Templates templates) {
        if (tag == null || !tag.contains(ROOT_KEY)) {
            return null;
        }
        int version = tag.getInt(VERSION_KEY);
        if (version > VERSION) {
            // written by a newer build: refuse rather than silently loading a tree whose unknown
            // keys we would drop on the next save
            EntityStudio.LOGGER.error("A prefab is version {} but this build understands {}",
                    version, VERSION);
            return null;
        }
        ESObject root = new PrefabBaker(templates).read(tag.getCompound(ROOT_KEY));
        if (root != null && version < 7) {
            intoBlocks(root);
        }
        return root;
    }

    /**
     * <b>Versions before 7: a tree whose distances are not in blocks.</b>
     *
     * <p>There have been two wrong shapes and this converts either into the right one, which is
     * simply: <b>every number in the tree is a distance in blocks and no transform carries a scale
     * nobody asked for</b>. The import puts the model's own scale into the skeleton, the vertices and
     * the clips as it writes them, which is where Unreal's {@code ImportUniformScale} goes and why a
     * UE skeleton's bones are in centimetres rather than 100 on a scaled root.
     *
     * <ul>
     *   <li><b>The rig root carries a scale</b> (what the previous build wrote). Distribute it: every
     *       position below the rig, and every distance a component authored down there, times that
     *       scale — then the root goes back to 1.</li>
     *   <li><b>Nothing is scaled anywhere and {@code unitHeight} is in the exporter's units</b> (the
     *       build before that, where the renderer divided at draw time). Then the whole tree is in
     *       those units and the factor is {@code AUTHORED_HEIGHT / unitHeight}.</li>
     * </ul>
     *
     * <p>⚠️ Done on read rather than by rewriting the library once: the same file is read by a client
     * that may never open the editor, and a migration that ran in only one of them would be a size
     * that depends on who is looking. The result is the size the prefab has always appeared at.
     */
    private static void intoBlocks(ESObject root) {
        // ⚠️ Always, whichever shape this is: one build put the factor on the PREFAB root's
        // transform, and a scale left there would multiply whatever the branches below do.
        root.transform().localScale().set(1f, 1f, 1f);
        ESObject rig = rigRootOf(root);
        float onRig = rig == null ? 1f : rig.transform().localScale().x();
        if (rig != null && Math.abs(onRig - 1f) > 1.0E-4f) {
            rig.transform().localScale().set(1f, 1f, 1f);
            // ⚠️ Below the rig only, and not the rig's own position: the root joint's translation was
            // already scaled by the import (it is the one joint the old bake reached), and so is
            // anything above it, which lives in the model root's space.
            for (ESObject child : rig.childObjects()) {
                scaleDistances(child, onRig);
            }
            return;
        }
        float unit = root.unitHeight();
        if (unit <= 1.0E-4f || Math.abs(unit - ESObject.AUTHORED_HEIGHT) < 1.0E-4f) {
            return;   // never measured, or already in blocks
        }
        scaleDistances(root, ESObject.AUTHORED_HEIGHT / unit);
        root.setUnitHeight(ESObject.AUTHORED_HEIGHT);
    }

    /** Multiplies every position and every authored distance in a subtree — not rotations, not scales. */
    private static void scaleDistances(ESObject from, float factor) {
        from.forEachInSubtree(object -> {
            object.transform().localPosition().mul(factor);
            for (ESComponent component : object.components()) {
                component.scaleAuthoredOffsets(factor);
            }
        });
    }

    /** The object the rig hangs from, as the prefab itself recorded it. */
    @Nullable
    private static ESObject rigRootOf(ESObject root) {
        ESObject[] found = new ESObject[1];
        root.forEachInSubtree(object -> {
            for (ESComponent component : object.components()) {
                if (found[0] == null && component instanceof PoseSourceComponent source) {
                    found[0] = source.rootBone().resolve(root);
                }
            }
        });
        return found[0];
    }
}

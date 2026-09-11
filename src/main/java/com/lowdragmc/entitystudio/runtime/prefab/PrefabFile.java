package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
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
     * 6 — every distance in a tree is in blocks, because the import scale is baked into the assets.
     *
     * <p>4: asset references are paths, and components name the objects they drive: a skinned
     * renderer carries its {@code bones[]} and an animation its rig, both baked at import.
     *
     * <p>An older tree still loads. Its name references still resolve while nothing collides, and
     * unbound bones show as unbound in the inspector with a warning to match. An older file that an
     * <i>import</i> generated is regenerated instead, since re-deriving it costs nothing and
     * leaving it would mean a character in its bind pose — or, worse, another model's geometry.
     */
    public static final int VERSION = 6;

    /** Display name: the file name without the extension. */
    public String name() {
        String fileName = file.getName();
        return fileName.endsWith(EXTENSION)
                ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
    }

    /** The version this file was written with, or 0 when it is missing or unreadable. */
    public int version() {
        try {
            CompoundTag tag = NbtIo.read(file.toPath());
            return tag == null ? 0 : tag.getInt(VERSION_KEY);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Reads the object tree.
     *
     * @return null when the file is missing or unreadable — callers degrade rather than throw,
     *         because a prefab referenced by an entity may simply not be installed on this client
     */
    @Nullable
    public ESObject readTree() {
        try {
            return fromTag(NbtIo.read(file.toPath()));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read prefab {}", file, e);
            return null;
        }
    }

    public boolean write(ESObject root) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new java.io.IOException("cannot create " + parent);
            }
            NbtIo.write(toTag(root), file.toPath());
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
        tag.put(ROOT_KEY, root.serialize());
        return tag;
    }

    /** The inverse. Null for a tag that is not a prefab, or is from a build newer than this one. */
    @Nullable
    public static ESObject fromTag(@Nullable CompoundTag tag) {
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
        ESObject root = ESObject.deserialize(tag.getCompound(ROOT_KEY));
        if (root != null && version < 6) {
            intoBlocks(root);
        }
        return root;
    }

    /**
     * <b>Versions before 6: a tree built before the import knew how big the model should be.</b>
     *
     * <p>Until 6 an import left the model at whatever scale it was exported in — the Khronos fox is
     * 79 units tall — and the <i>renderer</i> divided by {@code unitHeight} at draw time to fit the
     * prefab to whatever entity happened to carry it. The fit is asked for at import now
     * ({@code ImportSettings.fitHeight}) and lands where Unreal's {@code ImportUniformScale} lands:
     * on the asset, as the rig's root bind scale. So a tree written before that has a rig root of 1
     * and would be drawn at its raw exported size — a fox 79 blocks tall.
     *
     * <p>Two things are converted, and only two:
     * <ul>
     *   <li><b>the rig root's scale</b>, which is where the import puts it now — found through the
     *       pose source's own {@code rootBone}, so it is the object the importer would have written
     *       to rather than a guess at which child is the skeleton;</li>
     *   <li><b>a collider's offset</b>, which was in the bone's units while its radius was in blocks.
     *       One component, two unit systems, and it is why a 0.3-block hurt volume was drawn seven
     *       millimetres across. After this both are blocks.</li>
     * </ul>
     *
     * <p>⚠️ Done on read rather than by rewriting the library once: the same file is read by a client
     * that may never open the editor, and a migration that ran in only one of them would be a size
     * that depends on who is looking. The result is the size the prefab has always appeared at.
     */
    private static void intoBlocks(ESObject root) {
        float unit = root.unitHeight();
        if (unit <= 1e-4f) {
            return;   // never measured: nothing says what units it is in, so leave it alone
        }
        float k = ESObject.AUTHORED_HEIGHT / unit;
        // ⚠️ …including undoing the one build that put the factor on the prefab root's transform.
        root.transform().localScale().set(1f, 1f, 1f);
        ESObject rig = rigRootOf(root);
        if (rig != null) {
            rig.transform().localScale().mul(k);
        }
        root.forEachInSubtree(object -> {
            for (ESComponent component : object.components()) {
                component.scaleAuthoredOffsets(k);
            }
        });
        root.setUnitHeight(ESObject.AUTHORED_HEIGHT);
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

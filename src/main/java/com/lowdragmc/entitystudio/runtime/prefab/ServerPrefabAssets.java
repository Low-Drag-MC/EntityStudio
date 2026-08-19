package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * What the server side may know about assets: <b>the tree, and nothing that only exists to be
 * looked at</b>.
 *
 * <p>Doc 17 §3' settles the principle — "the tree is entity data, present on both sides; only the
 * assets are client-only" — and this is where the line is actually drawn. A prefab template is
 * structure: it says an object carries a renderer, which joint it hangs off, which prefab is nested
 * inside it. The server needs all of that to hold a tree whose components can be addressed by the
 * same path on both sides. It does not need the geometry, the textures, the compiled pose graph or a
 * blend space, because it draws nothing and evaluates no animation graph (doc 16 §4.1).
 *
 * <p>This is the same split Unreal cooks: a dedicated server package keeps the objects and strips
 * their audio-visual payload ({@code FStripDataFlags::AudioVisual}), rather than removing the
 * objects. The one thing Unreal deliberately does <i>not</i> strip is the root motion of an
 * animation, because the server stays authoritative over movement — that is the next thing to add
 * here, and it is why {@link #clip} is called out below rather than lumped in with the rest.
 *
 * <p><b>Prefab files have to be present.</b> Nothing here reads the editor's library — {@code
 * runtime} may not — so a reference resolves by the path it was saved with. On an integrated server
 * that is the same file the editor wrote. A dedicated server needs those files shipped to it, which
 * is a distribution question this class cannot answer; an unresolved reference degrades to an
 * entity with no tree, which is the same thing a client without the asset already does.
 */
public final class ServerPrefabAssets implements PrefabAssets.Resolver {

    /** The serialized form of a file-backed reference, as written into a {@code .esprefab}. */
    private static final String FILE_PREFIX = "file(";

    private record Cached(long modified, ESObject tree) {
    }

    /** Parsed trees, keyed by reference and invalidated by the file's timestamp. */
    private final Map<String, Cached> prefabs = new HashMap<>();

    /**
     * The template tree of a prefab.
     *
     * <p>Parsed once and re-read only when the file's timestamp moves, for the same reason the
     * editor's resolver caches: spawning an entity must not mean reading and deserializing a file,
     * and a crowd of a thousand must not mean reading it a thousand times.
     */
    @Nullable
    @Override
    public synchronized ESObject prefabTemplate(String ref) {
        File file = fileFor(ref);
        if (file == null || !file.isFile()) {
            return null;
        }
        long modified = file.lastModified();
        Cached cached = prefabs.get(ref);
        if (cached != null && cached.modified() == modified) {
            return cached.tree();
        }
        ESObject tree = new PrefabFile(file).readTree();
        if (tree == null) {
            return null;
        }
        prefabs.put(ref, new Cached(modified, tree));
        return tree;
    }

    /**
     * The path a reference names, or null when it is not one this side can open.
     *
     * <p>Only the {@code file(...)} form, which is what an import writes. A reference in any other
     * form belongs to a provider the server does not have, and answering "no" is right.
     */
    @Nullable
    private static File fileFor(String ref) {
        if (!ref.startsWith(FILE_PREFIX) || !ref.endsWith(")")) {
            return null;
        }
        String path = ref.substring(FILE_PREFIX.length(), ref.length() - 1);
        if (path.isEmpty()) {
            return null;
        }
        try {
            return new File(path);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("unreadable prefab reference '{}'", ref);
            return null;
        }
    }

    /** Drops every parsed tree. For a server shutting down, so one world does not feed the next. */
    public synchronized void clear() {
        prefabs.clear();
    }

    // ---- everything below is client-only, on purpose ----

    /**
     * Geometry. Never on the server: it exists to be drawn, and nothing here draws.
     *
     * <p>A hit query against an animated body will want bone positions, not vertices — that is
     * {@code SkinnedMeshRendererComponent.boneMatrices()}, which is structure and already works
     * wherever the tree does.
     */
    @Nullable
    @Override
    public Mesh mesh(String ref) {
        return null;
    }

    @Nullable
    @Override
    public MaterialData material(String ref) {
        return null;
    }

    /**
     * Animation data.
     *
     * <p>Null today because the server evaluates no animation. It is the first of these that will
     * stop being null: montage root motion is server-authoritative (doc 16 §4.2), and what the
     * server needs for it is one curve out of one clip — not a rig, not a graph, not a pose.
     */
    @Nullable
    @Override
    public Clip clip(String ref) {
        return null;
    }

    @Nullable
    @Override
    public Skeleton skeleton(String ref) {
        return null;
    }

    @Nullable
    @Override
    public BlendSpace blendSpace(String ref) {
        return null;
    }

    /** The compiled pose graph. The server does not run one — doc 16 §4.1, and that rule stands. */
    @Nullable
    @Override
    public CompoundTag blueprintIr(String ref) {
        return null;
    }

    @Nullable
    @Override
    public CompoundTag blueprintEventGraph(String ref) {
        return null;
    }
}

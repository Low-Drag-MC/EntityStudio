package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Works out which source model to preview a clip with.
 *
 * <p><b>The clip does not say, and deliberately never will.</b> A clip is skeleton-independent by
 * design (doc 05 §1) — its tracks bind to joints by name, late, against whatever rig it is played
 * on. Writing a preview model into the asset would couple every clip to one model for the sake of
 * a viewport, and the reference would then be one more thing that can rot, on an asset the runtime
 * reads. So the answer is inferred here and, when inference fails, asked of the author in the
 * editor's Basic Settings, where it lives only as long as the view does.
 *
 * <p>Two levels, most specific first:
 *
 * <ol>
 *   <li><b>Where the file is.</b> An imported clip lives at {@code cache/<source-uuid>/animation/},
 *       so the uuid in its own path names the model it came out of. Exact, no guessing.</li>
 *   <li><b>Which rig knows its joint names.</b> Otherwise — a copy saved anywhere the author liked,
 *       which is the only kind of clip that can be edited — score every skeleton by how many of the
 *       clip's joints it has, and take the best. A clip authored for a rig names that rig's
 *       joints; a rig that has none of them scores zero and is never picked.</li>
 * </ol>
 *
 * <p>⚠️ <b>Both levels only ever answer with a source that has geometry.</b> An animation-only
 * export — a Mixamo {@code idle.glb}, say — imports a skeleton and clips and no meshes, and
 * {@code PrefabBuilder.instantiate} returns null for one: there is nothing to put in a viewport. So
 * the clip that came out of it is right about where it came from and useless as an answer, and the
 * first level has to fall through to the second, which finds the character rig that shares its
 * joint names. That is the whole reason level two exists for imported clips too and not only for
 * copies — and it is how a clip library is shared across models without retargeting.
 */
public final class ClipPreviewSource {

    /** A skeleton has to know this share of the clip's joints before it counts as a match. */
    private static final float MATCH_THRESHOLD = 0.5f;

    private ClipPreviewSource() {
    }

    /**
     * @param clipPath where the clip is stored, if it is stored anywhere yet.
     * @return a serialized {@code es_source} reference, or {@code ""} when nothing convincing was
     *         found — an empty answer the author can fill in beats a confident wrong model.
     */
    public static String infer(@Nullable IResourcePath clipPath, @Nullable Clip clip) {
        String fromPath = sourceRefForUuid(cacheUuidOf(clipPath));
        if (!fromPath.isEmpty()) {
            return fromPath;
        }
        return sourceRefForUuid(cacheUuidOf(bestMatchingSkeletonPath(clip)));
    }

    /**
     * The source uuid a cache path belongs to: {@code .../cache/<uuid>/<kind>/<name>.es_*.nbt}.
     *
     * <p>The folder is checked by name rather than against {@code SourceCache.cacheDir}, so this
     * still works for a path that came in over a reference rather than off this machine's disk.
     */
    @Nullable
    public static String cacheUuidOf(@Nullable IResourcePath path) {
        if (!(path instanceof FilePath filePath)) {
            return null;
        }
        File kindDir = filePath.file.getParentFile();
        if (kindDir == null) {
            return null;
        }
        File uuidDir = kindDir.getParentFile();
        if (uuidDir == null || uuidDir.getParentFile() == null) {
            return null;
        }
        return "cache".equals(uuidDir.getParentFile().getName()) ? uuidDir.getName() : null;
    }

    /** The {@code es_source} reference of the model that owns a cache folder, if it can be shown. */
    private static String sourceRefForUuid(@Nullable String uuid) {
        if (uuid == null || uuid.isEmpty() || !hasGeometry(uuid)) {
            return "";
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            SourceModel source = entry.getValue();
            if (uuid.equals(source.uuid())) {
                return entry.getKey().getPathWithType();
            }
        }
        return "";
    }

    /**
     * Whether a source imported any meshes.
     *
     * <p>{@code PrefabBuilder.instantiate} returns null without them, so a source that has none
     * cannot be previewed at all — and answering with one would leave an empty viewport and no
     * indication of why.
     */
    private static boolean hasGeometry(String uuid) {
        String[] meshes = new File(SourceCache.cacheDir(uuid), "mesh").list();
        return meshes != null && meshes.length > 0;
    }

    /**
     * The skeleton that knows the most of this clip's joints, or null when none knows enough.
     *
     * <p>Scored over <i>distinct</i> joint names: a clip keys translation, rotation and scale on the
     * same joint, and counting tracks would let a rig that happens to have one heavily-keyed joint
     * outrank one that has every joint but one.
     */
    @Nullable
    public static IResourcePath bestMatchingSkeletonPath(@Nullable Clip clip) {
        if (clip == null || clip.trackCount() == 0) {
            return null;
        }
        Set<String> joints = new HashSet<>();
        for (int i = 0; i < clip.trackCount(); i++) {
            joints.add(clip.track(i).jointName());
        }
        IResourcePath best = null;
        float bestScore = MATCH_THRESHOLD;
        for (var entry : AssetLookup.listEntries(SkeletonResource.INSTANCE)) {
            String uuid = cacheUuidOf(entry.getKey());
            if (uuid == null || !hasGeometry(uuid)) {
                continue;   // a rig with no meshes is not something a viewport can show
            }
            Skeleton skeleton = entry.getValue();
            int hits = 0;
            for (String joint : joints) {
                if (skeleton.indexOf(joint) >= 0) {
                    hits++;
                }
            }
            float score = hits / (float) joints.size();
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey();
            }
        }
        return best;
    }
}

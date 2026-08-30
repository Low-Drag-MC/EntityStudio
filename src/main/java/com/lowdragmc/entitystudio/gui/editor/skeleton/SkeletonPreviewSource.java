package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipPreviewSource;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Works out which model to show a skeleton on.
 *
 * <p>The rig itself does not have to say — a freshly imported one never does, and the answer is
 * derivable. Two levels, most specific first, the same shape {@code ClipPreviewSource} uses and for
 * the same reasons:
 *
 * <ol>
 *   <li><b>Where the file is.</b> An imported rig lives at {@code cache/<source-uuid>/skeleton/}, so
 *       the uuid in its own path names the model it came out of. Exact, no guessing.</li>
 *   <li><b>Which model has these bones.</b> Otherwise — a rig copied out to somewhere the author
 *       liked, which is the only kind that can be edited — score every source by how many of this
 *       rig's joints its own skeleton has, and take the best.</li>
 * </ol>
 *
 * <p>Level two is not a nicety: <b>a copy is exactly the case that has no cache folder left</b>, and
 * a copy is the only editable rig there is. Without it, every skeleton an author can actually work
 * on would open with an empty viewport.
 */
public final class SkeletonPreviewSource {

    /** A source has to know this share of the rig's joints before it counts as a match. */
    private static final float MATCH_THRESHOLD = 0.5f;

    private SkeletonPreviewSource() {
    }

    /**
     * @return the source model reference to preview with, or {@code ""} — an empty answer the author
     *         can fill in beats a confident wrong model.
     */
    public static String infer(@Nullable IResourcePath path, @Nullable Skeleton skeleton) {
        String fromPath = sourceForUuid(ClipPreviewSource.cacheUuidOf(path));
        if (!fromPath.isEmpty()) {
            return fromPath;
        }
        return bestMatchingSource(skeleton);
    }

    /** The {@code es_source} entry a cache folder belongs to. */
    private static String sourceForUuid(@Nullable String uuid) {
        if (uuid == null || uuid.isEmpty()) {
            return "";
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (uuid.equals(entry.getValue().uuid())) {
                return entry.getKey().getPathWithType();
            }
        }
        return "";
    }

    /**
     * The source whose own imported rig knows the most of these joints.
     *
     * <p>Read off the cached skeleton file rather than through the resource library, because the
     * question is about a <i>source</i> and the library indexes rigs, not the pairing — and going the
     * other way would mean scoring every rig against every source.
     */
    private static String bestMatchingSource(@Nullable Skeleton skeleton) {
        if (skeleton == null || skeleton.jointCount() == 0) {
            return "";
        }
        Set<String> joints = new HashSet<>();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            joints.add(skeleton.joint(i).name());
        }
        String best = "";
        float bestScore = MATCH_THRESHOLD;
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            Skeleton candidate = importedSkeleton(entry.getValue());
            if (candidate == null) {
                continue;
            }
            int hits = 0;
            for (String joint : joints) {
                if (candidate.indexOf(joint) >= 0) {
                    hits++;
                }
            }
            float score = hits / (float) joints.size();
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey().getPathWithType();
            }
        }
        return best;
    }

    @Nullable
    private static Skeleton importedSkeleton(SourceModel source) {
        File[] files = new File(SourceCache.cacheDir(source.uuid()), "skeleton")
                .listFiles((dir, name) -> name.endsWith(".nbt"));
        if (files == null || files.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = NbtIo.read(files[0].toPath());
            return wrapper != null && wrapper.contains("data")
                    ? SkeletonCodec.read(wrapper.getCompound("data")) : null;
        } catch (Exception e) {
            return null;   // an unreadable cache entry is simply not a candidate
        }
    }
}

package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Which subject to preview an asset on when the asset does not say: Persona's fallback chain
 * ({@code FPersonaToolkit::GetPreviewMesh}), in our terms:
 *
 * <ol>
 *   <li>what was recorded for the asset — in its file's editor segment (the caller checks that first, it holds the
 *       file) or in the library sidecar ({@link EditorMeta}) for an asset that cannot be written;</li>
 *   <li>what the skeleton it is authored for recorded — {@code USkeleton::PreviewSkeletalMesh} — when the caller names
 *       one;</li>
 *   <li>the Source Model it was imported from, read off its own cache path — Unreal's asset family. Exact, and it
 *       answers with the whole model: every mesh, so a clip of a character with a body and a sword previews both;</li>
 *   <li>the source whose rig knows its joint names — for a clip or a rig copied out of the cache, which is the only
 *       kind that can be edited and the one that has no cache path left.</li>
 * </ol>
 *
 * <p>The answer is a Source Model in every level but the first: inference never invents a prefab, because a prefab is
 * a choice — which of the several a source may have been built into.
 *
 * <p>Only sources with geometry are answers at levels three and four. An animation-only export (a Mixamo
 * {@code idle.glb}) imports a skeleton and clips and no meshes, and previewing on it shows nothing; the clip that came
 * out of it is right about where it came from and useless as a subject, so the chain goes on to the rig that shares
 * its joints. (A source with no geometry still builds as a bare rig when an author names it by hand: see
 * {@link PreviewRig}.)
 */
public final class PreviewSubjects {

    /** A skeleton has to know this share of the clip's or rig's joints before it counts as a match. */
    private static final float MATCH_THRESHOLD = 0.5f;

    /**
     * What a built-in skeleton previews on, by its name: Unreal's {@code USkeleton::PreviewSkeletalMesh} for a rig that
     * has no file to record one in and no source it was imported from.
     */
    private static final Map<String, PreviewSubject> BUILT_IN_SKELETONS = new ConcurrentHashMap<>();

    /** What any other built-in asset (e.g. a physics asset) previews on, by its display name. */
    private static final Map<String, PreviewSubject> BUILT_IN_ASSETS = new ConcurrentHashMap<>();

    private PreviewSubjects() {}

    public static void registerBuiltInSkeleton(String skeletonName, PreviewSubject subject) {
        BUILT_IN_SKELETONS.put(skeletonName, subject);
    }

    public static void registerBuiltInAsset(String assetName, PreviewSubject subject) {
        BUILT_IN_ASSETS.put(assetName, subject);
    }

    private static PreviewSubject builtInFor(@Nullable IResourcePath path) {
        if (path == null) {
            return PreviewSubject.NONE;
        }
        PreviewSubject subject = BUILT_IN_SKELETONS.get(AssetLookup.displayName(path));
        return subject != null && resolves(subject) ? subject : PreviewSubject.NONE;
    }

    private static PreviewSubject builtInAssetFor(@Nullable IResourcePath path) {
        if (path == null) {
            return PreviewSubject.NONE;
        }
        PreviewSubject subject = BUILT_IN_ASSETS.get(AssetLookup.displayName(path));
        return subject != null && resolves(subject) ? subject : PreviewSubject.NONE;
    }

    /**
     * @param assetPath        where the asset is stored, if anywhere yet
     * @param clip             the clip, for the joint-name level; null for an asset that is not one
     * @param skeleton         the rig, for the joint-name level; null for an asset that is not one
     * @param skeletonRef      the skeleton the asset is authored for, or {@code ""} — level two
     */
    public static PreviewSubject infer(
            @Nullable IResourcePath assetPath,
            @Nullable Clip clip,
            @Nullable Skeleton skeleton,
            @Nullable String skeletonRef) {
        // a record is followed only while what it names exists: a deleted prefab or source is
        // skipped and the chain goes on, rather than an empty viewport for a choice the author
        // cannot see any more (the record itself stays — the thing may come back)
        PreviewSubject recorded = EditorMeta.previewSubject(assetPath);
        if (resolves(recorded)) {
            return recorded;
        }
        if (skeletonRef != null && !skeletonRef.isEmpty()) {
            PreviewSubject ofRig = recordedForSkeleton(skeletonRef);
            if (resolves(ofRig)) {
                return ofRig;
            }
        }
        PreviewSubject fromPath = sourceWithGeometry(cacheUuidOf(assetPath));
        if (!fromPath.isEmpty()) {
            return fromPath;
        }
        if (clip != null) {
            IResourcePath rig = bestMatchingSkeletonPath(clip);
            PreviewSubject fromJoints = sourceWithGeometry(cacheUuidOf(rig));
            if (!fromJoints.isEmpty()) {
                return fromJoints;
            }
            PreviewSubject builtIn = builtInFor(rig);
            if (!builtIn.isEmpty()) {
                return builtIn;
            }
        }
        if (skeleton != null) {
            PreviewSubject builtIn = builtInFor(assetPath);
            return builtIn.isEmpty() ? bestMatchingSource(skeleton) : builtIn;
        }
        return PreviewSubject.NONE;
    }

    /** What a skeleton asset recorded for itself — the sidecar, or the source it was imported from. */
    public static PreviewSubject recordedForSkeleton(String skeletonRef) {
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef);
        // its path is its reference — not a search of the library for it, which reads every skeleton
        // in front of it (AssetLookup.pathOf)
        IResourcePath path = skeleton == null ? null : AssetLookup.pathOf(SkeletonResource.INSTANCE, skeletonRef);
        if (path == null) {
            return PreviewSubject.NONE;
        }
        PreviewSubject recorded = EditorMeta.previewSubject(path);
        if (!recorded.isEmpty()) {
            return recorded;
        }
        PreviewSubject builtIn = builtInFor(path);
        return builtIn.isEmpty() ? sourceWithGeometry(cacheUuidOf(path)) : builtIn;
    }

    /** For a skeleton asset: the sidecar's record, else where the rig lives and whose bones it has. */
    public static PreviewSubject inferForSkeleton(@Nullable IResourcePath assetPath, @Nullable Skeleton skeleton) {
        return infer(assetPath, null, skeleton, "");
    }

    /**
     * Whether a subject still names something a viewport can stand up. What the chain follows: a
     * record whose prefab or source has since been deleted is passed over, not shown as an empty
     * viewport — and so is a prefab with no rig (a camera-only prefab, say), which has nothing to
     * pose however much it exists.
     */
    public static boolean resolves(PreviewSubject subject) {
        return switch (subject.kind()) {
            case NONE -> false;
            case SOURCE_MODEL -> AssetLookup.findByRef(SourceModelResource.INSTANCE, subject.ref()) != null;
            case PREFAB -> {
                ResourceLocation id = ResourceLocation.tryParse(subject.ref());
                yield id != null
                        && (AssetFiles.isFile(PrefabLoader.fileFor(id)) || Prefabs.has(id))
                        && !PreviewRig.skeletonRefOf(subject).isEmpty();
            }
        };
    }

    /**
     * For an asset whose bodies sit on bones by name — a physics asset: the sidecar's record, else a registered
     * built-in preview for it, else the source model it lives under, else the source or built-in whose skeleton knows
     * its bones.
     */
    public static PreviewSubject inferForBones(@Nullable IResourcePath assetPath, Set<String> boneNames) {
        PreviewSubject recorded = EditorMeta.previewSubject(assetPath);
        if (resolves(recorded)) {
            return recorded;
        }
        PreviewSubject builtIn = builtInAssetFor(assetPath);
        if (!builtIn.isEmpty()) {
            return builtIn;
        }
        PreviewSubject fromPath = sourceWithGeometry(cacheUuidOf(assetPath));
        if (!fromPath.isEmpty()) {
            return fromPath;
        }
        IResourcePath rig = bestMatchingSkeletonPath(boneNames);
        if (rig == null) {
            return PreviewSubject.NONE;
        }
        PreviewSubject fromJoints = sourceWithGeometry(cacheUuidOf(rig));
        if (!fromJoints.isEmpty()) {
            return fromJoints;
        }
        return builtInFor(rig);
    }

    /**
     * For an asset made of clips — a blend space: the sidecar's record, else what the first sample clip that resolves
     * would preview on.
     */
    public static PreviewSubject inferForSamples(@Nullable IResourcePath assetPath, List<String> clipRefs) {
        PreviewSubject recorded = EditorMeta.previewSubject(assetPath);
        if (resolves(recorded)) {
            return recorded;
        }
        for (String ref : clipRefs) {
            Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
            // its path is its reference — not a search of the library for the clip (AssetLookup.pathOf)
            IResourcePath clipPath = clip == null ? null : AssetLookup.pathOf(ClipResource.INSTANCE, ref);
            if (clip != null && clipPath != null) {
                PreviewSubject ofClip = infer(clipPath, clip, null, "");
                if (!ofClip.isEmpty()) {
                    return ofClip;
                }
            }
        }
        return PreviewSubject.NONE;
    }

    /** What to call a subject on screen: the source's display name, the prefab's id, or {@code ""}. */
    public static String displayName(PreviewSubject subject) {
        return switch (subject.kind()) {
            case NONE -> "";
            case SOURCE_MODEL -> AssetLookup.displayName(subject.ref());
            case PREFAB -> subject.ref();
        };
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

    /** The {@code es_source} entry a cache folder belongs to, as a subject — when it has meshes. */
    public static PreviewSubject sourceWithGeometry(@Nullable String uuid) {
        if (uuid == null || uuid.isEmpty()) {
            return PreviewSubject.NONE;
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (uuid.equals(entry.getValue().uuid())) {
                return hasGeometry(entry.getValue())
                        ? PreviewSubject.source(entry.getKey().getPathWithType())
                        : PreviewSubject.NONE;
            }
        }
        return PreviewSubject.NONE;
    }

    private static boolean hasGeometry(SourceModel source) {
        String[] meshes = new File(SourceCache.cacheDir(source), "mesh").list();
        return meshes != null && meshes.length > 0;
    }

    /**
     * The skeleton that knows the most of this clip's joints, or null when none knows enough.
     *
     * <p>Scored over distinct joint names: a clip keys translation, rotation and scale on the same joint, and counting
     * tracks would let a rig that happens to have one heavily-keyed joint outrank one that has every joint but one.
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
        return bestMatchingSkeletonPath(joints);
    }

    /** The skeleton that knows the most of {@code joints}, or null when none knows enough. */
    @Nullable
    public static IResourcePath bestMatchingSkeletonPath(@Nullable Set<String> joints) {
        if (joints == null || joints.isEmpty()) {
            return null;
        }
        IResourcePath best = null;
        float bestScore = MATCH_THRESHOLD;
        for (var entry : AssetLookup.listEntries(SkeletonResource.INSTANCE)) {
            // only a rig a source with geometry still owns: a cache folder left behind by a source deleted or
            // re-imported under a new uuid holds the very same rig, sorts wherever its uuid falls, and resolves to no
            // subject — a copied clip matched to one on a tie previewed nothing. A built-in rig with a preview counts
            // too.
            if (sourceWithGeometry(cacheUuidOf(entry.getKey())).isEmpty()
                    && builtInFor(entry.getKey()).isEmpty()) {
                continue;
            }
            float score = share(joints, entry.getValue());
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey();
            }
        }
        return best;
    }

    /** The source whose own imported rig knows the most of these joints, as a subject. */
    public static PreviewSubject bestMatchingSource(@Nullable Skeleton skeleton) {
        if (skeleton == null || skeleton.jointCount() == 0) {
            return PreviewSubject.NONE;
        }
        Set<String> joints = new HashSet<>();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            joints.add(skeleton.joint(i).name());
        }
        String best = "";
        float bestScore = MATCH_THRESHOLD;
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            SourceModel source = entry.getValue();
            if (!hasGeometry(source)) {
                continue;
            }
            Skeleton candidate = importedSkeleton(source);
            if (candidate == null) {
                continue;
            }
            float score = share(joints, candidate);
            if (score > bestScore) {
                bestScore = score;
                best = entry.getKey().getPathWithType();
            }
        }
        return PreviewSubject.source(best);
    }

    private static float share(Set<String> joints, Skeleton skeleton) {
        int hits = 0;
        for (String joint : joints) {
            if (skeleton.indexOf(joint) >= 0) {
                hits++;
            }
        }
        return hits / (float) joints.size();
    }

    /** Read off the cached skeleton file: the question is about a source, and the library indexes rigs. */
    @Nullable
    private static Skeleton importedSkeleton(SourceModel source) {
        // through the layers: a mod's jar may ship the cache
        File skeleton = SourceCache.firstCached(source, "skeleton", ".nbt");
        if (skeleton == null) {
            return null;
        }
        try {
            CompoundTag wrapper = AssetFile.readNbt(skeleton);
            return wrapper != null && wrapper.contains("data") ? SkeletonCodec.read(wrapper.getCompound("data")) : null;
        } catch (Exception e) {
            return null; // an unreadable cache entry is simply not a candidate
        }
    }
}

package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which subject to preview an asset on when the asset does not say</b> — Persona's fallback
 * chain ({@code FPersonaToolkit::GetPreviewMesh}, {@code PersonaToolkit.cpp:270-322}), in our terms:
 *
 * <ol>
 *   <li>what was <b>recorded</b> for the asset — in its file's editor segment (the caller checks
 *       that first, it holds the file) or in the library sidecar ({@link EditorMeta}) for an asset
 *       that cannot be written;</li>
 *   <li>what the <b>skeleton it is authored for</b> recorded — {@code USkeleton::PreviewSkeletalMesh}
 *       — when the caller names one;</li>
 *   <li>the <b>Source Model it was imported from</b>, read off its own cache path — Unreal's asset
 *       family. Exact, no guessing, and it answers with the whole model: every mesh, so a clip of a
 *       character with a body and a sword previews both;</li>
 *   <li>the source whose rig <b>knows its joint names</b> — for a clip or a rig copied out of the
 *       cache, which is the only kind that can be edited and the one that has no cache path left.</li>
 * </ol>
 *
 * <p>The answer is a Source Model in every level but the first: inference never invents a prefab,
 * because a prefab is a choice — which of the several a source may have been built into.
 *
 * <p>⚠️ Only sources <b>with geometry</b> are answers at levels three and four. An animation-only
 * export — a Mixamo {@code idle.glb} — imports a skeleton and clips and no meshes, and previewing
 * on it shows nothing; the clip that came out of it is right about where it came from and useless
 * as a subject, so the chain goes on to the rig that shares its joints. (A source with no geometry
 * still builds as a bare rig when an author names it by hand: see {@link PreviewRig}.)
 */
public final class PreviewSubjects {

    /** A skeleton has to know this share of the clip's or rig's joints before it counts as a match. */
    private static final float MATCH_THRESHOLD = 0.5f;

    private PreviewSubjects() {}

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
            PreviewSubject fromJoints = sourceWithGeometry(cacheUuidOf(bestMatchingSkeletonPath(clip)));
            if (!fromJoints.isEmpty()) {
                return fromJoints;
            }
        }
        if (skeleton != null) {
            return bestMatchingSource(skeleton);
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
        return recorded.isEmpty() ? sourceWithGeometry(cacheUuidOf(path)) : recorded;
    }

    /**
     * For a skeleton asset: the sidecar's record, a pre-sidecar file's own {@code previewSource},
     * else where the rig lives and whose bones it has.
     */
    public static PreviewSubject inferForSkeleton(@Nullable IResourcePath assetPath, @Nullable Skeleton skeleton) {
        PreviewSubject recorded = recordedOrLegacy(assetPath);
        return resolves(recorded) ? recorded : infer(assetPath, null, skeleton, "");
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
                        && PrefabLoader.fileFor(id).isFile()
                        && !PreviewRig.skeletonRefOf(subject).isEmpty();
            }
        };
    }

    /**
     * For an asset made of clips — a blend space: the sidecar's record, a pre-sidecar file's own
     * {@code previewSource}, else what the first sample clip that resolves would preview on.
     */
    public static PreviewSubject inferForSamples(@Nullable IResourcePath assetPath, List<String> clipRefs) {
        PreviewSubject recorded = recordedOrLegacy(assetPath);
        if (resolves(recorded)) {
            return recorded;
        }
        for (String ref : clipRefs) {
            Clip clip =
                    AssetLookup.findByRef(com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE, ref);
            // its path is its reference — not a search of the library for the clip (AssetLookup.pathOf)
            IResourcePath clipPath = clip == null
                    ? null
                    : AssetLookup.pathOf(com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE, ref);
            if (clip != null && clipPath != null) {
                PreviewSubject ofClip = infer(clipPath, clip, null, "");
                if (!ofClip.isEmpty()) {
                    return ofClip;
                }
            }
        }
        return PreviewSubject.NONE;
    }

    /**
     * What the sidecar recorded for an asset — or, once, what its file recorded under the old
     * {@code previewSource} key, <b>moved into the sidecar</b> on sight: the codecs no longer write
     * the key, so the next save would have dropped the author's choice.
     */
    public static PreviewSubject recordedOrLegacy(@Nullable IResourcePath assetPath) {
        PreviewSubject recorded = EditorMeta.previewSubject(assetPath);
        if (!recorded.isEmpty()) {
            return recorded;
        }
        PreviewSubject legacy = legacySourceOf(assetPath);
        if (!legacy.isEmpty()) {
            EditorMeta.setPreview(assetPath, legacy, "");
        }
        return legacy;
    }

    /** The {@code previewSource} a skeleton or blend space file wrote before the sidecar existed, or {@link PreviewSubject#NONE}. */
    public static PreviewSubject legacySourceOf(@Nullable IResourcePath assetPath) {
        if (!(assetPath instanceof FilePath filePath) || !filePath.file.isFile()) {
            return PreviewSubject.NONE;
        }
        try {
            net.minecraft.nbt.CompoundTag wrapper = net.minecraft.nbt.NbtIo.read(filePath.file.toPath());
            if (wrapper == null || !wrapper.contains("data", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                return PreviewSubject.NONE;
            }
            return PreviewSubject.legacySource(wrapper.getCompound("data").getString("previewSource"));
        } catch (Exception e) {
            return PreviewSubject.NONE; // an unreadable file is simply not a record
        }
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
     * The subject a file that recorded a bare <b>mesh</b> reference (the clip and montage editors'
     * first shape) meant: the source that mesh was imported from, whole.
     */
    public static PreviewSubject forLegacyMesh(@Nullable String meshRef) {
        if (meshRef == null || meshRef.isEmpty()) {
            return PreviewSubject.NONE;
        }
        return sourceWithGeometry(cacheUuidOf(IResourcePath.parse(meshRef)));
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
        if (uuid == null || uuid.isEmpty() || !hasGeometry(uuid)) {
            return PreviewSubject.NONE;
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (uuid.equals(entry.getValue().uuid())) {
                return PreviewSubject.source(entry.getKey().getPathWithType());
            }
        }
        return PreviewSubject.NONE;
    }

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
            // ⚠️ Only a rig a source with geometry still owns. A cache folder left behind by a source
            // that was deleted or re-imported under a new uuid holds the very same rig, sorts wherever
            // its uuid falls, and resolves to no subject — winning the tie there was a copied clip
            // that previewed nothing
            if (sourceWithGeometry(cacheUuidOf(entry.getKey())).isEmpty()) {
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
            if (!hasGeometry(source.uuid())) {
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
        File[] files = new File(SourceCache.cacheDir(source.uuid()), "skeleton")
                .listFiles((dir, name) -> name.endsWith(".nbt"));
        if (files == null || files.length == 0) {
            return null;
        }
        try {
            CompoundTag wrapper = NbtIo.read(files[0].toPath());
            return wrapper != null && wrapper.contains("data") ? SkeletonCodec.read(wrapper.getCompound("data")) : null;
        } catch (Exception e) {
            return null; // an unreadable cache entry is simply not a candidate
        }
    }
}

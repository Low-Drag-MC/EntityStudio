package com.lowdragmc.entitystudio.gui.editor.preview;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What an animation asset is previewed on</b> — the one reference every animation editor
 * holds (design doc 26 §A.3.1), where there used to be three shapes: a mesh plus a skeleton, a
 * Source Model, a Source Model plus a skeleton override.
 *
 * <p>Two kinds of thing can stand in a viewport:
 * <ul>
 *   <li>a <b>Source Model</b> — an imported file: every mesh it brought, its skeleton, the
 *       materials its manifest names. Unreal's {@code USkeletalMesh}: one reference that carries
 *       its own rig and default materials. What inference answers, so an imported clip previews
 *       on the whole model it came out of without anyone choosing;</li>
 *   <li>a <b>Prefab</b> — the assembled character: the meshes it kept, the materials the author
 *       gave them (the built-in player skin among them), the props it attached. What an author picks
 *       to see the finished thing. Unreal's {@code UPreviewMeshCollection} and Preview Animation
 *       Blueprint, in one.</li>
 * </ul>
 *
 * <p>The <i>skeleton</i> an asset is authored for is a separate question ({@code targetSkeleton} on
 * a blueprint, the skeleton override on a clip) and stays one: a subject brings a rig, and an
 * override re-binds the subject's bones by name to another.
 *
 * <p>Stored under the asset's editor-only segment as {@code previewKind}/{@code previewRef}, or in
 * the library's editor sidecar for an asset that cannot be written ({@link EditorMeta}). A file
 * from before this record existed carried a bare Source Model reference ({@code previewSource}),
 * which {@link #legacySource} reads.
 */
public record PreviewSubject(Kind kind, String ref) {

    public enum Kind {
        NONE,
        SOURCE_MODEL,
        PREFAB
    }

    public static final PreviewSubject NONE = new PreviewSubject(Kind.NONE, "");

    public static final String KIND_TAG = "previewKind";
    public static final String REF_TAG = "previewRef";

    public PreviewSubject {
        ref = ref == null ? "" : ref;
        kind = kind == null || ref.isEmpty() ? Kind.NONE : kind;
        if (kind == Kind.NONE) {
            ref = "";
        }
    }

    public static PreviewSubject source(@Nullable String sourceRef) {
        return new PreviewSubject(Kind.SOURCE_MODEL, sourceRef);
    }

    public static PreviewSubject prefab(@Nullable String prefabId) {
        return new PreviewSubject(Kind.PREFAB, prefabId);
    }

    /** A pre-record file's bare Source Model reference; empty reads as {@link #NONE}. */
    public static PreviewSubject legacySource(@Nullable String previewSource) {
        return source(previewSource);
    }

    public boolean isEmpty() {
        return kind == Kind.NONE;
    }

    public boolean isSourceModel() {
        return kind == Kind.SOURCE_MODEL;
    }

    public boolean isPrefab() {
        return kind == Kind.PREFAB;
    }

    /** The Source Model reference when this is one, else {@code ""} — for rows and callers that only speak sources. */
    public String sourceRef() {
        return isSourceModel() ? ref : "";
    }

    public String prefabId() {
        return isPrefab() ? ref : "";
    }

    /** Writes this into an editor segment; nothing at all for {@link #NONE}, so an untouched file stays untouched. */
    public void write(CompoundTag tag) {
        tag.remove(KIND_TAG);
        tag.remove(REF_TAG);
        if (!isEmpty()) {
            tag.putString(KIND_TAG, kind.name());
            tag.putString(REF_TAG, ref);
        }
    }

    /** What an editor segment recorded, or {@link #NONE}. */
    public static PreviewSubject read(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(KIND_TAG, Tag.TAG_STRING)) {
            return NONE;
        }
        Kind kind;
        try {
            kind = Kind.valueOf(tag.getString(KIND_TAG));
        } catch (IllegalArgumentException unknown) {
            return NONE;
        }
        return new PreviewSubject(kind, tag.getString(REF_TAG));
    }

    @Override
    public String toString() {
        return switch (kind) {
            case NONE -> "PreviewSubject[none]";
            case SOURCE_MODEL -> "PreviewSubject[source " + ref + "]";
            case PREFAB -> "PreviewSubject[prefab " + ref + "]";
        };
    }
}

package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One row of the timeline.
 *
 * <p>The row set mirrors Unreal's Animation Sequence editor exactly, because that is what this
 * editor is for — <b>Notifies / Curves / Additive Layer Tracks</b>, each under a header row, and
 * <b>no row for the animation's own bone curves</b>. Unreal does not show those either:
 * {@code grep BoneAnimationTracks Editor/Persona/} returns nothing, and its three
 * {@code RefreshTracks()} implementations create no root for bone data
 * ({@code AnimModel_AnimSequenceBase.cpp:165-188}).
 *
 * <p>That absence is the whole correction this rewrite is about. A clip imported from a mocap
 * export has a key on every joint on every frame; drawing them is a wall of diamonds that tells the
 * author nothing and lets them edit nothing useful. The base animation is made in Blender or Maya.
 * This window is for what gets attached to it afterwards.
 *
 * <p>Tracks are <b>derived from the document on every rebuild</b>, never stored. They are cheap
 * value objects; the mutable per-row UI state lives in {@link ClipTrackUIState}, keyed by the
 * track's {@link #key()} so it survives the rebuild that a structural edit causes.
 */
public interface ClipTrack {

    /**
     * Stable identity across rebuilds — {@code "curves"}, {@code "curve:FootIK"},
     * {@code "additive:mixamorig_Hips"}.
     *
     * <p>Not object identity: a rebuild makes new track objects out of the document, so a map keyed
     * by the object would lose every row's expansion state on the first edit.
     */
    String key();

    /**
     * A {@link net.minecraft.network.chat.Component} rather than a string key: a header's name is a
     * translation ("Notifies") while a curve's is the author's own text ("FootIK"), and passing both
     * through {@code translatable()} would silently look up a user-typed name as a key.
     */
    net.minecraft.network.chat.Component displayName();

    /** The editor that draws and drives this row. Stateless singleton; see {@link ClipTrackEditor}. */
    ClipTrackEditor editor();

    /** Nesting depth, for the header column's indent. */
    default int depth() {
        return 0;
    }

    /** Rows nested under this one, shown only while it is expanded. */
    default List<ClipTrack> children() {
        return List.of();
    }

    /** True for a row that only groups others — "Notifies", "Curves", "Additive Layer Tracks". */
    default boolean isHeader() {
        return false;
    }

    /**
     * Flattens a track tree into the rows actually on screen, honouring each header's expansion.
     *
     * @param expanded asked for each track — of the track and not of its key, because whether a
     *                 row starts open is its editor's decision (a group does, a curve does not).
     */
    static List<ClipTrack> flatten(List<ClipTrack> roots, java.util.function.Predicate<ClipTrack> expanded) {
        List<ClipTrack> out = new ArrayList<>();
        for (ClipTrack track : roots) {
            collect(track, expanded, out);
        }
        return out;
    }

    private static void collect(ClipTrack track, java.util.function.Predicate<ClipTrack> expanded,
                                List<ClipTrack> out) {
        out.add(track);
        if (!expanded.test(track)) {
            return;
        }
        for (ClipTrack child : track.children()) {
            collect(child, expanded, out);
        }
    }

    /** A grouping row with a fixed name and a list of children — Unreal's three root rows. */
    record Group(String key, net.minecraft.network.chat.Component displayName, String addLabelKey,
                 int depth, List<ClipTrack> children, @Nullable Runnable onAdd) implements ClipTrack {
        @Override
        public ClipTrackEditor editor() {
            return GroupTrackEditor.INSTANCE;
        }

        @Override
        public boolean isHeader() {
            return true;
        }
    }
}

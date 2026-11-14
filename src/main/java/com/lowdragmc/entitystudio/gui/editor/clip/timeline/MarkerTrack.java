package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

/**
 * The sync marker lane.
 *
 * <p>One lane, where notifies have several: a
 * {@link com.lowdragmc.entitystudio.core.clip.SyncMarker} has no lane field and, unlike a notify's
 * {@code TrackIndex}, could not sensibly grow one. Markers are matched by name, and a name is already
 * the grouping an author needs; two lanes of {@code LeftFoot} would mean nothing to the follower
 * resolving them.
 *
 * <p>Unreal draws its sync markers inside the notify panel ({@code SAnimNotifyTrack} carries both).
 * Ours is a sibling root, because the notify root in this editor is a group with its own add-menu,
 * and a differently-behaved kind of point under "Notifies" makes an author think a marker fires.
 */
public record MarkerTrack() implements ClipTrack {

    /**
     * Not {@code "sync_markers"}: that is the group row's key, and per-row UI state is kept in one map
     * keyed by this string. Sharing it handed this lane the group's plain {@link ClipTrackUIState},
     * without the selection or drag fields, and the editor crashed on the first frame the row was
     * built. The notify lanes avoid it by accident ({@code "notifies"} vs {@code "notify:0"}).
     */
    @Override
    public String key() {
        return "sync_marker:0";
    }

    @Override
    public Component displayName() {
        return Component.translatable("es.clip.timeline.sync_markers");
    }

    @Override
    public ClipTrackEditor editor() {
        return MarkerTrackEditor.INSTANCE;
    }
}

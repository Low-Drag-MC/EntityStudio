package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

/**
 * The sync marker lane.
 *
 * <p>One lane, like {@link NotifyTrack}, and for a simpler reason: a
 * {@link com.lowdragmc.entitystudio.core.clip.SyncMarker} has no lane field and — unlike a notify's
 * {@code TrackIndex} — could not sensibly grow one. Markers are matched by <b>name</b>, and a name
 * is already the grouping an author needs; two lanes of {@code LeftFoot} would mean nothing to the
 * follower resolving them.
 *
 * <p>Unreal draws its sync markers inside the notify panel rather than in a root of their own
 * ({@code SAnimNotifyTrack} carries both). Ours is a sibling root instead, because the notify root
 * in this editor is a group with its own add-menu and putting a second, differently-behaved kind of
 * point under "Notifies" is the sort of thing that makes an author think a marker fires.
 */
public record MarkerTrack() implements ClipTrack {

    /**
     * ⚠️ <b>Not {@code "sync_markers"}</b> — that is the group row's key, and per-row UI state is
     * kept in one map keyed by this string. Sharing it handed this lane the group's state, which is
     * a plain {@link ClipTrackUIState} with none of the selection or drag fields, and the editor
     * crashed on the first frame the row was built. The notify lane avoids it by accident
     * ({@code "notifies"} vs {@code "notify:0"}); this one has to avoid it on purpose.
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

package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

/**
 * One notify lane.
 *
 * <p>Unreal keeps several ({@code FAnimNotifyTrack}, and a notify's {@code TrackIndex} is
 * <b>runtime-visible sort priority</b>, not just visual placement — {@code AnimTypes.h:356}). We
 * ship one, because {@link com.lowdragmc.entitystudio.core.clip.ClipEvent} has no lane field to
 * order by; adding lanes later means adding that field and honouring it in
 * {@code Clip}'s event sort. Written down so the day someone wants lanes, the ordering
 * consequence is already on the table.
 */
public record NotifyTrack(int laneIndex) implements ClipTrack {

    @Override
    public String key() {
        return "notify:" + laneIndex;
    }

    @Override
    public Component displayName() {
        return Component.translatable("es.clip.timeline.notify_lane", laneIndex + 1);
    }

    @Override
    public ClipTrackEditor editor() {
        return NotifyTrackEditor.INSTANCE;
    }

    @Override
    public int depth() {
        return 1;
    }
}

package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

/**
 * One notify lane — Unreal's {@code FAnimNotifyTrack}.
 *
 * <p>A notify's lane is its {@code track}, and the track is <b>runtime-visible sort priority</b>,
 * not just visual placement ({@code AnimTypes.h:358}): two notifies at one instant fire in lane
 * order, which {@code Clip} honours in its sort. The document says how many lanes there are
 * ({@code ClipDocument.notifyLaneCount}); the timeline makes one of these per lane.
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

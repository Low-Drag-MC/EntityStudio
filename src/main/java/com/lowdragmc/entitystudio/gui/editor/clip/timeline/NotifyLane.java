package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

/**
 * One notify track as a timeline row — Unreal's {@code FAnimNotifyTrack} on screen.
 *
 * <p>A notify's track is its {@code track} index, and the index is <b>runtime-visible sort
 * priority</b>, not just visual placement ({@code AnimTypes.h:358}): two notifies at one instant
 * fire in track order, which {@code Clip} honours in its sort. The name is the author's; the
 * header shows it and lets it be retyped.
 *
 * @param index the track index
 * @param name  the track's name at the time the rows were built
 */
public record NotifyLane(int index, String name) implements ClipTrack {

    @Override
    public String key() {
        return "notify:" + index;
    }

    @Override
    public Component displayName() {
        return Component.literal(name);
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

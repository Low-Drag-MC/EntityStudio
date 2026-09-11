package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * One notify track as a timeline row — Unreal's {@code FAnimNotifyTrack} on screen.
 *
 * <p>A notify's track is its {@code track} index, and the index is <b>runtime-visible sort
 * priority</b>, not just visual placement ({@code AnimTypes.h:358}): two notifies at one instant
 * fire in track order, which {@code Clip} honours in its sort. The name is the author's; the
 * header shows it and lets it be retyped.
 *
 * @param index    the track index
 * @param name     the track's name at the time the rows were built
 * @param children the keyed rows of the notifies on this track — an FX notify's property animations
 *                 ({@link FxDriveTrack}), which are authored over their own window and so are only
 *                 legible beside it. Empty for a track whose notifies animate nothing, and a row
 *                 with no children has no expander at all.
 */
public record NotifyLane(int index, String name, List<ClipTrack> children) implements ClipTrack {

    public NotifyLane(int index, String name) {
        this(index, name, List.of());
    }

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

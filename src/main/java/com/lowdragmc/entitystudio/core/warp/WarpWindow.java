package com.lowdragmc.entitystudio.core.warp;

/**
 * One warp window of a bound montage — Unreal's {@code FMotionWarpingWindowData}
 * ({@code MotionWarpingComponent.h:39-52}) with the modifier already made from its notify.
 *
 * @param index    its position in the scan order: montage-track windows first, then each slot
 *                 track's segments' clip windows. Stable for an asset, so a modifier's state is
 *                 keyed on it and two ends of a connection mean the same window by the same number
 * @param start    track seconds; clamped into the montage
 * @param end      track seconds; clamped into the montage
 * @param modifier what the window does to the root motion
 * @param source   where it came from, for a warning that names it
 */
public record WarpWindow(int index, float start, float end, RootMotionModifier modifier, String source) {

    public WarpWindow {
        if (modifier == null) {
            throw new IllegalArgumentException("a warp window needs a modifier");
        }
        source = source == null ? "" : source;
    }

    /** Unreal's relevance test: {@code prev >= start && prev < end} ({@code MotionWarpingComponent.cpp:453}). */
    public boolean contains(float trackPosition) {
        return trackPosition >= start && trackPosition < end;
    }

    public float duration() {
        return end - start;
    }
}

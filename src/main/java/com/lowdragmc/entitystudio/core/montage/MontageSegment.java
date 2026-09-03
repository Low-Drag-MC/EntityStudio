package com.lowdragmc.entitystudio.core.montage;

import java.util.Objects;

/**
 * A stretch of one clip laid on a slot track — Unreal's {@code FAnimSegment}
 * ({@code AnimCompositeBase.h:67-222}).
 *
 * <p>Two time axes meet here and the names keep them apart: <b>track position</b> is seconds along
 * the montage; <b>anim position</b> is seconds inside the clip. {@link #animPositionAt} converts
 * the first into the second exactly as {@code FAnimSegment::GetAnimationData} does
 * ({@code AnimCompositeBase.cpp:37-70}), including a negative play rate running the clip from
 * {@link #animEnd} backwards.
 *
 * @param clipName  the clip, by the name a {@code ClipResolver} knows — resolved when the montage
 *                  is played, not here (the same shape as {@code BlendSpace.Sample})
 * @param startPos  where on the track the segment starts
 * @param animStart first clip second used
 * @param animEnd   last clip second used; {@code animEnd - animStart} is one lap
 * @param playRate  clip seconds per track second; negative plays backwards; ~0 reads as 1
 * @param loopCount laps; at least 1
 */
public record MontageSegment(String clipName, float startPos, float animStart, float animEnd,
                             float playRate, int loopCount) {

    /** Below this a play rate is treated as 1 — {@code GetValidPlayRate}'s {@code IsNearlyZero}. */
    public static final float MIN_RATE = 1e-6f;

    public MontageSegment {
        Objects.requireNonNull(clipName, "clipName");
        if (Float.isNaN(startPos) || startPos < 0f) {
            throw new IllegalArgumentException("segment '" + clipName + "' starts at " + startPos);
        }
        if (Float.isNaN(animStart) || Float.isNaN(animEnd) || animStart < 0f || animEnd < animStart) {
            throw new IllegalArgumentException("segment '" + clipName + "' uses clip range ["
                    + animStart + ", " + animEnd + "]");
        }
        if (Float.isNaN(playRate)) {
            throw new IllegalArgumentException("segment '" + clipName + "' has NaN play rate");
        }
        if (loopCount < 1) {
            throw new IllegalArgumentException("segment '" + clipName + "' loops " + loopCount + " times");
        }
    }

    /** The whole clip once at rate 1 — what dropping a clip on a track makes. */
    public MontageSegment(String clipName, float startPos, float clipDuration) {
        this(clipName, startPos, 0f, clipDuration, 1f, 1);
    }

    /** {@code GetValidPlayRate}: the authored rate, or 1 when it is too close to zero to divide by. */
    public float validPlayRate() {
        return Math.abs(playRate) < MIN_RATE ? 1f : playRate;
    }

    /** One lap of clip time. */
    public float animLength() {
        return animEnd - animStart;
    }

    /** {@code FAnimSegment::GetLength}: track seconds this segment occupies. */
    public float length() {
        return loopCount * animLength() / Math.abs(validPlayRate());
    }

    /** {@code GetEndPos}. */
    public float endPos() {
        return startPos + length();
    }

    /** {@code IsInRange}: inclusive at both ends, as Unreal's is. */
    public boolean isInRange(float trackPos) {
        return trackPos >= startPos && trackPos <= endPos();
    }

    /**
     * {@code FAnimSegment::GetAnimationData}'s conversion: the clip time this track position plays.
     * The caller checks {@link #isInRange} first; outside the segment the answer is meaningless.
     */
    public float animPositionAt(float trackPos) {
        float rate = validPlayRate();
        float delta = trackPos - startPos;
        if (loopCount > 1) {
            float lap = animLength() / Math.abs(rate);
            if (lap > 0f) {
                delta = delta % lap;
            }
        }
        return rate > 0f ? animStart + delta * rate : animEnd + delta * rate;
    }

    /**
     * {@code ConvertTrackPosToAnimPos}: the same conversion without the range check, with the lap
     * count capped at {@code loopCount - 1} so a position past the segment's end lands in the last
     * lap rather than wrapping.
     *
     * <p>Written from the definition rather than transcribed: Unreal's expression
     * ({@code AnimCompositeBase.cpp:74-88}) subtracts {@code LoopCount * AnimLength} from an
     * unwrapped position that is already negative when the rate is negative, which for a backwards
     * segment past its first lap lands outside the clip. Here a backwards segment counts its laps
     * down from {@link #animEnd}, which is what the forward case does from {@link #animStart}.
     */
    public float convertTrackPosToAnimPos(float trackPos) {
        float rate = validPlayRate();
        float lapLength = animLength();
        float unwrapped = Math.abs((trackPos - startPos) * rate);
        int lap = 0;
        if (lapLength > 0f) {
            lap = (int) Math.min(Math.floor(unwrapped / lapLength), Math.max(loopCount - 1, 0));
        }
        float inLap = unwrapped - lap * lapLength;
        return rate >= 0f ? animStart + inLap : animEnd - inLap;
    }

    /** The editor's orange: the clip range no longer matches the clip. */
    public boolean isPlayLengthOutOfDate(float clipDuration) {
        return animEnd > clipDuration + 1e-4f;
    }

    public MontageSegment withStartPos(float startPos) {
        return startPos == this.startPos ? this
                : new MontageSegment(clipName, startPos, animStart, animEnd, playRate, loopCount);
    }

    public MontageSegment withClip(String clipName, float clipDuration) {
        return new MontageSegment(clipName, startPos, 0f, clipDuration, playRate, loopCount);
    }

    public MontageSegment withAnimRange(float animStart, float animEnd) {
        return new MontageSegment(clipName, startPos, animStart, animEnd, playRate, loopCount);
    }

    public MontageSegment withPlayRate(float playRate) {
        return new MontageSegment(clipName, startPos, animStart, animEnd, playRate, loopCount);
    }

    public MontageSegment withLoopCount(int loopCount) {
        return new MontageSegment(clipName, startPos, animStart, animEnd, playRate, loopCount);
    }
}

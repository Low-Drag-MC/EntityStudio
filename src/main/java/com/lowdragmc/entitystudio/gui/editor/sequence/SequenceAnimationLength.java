package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;

/**
 * How long an animation section has to be to play its animation once through, and the length kept fitted to it: a
 * section whose length was fitted follows when its animation, rate or start offset changes; one given a length of its
 * own (to loop a clip, or to cut a montage short) keeps it.
 */
final class SequenceAnimationLength {

    private SequenceAnimationLength() {}

    /** Within this, a length counts as the fitted one: a dragged edge snaps to frames, not to the animation's end. */
    private static final float SAME = 1e-3f;

    /** What a section was before a change to it, to tell afterwards whether its length was the fitted one. */
    record Before(String kind, String animation, float fitted) {}

    static Before before(Point point) {
        return new Before(
                SequenceRowTypes.animationKindOf(point.values).name(), point.text("animation"), fitted(point));
    }

    /**
     * The section's length to play its animation once from its start offset at its rate; NaN with no animation picked,
     * or one the library does not have.
     */
    static float fitted(Point point) {
        return fitted(point, lengthOf(point));
    }

    /** {@link #fitted(Point)} with the animation's length already looked up. */
    static float fitted(Point point, float length) {
        if (Float.isNaN(length)) {
            return Float.NaN;
        }
        float offset = point.number("offset");
        if (SequenceRowTypes.animationKindOf(point.values) == AnimationTrack.Kind.CLIP) {
            // a clip loops: an offset past its end starts it that far into another lap
            offset %= length;
        }
        return AnimationTrack.Section.lengthToPlay(length, offset, rate(point));
    }

    /** Seconds the picked animation lasts as the library has it; NaN when there is none. */
    static float lengthOf(Point point) {
        return lengthOf(SequenceRowTypes.animationKindOf(point.values), point.text("animation"));
    }

    private static float lengthOf(AnimationTrack.Kind kind, String ref) {
        if (ref.isEmpty()) {
            return Float.NaN;
        }
        if (kind == AnimationTrack.Kind.MONTAGE) {
            Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, ref);
            return montage == null || montage.length() <= 0f ? Float.NaN : montage.length();
        }
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        return clip == null || clip.duration() <= 0f ? Float.NaN : clip.duration();
    }

    /**
     * The length of the animation a section picks, asked for every tick and looked up again only when the pick changes
     * or a second has gone by (a re-saved animation): a reference that is a name is found by reading the whole library.
     */
    static final class Memo {

        private static final int TICKS = 20;

        private String key = "";
        private float length = Float.NaN;
        private int age = TICKS;

        float lengthOf(Point point) {
            AnimationTrack.Kind kind = SequenceRowTypes.animationKindOf(point.values);
            String ref = point.text("animation");
            String now = kind.name() + '|' + ref;
            if (!now.equals(key) || ++age >= TICKS) {
                key = now;
                age = 0;
                length = SequenceAnimationLength.lengthOf(kind, ref);
            }
            return length;
        }
    }

    /**
     * After a change to the section's values: a newly picked animation sets the length, and a length that was fitted
     * stays fitted through a new rate or offset.
     *
     * @return whether the length changed
     */
    static boolean follow(Point point, Before before, float minimum) {
        float now = fitted(point);
        if (Float.isNaN(now)) {
            return false;
        }
        boolean picked = !before.animation().equals(point.text("animation"))
                || !before.kind()
                        .equals(SequenceRowTypes.animationKindOf(point.values).name());
        // as fit() left it: a fit shorter than a section can be was made as short as one can
        boolean wasFitted =
                !Float.isNaN(before.fitted()) && Math.abs(point.duration - Math.max(minimum, before.fitted())) <= SAME;
        if (!picked && !wasFitted) {
            return false;
        }
        return fit(point, now, minimum);
    }

    /** @return whether the length changed */
    static boolean fit(Point point, float length, float minimum) {
        float fitted = Math.max(minimum, length);
        if (Math.abs(point.duration - fitted) <= SAME * 0.01f) {
            return false;
        }
        point.duration = fitted;
        return true;
    }

    private static float rate(Point point) {
        return point.values.get("rate") instanceof Number number ? number.floatValue() : 1f;
    }
}

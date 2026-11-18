package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import net.minecraft.nbt.CompoundTag;

/**
 * The viewers' screen covered by a colour: 0 not at all, 1 wholly. A scene that opens out of black, a cut hidden
 * behind white. Over everything, the HUD included, and gone when the sequence ends, whatever it was at.
 *
 * <p>Played by a client and only for a viewer.
 *
 * @param amount 0..1 over the sequence
 * @param color  {@code 0xRRGGBB}
 * @implNote Unreal's fade track ({@code UMovieSceneFadeTrack}).
 */
public record FadeTrack(RichCurve amount, int color) implements SequenceTrack {

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<FadeTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:fade", FadeTrack.class, FadeTrack::write, FadeTrack::read));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** How much of the screen is covered at {@code time}. */
    public float amountAt(float time) {
        return Math.max(0f, Math.min(1f, amount.eval(time, 0f)));
    }

    private static CompoundTag write(FadeTrack track) {
        CompoundTag tag = new CompoundTag();
        TransformTrack.putCurve(tag, "amount", track.amount);
        if (track.color != 0) {
            tag.putInt("color", track.color);
        }
        return tag;
    }

    private static FadeTrack read(CompoundTag tag) {
        return new FadeTrack(TransformTrack.getCurve(tag, "amount"), tag.getInt("color"));
    }

    /** Keys written out in code. */
    public static final class Builder {

        private final RichCurve amount = new RichCurve();
        private int color;

        /** Covered by {@code amount} (0..1) at {@code time}. */
        public Builder key(float time, float amount) {
            this.amount.addKey(time, amount);
            return this;
        }

        /** {@code 0xRRGGBB}; black unless said. */
        public Builder color(int color) {
            this.color = color;
            return this;
        }

        public FadeTrack build() {
            return new FadeTrack(amount, color);
        }
    }
}

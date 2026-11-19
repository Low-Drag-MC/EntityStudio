package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import net.minecraft.nbt.CompoundTag;

/**
 * Covers the viewers' screen with a colour, 0 not at all to 1 wholly: a scene opening out of black, a cut hidden
 * behind white. Drawn over everything including the HUD, and gone when the sequence ends whatever it was at.
 *
 * <p>Played by a client and only for a viewer.
 *
 * @param amount 0..1 over the sequence
 * @param color  {@code 0xRRGGBB}
 * @implNote Unreal's fade track ({@code UMovieSceneFadeTrack}).
 */
public record FadeTrack(RichCurve amount, int color) implements SequenceTrack {

    /** Played by a client alone, so its runtime is set from the client's setup. */
    public static final SequenceTrackType<FadeTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:fade", FadeTrack.class, FadeTrack::write, FadeTrack::read));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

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

    public static final class Builder {

        private final RichCurve amount = new RichCurve();
        private int color;

        public Builder key(float time, float amount) {
            this.amount.addKey(time, amount);
            return this;
        }

        /** {@code 0xRRGGBB}; black by default. */
        public Builder color(int color) {
            this.color = color;
            return this;
        }

        public FadeTrack build() {
            return new FadeTrack(amount, color);
        }
    }
}

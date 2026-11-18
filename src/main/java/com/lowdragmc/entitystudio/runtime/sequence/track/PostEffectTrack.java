package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;

/**
 * A post-processing effect over the viewers' picture, for as long as its weight is above nothing: a vignette closing
 * in, the colour drained at a death, a blur as the view comes to. One effect a track; its weight and each of its
 * numbers keyed.
 *
 * <p>The effect is one of Photon's — a built-in by its bare name ({@code vignette}, {@code grayscale},
 * {@code radial_blur}, {@code hue_saturation}…) or a post effect made in Photon's editor by its path — and its
 * parameters are named as that effect shows them. Played by a client and only for a viewer.
 *
 * @param effect the effect, as Photon names it
 * @param weight how much of it shows, 0..1, over the sequence
 * @param params its numbers over the sequence, by the names the effect gives them
 * @implNote Unreal keys a post process volume's blend weight and settings from Sequencer; Unity's Timeline a Volume's
 *     weight. Drawn through {@code PhotonPostFX.submit}, asked for again every frame it shows.
 */
public record PostEffectTrack(String effect, RichCurve weight, Map<String, RichCurve> params) implements SequenceTrack {

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<PostEffectTrack> TYPE = SequenceTrackTypes.register(new SequenceTrackType<>(
            "es:post_effect", PostEffectTrack.class, PostEffectTrack::write, PostEffectTrack::read));

    public PostEffectTrack {
        params = java.util.Collections.unmodifiableMap(new TreeMap<>(params));
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** How much of the effect shows at {@code time}; all of it for a track that keys no weight. */
    public float weightAt(float time) {
        return weight.isEmpty() ? 1f : Math.max(0f, Math.min(1f, weight.eval(time, 0f)));
    }

    private static CompoundTag write(PostEffectTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("effect", track.effect);
        TransformTrack.putCurve(tag, "weight", track.weight);
        CompoundTag params = new CompoundTag();
        track.params.forEach((name, curve) -> TransformTrack.putCurve(params, name, curve));
        if (!params.isEmpty()) {
            tag.put("params", params);
        }
        return tag;
    }

    private static PostEffectTrack read(CompoundTag tag) {
        Map<String, RichCurve> params = new TreeMap<>();
        CompoundTag saved = tag.getCompound("params");
        for (String name : saved.getAllKeys()) {
            params.put(name, TransformTrack.getCurve(saved, name));
        }
        return new PostEffectTrack(tag.getString("effect"), TransformTrack.getCurve(tag, "weight"), params);
    }

    /** Keys written out in code. */
    public static final class Builder {

        private final String effect;
        private final RichCurve weight = new RichCurve();
        private final Map<String, RichCurve> params = new TreeMap<>();

        public Builder(String effect) {
            this.effect = effect;
        }

        /** {@code weight} (0..1) of the effect at {@code time}. */
        public Builder weight(float time, float weight) {
            this.weight.addKey(time, weight);
            return this;
        }

        /** One of the effect's numbers, the same throughout. */
        public Builder param(String name, float value) {
            return param(name, 0f, value);
        }

        /** One of the effect's numbers at {@code time}. */
        public Builder param(String name, float time, float value) {
            params.computeIfAbsent(name, key -> new RichCurve()).addKey(time, value);
            return this;
        }

        public PostEffectTrack build() {
            return new PostEffectTrack(effect, weight, params);
        }
    }
}

package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Animations a binding plays over the sequence, on one slot of its animation blueprint: each section a clip or a
 * montage, started when the sequence reaches it and blended out when the sequence leaves it. The blueprint goes on
 * running underneath and has the body back when a section ends, as it does after any montage.
 *
 * <p>Played as a montage, so everything a montage brings comes with it: its notifies, its root motion, and its
 * replication — a server plays it and its copies follow. The sequence owns the playhead: paused with it, moved with
 * it, and put back where it should be when the two drift apart.
 *
 * @param slot     the slot a clip is played on; a montage plays on its own
 * @param sections what plays when; where two overlap, the later one takes over
 * @implNote Unreal's skeletal animation track, which, on a mesh driven by an animation blueprint, plays each section
 *     as a dynamic montage on the section's slot ({@code MovieSceneSkeletalAnimationSystem}).
 */
public record AnimationTrack(String slot, List<Section> sections) implements SequenceTrack {

    /**
     * @param animation a clip or a montage, as the library names it
     * @param start     seconds into the sequence
     * @param duration  seconds it plays for; a clip shorter than this loops
     * @param offset    seconds into the animation it starts from
     * @param rate      how fast it plays against the sequence
     * @param blendIn   seconds; for a clip — a montage brings its own
     * @param blendOut  seconds; for a clip, and for a montage cut short
     */
    public record Section(
            String animation, float start, float duration, float offset, float rate, float blendIn, float blendOut) {

        public static final float DEFAULT_BLEND = 0.2f;

        public static Section of(String animation, float start, float duration) {
            return new Section(animation, start, duration, 0f, 1f, DEFAULT_BLEND, DEFAULT_BLEND);
        }

        public float end() {
            return start + duration;
        }

        public Section withOffset(float offset) {
            return new Section(animation, start, duration, offset, rate, blendIn, blendOut);
        }

        public Section withRate(float rate) {
            return new Section(animation, start, duration, offset, rate, blendIn, blendOut);
        }

        public Section withBlend(float blendIn, float blendOut) {
            return new Section(animation, start, duration, offset, rate, blendIn, blendOut);
        }

        /** Where its animation should be when the sequence is at {@code time}. */
        float positionAt(float time) {
            return offset + (time - start) * rate;
        }
    }

    public static final SequenceTrackType<AnimationTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:animation", AnimationTrack.class, AnimationTrack::write, AnimationTrack::read)
                    .playedBy(Runtime::start));

    public AnimationTrack {
        slot = slot == null || slot.isEmpty() ? MontageSlotTrack.DEFAULT_SLOT : slot;
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(Section::start));
        sections = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** The section playing at {@code time}: the latest that has started and not ended. */
    @Nullable
    public Section sectionAt(float time) {
        Section found = null;
        for (Section section : sections) {
            if (section.start <= time && time < section.end()) {
                found = section;
            }
        }
        return found;
    }

    private static CompoundTag write(AnimationTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("slot", track.slot);
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putString("animation", section.animation);
            each.putFloat("start", section.start);
            each.putFloat("duration", section.duration);
            if (section.offset != 0f) {
                each.putFloat("offset", section.offset);
            }
            if (section.rate != 1f) {
                each.putFloat("rate", section.rate);
            }
            each.putFloat("blendIn", section.blendIn);
            each.putFloat("blendOut", section.blendOut);
            sections.add(each);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static AnimationTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            sections.add(new Section(
                    each.getString("animation"),
                    each.getFloat("start"),
                    each.getFloat("duration"),
                    each.getFloat("offset"),
                    each.contains("rate") ? each.getFloat("rate") : 1f,
                    each.contains("blendIn") ? each.getFloat("blendIn") : Section.DEFAULT_BLEND,
                    each.contains("blendOut") ? each.getFloat("blendOut") : Section.DEFAULT_BLEND));
        }
        return new AnimationTrack(tag.getString("slot"), sections);
    }

    /** Sections written out in code. */
    public static final class Builder {

        private final String slot;
        private final List<Section> sections = new ArrayList<>();

        public Builder(String slot) {
            this.slot = slot;
        }

        /** Plays {@code animation} (a clip or a montage) from {@code start} for {@code duration} seconds. */
        public Builder play(String animation, float start, float duration) {
            sections.add(Section.of(animation, start, duration));
            return this;
        }

        public Builder section(Section section) {
            sections.add(section);
            return this;
        }

        public AnimationTrack build() {
            return new AnimationTrack(slot, sections);
        }
    }

    private static final class Runtime implements TrackRuntime {

        /** Further than this from where the sequence has it, a playing animation is put back: Unreal's replication uses the same. */
        private static final float DRIFT = 0.1f;

        private final AnimationTrack track;
        private final TrackContext context;

        @Nullable
        private Section current;

        @Nullable
        private MontagePlayer playing;

        private int instance = -1;
        private boolean paused;

        /** Where the section's animation, gone, was last tried again: once for each place the sequence is sent. */
        private float retried = Float.NaN;

        private Runtime(AnimationTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(AnimationTrack track, TrackContext context) {
            SequenceTarget target = context.target();
            if (target == null || !target.isAuthority(context.isClient()) || track.sections.isEmpty()) {
                return null;
            }
            return new Runtime(track, context);
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            Section section = track.sectionAt(time);
            if (section != current) {
                stop();
                current = section;
                retried = Float.NaN;
                if (section != null) {
                    begin(section, time, false);
                }
                return;
            }
            MontageInstance live = playing == null ? null : playing.instance(instance);
            if (section == null) {
                return;
            }
            if (live == null) {
                // Played out before its section did, or taken over by another montage. Begun again only where the
                // sequence is sent (a seek, a playhead dragged back into it): playing on, what ended it stands
                if (!played && time != retried) {
                    retried = time;
                    begin(section, time, true);
                }
                return;
            }
            float wanted = section.positionAt(time);
            // a montage plays itself between evaluations; only what the sequence did that it could not know of — a
            // seek, a change of rate — leaves it somewhere else. Not while it loops: its position wraps there
            if (!played
                    || (Math.abs(live.position() - wanted) > DRIFT
                            && wanted <= live.montage().length())) {
                playing.setPositionOf(instance, Math.min(wanted, live.montage().length()), false);
            }
            float rate = paused ? 0f : section.rate * context.player().rate();
            if (live.playRate() != rate) {
                playing.setPlayRateOf(instance, rate);
            }
        }

        /** @param again whether the section's animation was begun before and is gone: not begun past its own end */
        private void begin(Section section, float time, boolean again) {
            SequenceTarget target = context.target();
            AnimationBlueprintComponent blueprint =
                    target == null ? null : target.find(AnimationBlueprintComponent.class);
            if (blueprint == null) {
                WarnOnce.warn(
                        "sequence-animation-no-blueprint:" + section.animation,
                        "[es] a sequence plays '{}' on a binding with no animation blueprint to play it on",
                        section.animation);
                return;
            }
            PrefabInstance tree = blueprint.owner().tree();
            ESAssets assets = tree == null ? null : tree.assets();
            if (assets == null) {
                return;
            }
            String ref = section.animation;
            Montage montage = assets.get(ESAssetKinds.MONTAGE, ref);
            if (montage == null) {
                Clip clip = assets.get(ESAssetKinds.CLIP, ref);
                if (clip == null || clip.duration() <= 0f) {
                    WarnOnce.warn(
                            "sequence-animation-missing:" + ref,
                            "[es] a sequence plays '{}', which is neither a montage nor a clip with any length here",
                            ref);
                    return;
                }
                // as many times round as the section is long: a clip shorter than its section loops
                float loops = Math.max((section.offset + section.duration * section.rate) / clip.duration(), 0.01f);
                DynamicMontage recipe = new DynamicMontage(ref, track.slot, section.blendIn, section.blendOut, loops);
                ref = recipe.ref();
                montage = assets.get(ESAssetKinds.MONTAGE, ref);
                if (montage == null) {
                    return;
                }
            }
            if (again && section.positionAt(time) >= montage.length()) {
                return;
            }
            MontagePlayer player = blueprint.montages();
            float rate = paused ? 0f : section.rate * context.player().rate();
            int id = player.play(montage, ref, rate, Math.min(section.positionAt(time), montage.length()), false);
            if (id > 0) {
                playing = player;
                instance = id;
            }
        }

        private void stop() {
            if (playing != null && current != null) {
                playing.stopInstance(instance, current.blendOut);
            }
            playing = null;
            instance = -1;
        }

        @Override
        public void paused(boolean paused) {
            this.paused = paused;
            if (playing != null && current != null) {
                playing.setPlayRateOf(
                        instance, paused ? 0f : current.rate * context.player().rate());
            }
        }

        @Override
        public void finish() {
            stop();
            current = null;
        }
    }
}

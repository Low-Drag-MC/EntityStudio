package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FocusTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A stretch of time in which several things are moved, animated, looked through and told things, together: a cutscene,
 * a finisher, a camera move. It names nobody — its {@link SequenceBinding bindings} are slots, filled when it is
 * played ({@link Sequences#play}) — and it is laid out from an origin given then, so the same sequence plays wherever
 * and on whoever it is asked to.
 *
 * <p>Plain data, built the same way by code ({@link #builder}) and by a file ({@link SequenceCodec}).
 *
 * @param duration  seconds
 * @param frameRate what an editor snaps and counts by; nothing is evaluated by it
 * @param bindings  the slots, each with its tracks
 * @param tracks    the tracks that belong to no slot: camera cuts, events of the sequence itself
 * @implNote Unreal's {@code UMovieSceneSequence} and Unity's {@code TimelineAsset}. Time is seconds, as every other
 *     timeline here, where Unreal counts integer ticks of a 24000th.
 */
public record Sequence(float duration, float frameRate, List<SequenceBinding> bindings, List<SequenceTrack> tracks) {

    public static final float DEFAULT_FRAME_RATE = 30f;

    public Sequence {
        // a length that is no number (a garbled file) would be a playback no time ever reaches the end of
        duration = Float.isFinite(duration) ? Math.max(0f, duration) : 0f;
        frameRate = Float.isFinite(frameRate) && frameRate > 0f ? frameRate : DEFAULT_FRAME_RATE;
        bindings = List.copyOf(bindings);
        tracks = oneCameraCut(tracks);
    }

    /**
     * {@code tracks} with the first of its camera cut tracks and no other: there is one view, and two tracks saying
     * whose it is would take it from each other frame by frame.
     */
    private static List<SequenceTrack> oneCameraCut(List<SequenceTrack> tracks) {
        List<SequenceTrack> kept = new ArrayList<>(tracks.size());
        boolean cut = false;
        for (SequenceTrack track : tracks) {
            if (track instanceof CameraCutTrack) {
                if (cut) {
                    WarnOnce.warn(
                            "sequence-camera-cuts",
                            "[es] a sequence has more than one camera cut track: the first is played");
                    continue;
                }
                cut = true;
            }
            kept.add(track);
        }
        return List.copyOf(kept);
    }

    /** Which camera the viewers look through, and when; null for a sequence that leaves the view alone. */
    @Nullable
    public CameraCutTrack cameraCut() {
        for (SequenceTrack track : tracks) {
            if (track instanceof CameraCutTrack cut) {
                return cut;
            }
        }
        return null;
    }

    @Nullable
    public SequenceBinding binding(String name) {
        for (SequenceBinding binding : bindings) {
            if (binding.name().equals(name)) {
                return binding;
            }
        }
        return null;
    }

    @Nullable
    public SequenceBinding binding(UUID id) {
        for (SequenceBinding binding : bindings) {
            if (binding.id().equals(id)) {
                return binding;
            }
        }
        return null;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** A sequence written out in code, a slot and a track at a time. */
    public static final class Builder {

        private float duration = 1f;
        private float frameRate = DEFAULT_FRAME_RATE;
        private final List<SequenceBinding> bindings = new ArrayList<>();
        private final TrackList tracks = new TrackList();
        private boolean cut;

        private Builder() {}

        public Builder duration(float seconds) {
            this.duration = seconds;
            return this;
        }

        public Builder frameRate(float frameRate) {
            this.frameRate = frameRate;
            return this;
        }

        /** A slot whoever plays the sequence fills ({@code SequencePlayback.bind}). */
        public Builder role(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.ROLE, "", false, false, tracks);
        }

        /** The same, with a prefab an editor stands in the slot to preview with. */
        public Builder role(String name, String previewPrefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.ROLE, previewPrefab, false, false, tracks);
        }

        /** A prefab the server spawns for the playback, seen by everyone near, and taken away when it ends. */
        public Builder spawn(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, false, false, tracks);
        }

        /** The same, left standing when the sequence ends. */
        public Builder spawnAndKeep(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, false, true, tracks);
        }

        /**
         * A prefab each client playing the sequence spawns for itself, with no entity under it: evaluated on that
         * client's frames rather than the server's ticks, which is what a camera wants.
         */
        public Builder spawnOnClient(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, true, false, tracks);
        }

        /**
         * A camera of the sequence's own, on each client: where it is and where it looks are its transform track, its
         * lens the {@code camera} component's properties ({@code fieldOfView}).
         */
        public Builder camera(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.CAMERA, "", true, false, tracks);
        }

        /**
         * A light of the sequence's own, on each client: where it is and which way a spot shines are its transform
         * track, the rest the {@code light} component's properties ({@code intensity}, {@code range}, {@code color}).
         * Off until a track gives it an intensity.
         */
        public Builder light(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.LIGHT, "", true, false, tracks);
        }

        private Builder binding(
                String name,
                SequenceBinding.Kind kind,
                String prefab,
                boolean clientOnly,
                boolean keep,
                Consumer<BindingBuilder> tracks) {
            BindingBuilder builder = new BindingBuilder();
            tracks.accept(builder);
            bindings.add(new SequenceBinding(
                    SequenceBinding.idOf(name), name, kind, prefab, clientOnly, keep, builder.tracks.build()));
            return this;
        }

        /** Which camera the viewers look through, and when: every shot of the sequence, said once. */
        public Builder cameraCut(Consumer<CameraCutTrack.Builder> shots) {
            if (cut) {
                throw new IllegalStateException("a sequence has one camera cut track: say every shot in the one");
            }
            cut = true;
            CameraCutTrack.Builder builder = new CameraCutTrack.Builder();
            shots.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * Camera shakes at moments of the sequence, over whatever its viewers are looking through — the game's own
         * camera too, for a sequence with no shot. A shake that is one camera's is said under that camera
         * ({@link BindingBuilder#shake}).
         */
        public Builder shake(Consumer<ShakeTrack.Builder> shakes) {
            ShakeTrack.Builder builder = new ShakeTrack.Builder();
            shakes.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** The viewers' screen covered by a colour, keyed from 0 (not at all) to 1 (wholly). */
        public Builder fade(Consumer<FadeTrack.Builder> keys) {
            FadeTrack.Builder builder = new FadeTrack.Builder();
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * A post-processing effect over the viewers' picture, its weight and its numbers keyed.
         *
         * @param effect one of Photon's: a built-in by its bare name ({@code vignette}), or a post effect by its path
         */
        public Builder postEffect(String effect, Consumer<PostEffectTrack.Builder> keys) {
            PostEffectTrack.Builder builder = new PostEffectTrack.Builder(effect);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** A sound the viewers hear at a moment, from no direction: music, a sting. */
        public Builder sound(float time, String sound) {
            tracks.sound(SoundTrack.Key.of(time, sound));
            return this;
        }

        /** Something said at a moment, to whoever listens to the playback ({@code SequencePlayback.onEvent}). */
        public Builder event(float time, String name) {
            tracks.event(time, name, null);
            return this;
        }

        public Builder event(float time, String name, @Nullable CompoundTag payload) {
            tracks.event(time, name, payload);
            return this;
        }

        /** A track of any kind, an add-on's included. */
        public Builder track(SequenceTrack track) {
            tracks.add(track);
            return this;
        }

        public Sequence build() {
            Set<String> names = new HashSet<>();
            for (SequenceBinding binding : bindings) {
                if (binding.name().isEmpty() || !names.add(binding.name())) {
                    throw new IllegalStateException(
                            "a sequence's bindings need names of their own: '" + binding.name() + "'");
                }
            }
            return new Sequence(duration, frameRate, bindings, tracks.build());
        }
    }

    /** The tracks of one slot. */
    public static final class BindingBuilder {

        private final TrackList tracks = new TrackList();

        private BindingBuilder() {}

        /** Where it is and which way it faces, from the sequence's origin. */
        public BindingBuilder transform(Consumer<TransformTrack.Builder> keys) {
            TransformTrack.Builder builder = new TransformTrack.Builder();
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** Clips or montages played on one of its animation blueprint's slots. */
        public BindingBuilder animation(String slot, Consumer<AnimationTrack.Builder> sections) {
            AnimationTrack.Builder builder = new AnimationTrack.Builder(slot);
            sections.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * A number on one of its components, keyed.
         *
         * @param component the kind of component, as the Add Component menu lists it ({@code camera})
         * @param property  the property, as a script names it ({@code fieldOfView})
         */
        public BindingBuilder property(String component, String property, Consumer<PropertyTrack.Builder> keys) {
            PropertyTrack.Builder builder = new PropertyTrack.Builder(component, property);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * Kept turned towards the binding named {@code target}, wherever its transform track takes it: a camera
         * holding a body in its picture.
         */
        public BindingBuilder lookAt(String target) {
            tracks.add(LookAtTrack.at(target));
            return this;
        }

        /**
         * The same, at one object of it.
         *
         * @param object a name or a path of names in the target's prefab; empty for its eyes
         * @param height blocks above that point
         */
        public BindingBuilder lookAt(String target, String object, float height) {
            tracks.add(LookAtTrack.at(target, object, height));
            return this;
        }

        /**
         * A camera kept focused on the binding named {@code target}: with an aperture on it, that one stays sharp
         * while what is nearer and further blurs.
         */
        public BindingBuilder focusOn(String target) {
            tracks.add(FocusTrack.on(target));
            return this;
        }

        /** The same, measured to one object of it, {@code offset} blocks further. */
        public BindingBuilder focusOn(String target, String object, float offset) {
            tracks.add(FocusTrack.on(target, object, offset));
            return this;
        }

        /**
         * Shakes of this camera, at moments of the sequence: seen by as much as the view is this camera's — all of
         * them through a shot of it, part of them as the view blends to or from it, none through another camera.
         */
        public BindingBuilder shake(Consumer<ShakeTrack.Builder> shakes) {
            ShakeTrack.Builder builder = new ShakeTrack.Builder();
            shakes.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * A colour on one of its components, keyed.
         *
         * @param component the kind of component ({@code light})
         * @param property  the property, as a script names it ({@code color})
         */
        public BindingBuilder color(String component, String property, Consumer<ColorTrack.Builder> keys) {
            ColorTrack.Builder builder = new ColorTrack.Builder(component, property);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** A burst of a Photon effect on it at a moment, following it and left to live out its own time. */
        public BindingBuilder fx(float time, String fx) {
            tracks.fx(FxTrack.Section.burst(time, fx));
            return this;
        }

        /** A Photon effect on it from {@code start} for {@code duration} seconds, ended when that is over. */
        public BindingBuilder fx(float start, float duration, String fx) {
            tracks.fx(FxTrack.Section.of(start, duration, fx));
            return this;
        }

        /**
         * An effect with everything about it said:
         * {@code FxTrack.Section.of(1f, 0.5f, "mymod:trail").at("hand").offset(0, 0.2f, 0).scale(2)}.
         */
        public BindingBuilder fx(FxTrack.Section section) {
            tracks.fx(section);
            return this;
        }

        /** A sound from where it is, at a moment. */
        public BindingBuilder sound(float time, String sound) {
            tracks.sound(SoundTrack.Key.of(time, sound));
            return this;
        }

        /** A sound with everything about it said ({@code SoundTrack.Key.of(1f, "mymod:thud").volume(2).pitch(0.8f)}). */
        public BindingBuilder sound(SoundTrack.Key key) {
            tracks.sound(key);
            return this;
        }

        /** Something said about it at a moment: to the playback's listeners, and to its own scripts. */
        public BindingBuilder event(float time, String name) {
            tracks.event(time, name, null);
            return this;
        }

        public BindingBuilder event(float time, String name, @Nullable CompoundTag payload) {
            tracks.event(time, name, payload);
            return this;
        }

        /** A track of any kind, an add-on's included. */
        public BindingBuilder track(SequenceTrack track) {
            tracks.add(track);
            return this;
        }
    }

    /**
     * Tracks in the order they were added, with what is said one at a time — events, effects, sounds — gathered into
     * one track of each.
     */
    private static final class TrackList {

        private final List<SequenceTrack> tracks = new ArrayList<>();
        private final List<EventTrack.Key> events = new ArrayList<>();
        private final List<FxTrack.Section> effects = new ArrayList<>();
        private final List<SoundTrack.Key> sounds = new ArrayList<>();

        void add(SequenceTrack track) {
            tracks.add(track);
        }

        void event(float time, String name, @Nullable CompoundTag payload) {
            events.add(new EventTrack.Key(time, name, payload == null ? new CompoundTag() : payload));
        }

        void fx(FxTrack.Section section) {
            effects.add(section);
        }

        void sound(SoundTrack.Key key) {
            sounds.add(key);
        }

        List<SequenceTrack> build() {
            List<SequenceTrack> all = new ArrayList<>(tracks);
            if (!events.isEmpty()) {
                all.add(new EventTrack(events, false));
            }
            if (!effects.isEmpty()) {
                all.add(new FxTrack(effects));
            }
            if (!sounds.isEmpty()) {
                all.add(new SoundTrack(sounds));
            }
            return all;
        }
    }
}

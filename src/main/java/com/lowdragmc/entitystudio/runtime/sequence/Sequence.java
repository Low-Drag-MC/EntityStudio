package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CustomPrimitiveDataTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FocusTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.MaterialParameterTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * An authored stretch of time that moves, animates and films several things together: a cutscene, a finisher, a camera
 * move. It names nobody — its {@link SequenceBinding bindings} are slots filled when it is played
 * ({@link Sequences#play}) — and is laid out from an origin given then, so the same sequence plays anywhere on anyone.
 *
 * <p>Plain data, built by code ({@link #builder}) or read from a file ({@link SequenceCodec}).
 *
 * @param duration  seconds
 * @param frameRate what an editor snaps and counts by; nothing is evaluated by it
 * @param bindings  the slots, each with its tracks
 * @param tracks    the tracks that belong to no slot: camera cuts, events of the sequence itself
 * @param director  a script asset, or empty for none: one of it runs on the server for each playing, from its start to
 *                  its end, and the sequence's events call its Custom Script Events of the same names
 *                  ({@link SequencePlayer#fire})
 * @param preview   where an editor previews it; in a game, only a scene's sequence player reads it, to lay the
 *                  sequence out where its editor did in that scene ({@link SequencePlayerComponent})
 * @implNote Unreal's {@code UMovieSceneSequence}, Unity's {@code TimelineAsset}. Time is in seconds like every other
 *     timeline here, where Unreal counts integer ticks of 1/24000 s. The director is Unreal's Sequence Director
 *     Blueprint ({@code ULevelSequenceDirector}), whose functions the event tracks call.
 */
public record Sequence(
        float duration,
        float frameRate,
        List<SequenceBinding> bindings,
        List<SequenceTrack> tracks,
        String director,
        SequencePreviewScene preview) {

    public static final float DEFAULT_FRAME_RATE = 30f;

    public Sequence {
        // a NaN length (garbled file) would be a playback that never reaches its end
        duration = Float.isFinite(duration) ? Math.max(0f, duration) : 0f;
        frameRate = Float.isFinite(frameRate) && frameRate > 0f ? frameRate : DEFAULT_FRAME_RATE;
        bindings = List.copyOf(bindings);
        tracks = oneCameraCut(tracks);
        director = director == null ? "" : director;
        preview = preview == null ? SequencePreviewScene.NONE : preview;
    }

    /** Previewed in the editor's own world. */
    public Sequence(
            float duration,
            float frameRate,
            List<SequenceBinding> bindings,
            List<SequenceTrack> tracks,
            String director) {
        this(duration, frameRate, bindings, tracks, director, SequencePreviewScene.NONE);
    }

    /** With no director. */
    public Sequence(float duration, float frameRate, List<SequenceBinding> bindings, List<SequenceTrack> tracks) {
        this(duration, frameRate, bindings, tracks, "");
    }

    /** Keeps only the first camera cut track: two would take the one view from each other every frame. */
    private static List<SequenceTrack> oneCameraCut(List<SequenceTrack> tracks) {
        List<SequenceTrack> kept = new ArrayList<>(tracks.size());
        boolean cut = false;
        for (SequenceTrack track : tracks) {
            if (track instanceof CameraCutTrack) {
                if (cut) {
                    WarnOnce.warn(
                            "sequence-camera-cuts",
                            "a sequence has more than one camera cut track: the first is played");
                    continue;
                }
                cut = true;
            }
            kept.add(track);
        }
        return List.copyOf(kept);
    }

    /** Null for a sequence that leaves the view alone. */
    @Nullable
    public CameraCutTrack cameraCut() {
        for (SequenceTrack track : tracks) {
            if (track instanceof CameraCutTrack cut) {
                return cut;
            }
        }
        return null;
    }

    /**
     * The moment something with a length (a section, a shot) is looked up at for {@code time}: never the sequence's
     * very end. A section is over at its own end, so that the next can begin there; looked up at the end of the
     * sequence, one that runs to it would be over a moment before the sequence is and let go of what it holds there —
     * the view back with the game, a follower off what it follows. A hair before the end instead: a few float steps,
     * so that a section whose end was summed a step short of the sequence's still counts.
     *
     * <p>Only for what has a length: what is keyed at the very end (an event, a sound) is played there.
     *
     * @implNote Unreal holds the whole play position to a "last valid time" a sub-frame before its exclusive end
     *     ({@code UMovieSceneSequencePlayer::GetLastValidTime}), and so never plays an event keyed at the end.
     */
    public float within(float time) {
        return within(time, duration);
    }

    /** {@link #within(float)} for a sequence of {@code duration} seconds that is not built (an editor's document). */
    public static float within(float time, float duration) {
        return Math.min(time, Math.max(0f, duration - 4f * Math.ulp(duration)));
    }

    /**
     * The sequence as it is played: without its {@link SequenceBinding#disabled disabled} bindings. This very sequence
     * when it has none.
     */
    public Sequence played() {
        for (SequenceBinding binding : bindings) {
            if (binding.disabled()) {
                List<SequenceBinding> kept = new ArrayList<>(bindings);
                kept.removeIf(SequenceBinding::disabled);
                return new Sequence(duration, frameRate, kept, tracks, director, preview);
            }
        }
        return this;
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

    public static final class Builder {

        private float duration = 1f;
        private float frameRate = DEFAULT_FRAME_RATE;
        private final List<SequenceBinding> bindings = new ArrayList<>();
        private final TrackList tracks = new TrackList();
        private boolean cut;
        private String director = "";

        private Builder() {}

        public Builder duration(float seconds) {
            this.duration = seconds;
            return this;
        }

        public Builder frameRate(float frameRate) {
            this.frameRate = frameRate;
            return this;
        }

        /**
         * The script that directs each playing ({@link Sequence#director}).
         *
         * @param script a script asset, as the library names it
         */
        public Builder director(String script) {
            this.director = script;
            return this;
        }

        /** A slot whoever plays the sequence fills ({@code SequencePlayback.bind}). */
        public Builder role(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.ROLE, "", false, false, tracks);
        }

        /** The same, with a prefab an editor puts in the slot to preview with. */
        public Builder role(String name, String previewPrefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.ROLE, previewPrefab, false, false, tracks);
        }

        /** A prefab the server spawns for the playback (seen by everyone near) and removes when it ends. */
        public Builder spawn(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, false, false, tracks);
        }

        /** The same, left standing when the sequence ends. */
        public Builder spawnAndKeep(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, false, true, tracks);
        }

        /**
         * A prefab each playing client spawns for itself, with no entity under it: evaluated on client frames rather
         * than server ticks, which is what a camera wants.
         */
        public Builder spawnOnClient(String name, String prefab, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.SPAWN, prefab, true, false, tracks);
        }

        /**
         * A client-side camera of the sequence's own: placed and aimed by its transform track, its lens keyed through
         * the {@code camera} component ({@code fieldOfView}).
         */
        public Builder camera(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.CAMERA, "", true, false, tracks);
        }

        /**
         * A client-side light of the sequence's own: placed and aimed by its transform track, the rest keyed through
         * the {@code light} component ({@code intensity}, {@code range}, {@code color}). A point light as the component
         * is made, until it is set up otherwise.
         */
        public Builder light(String name, Consumer<BindingBuilder> tracks) {
            return binding(name, SequenceBinding.Kind.LIGHT, "", true, false, new CompoundTag(), tracks);
        }

        /** The same, set up before it is first drawn: what is not keyed — a spot rather than a point, its cone. */
        public Builder light(String name, Consumer<LightComponent> made, Consumer<BindingBuilder> tracks) {
            LightComponent light = new LightComponent();
            made.accept(light);
            return binding(name, SequenceBinding.Kind.LIGHT, "", true, false, light.serialize(), tracks);
        }

        private Builder binding(
                String name,
                SequenceBinding.Kind kind,
                String prefab,
                boolean clientOnly,
                boolean keep,
                Consumer<BindingBuilder> tracks) {
            return binding(name, kind, prefab, clientOnly, keep, new CompoundTag(), tracks);
        }

        private Builder binding(
                String name,
                SequenceBinding.Kind kind,
                String prefab,
                boolean clientOnly,
                boolean keep,
                CompoundTag settings,
                Consumer<BindingBuilder> tracks) {
            BindingBuilder builder = new BindingBuilder();
            tracks.accept(builder);
            bindings.add(new SequenceBinding(
                    SequenceBinding.idOf(name),
                    name,
                    kind,
                    prefab,
                    clientOnly,
                    keep,
                    builder.disabled,
                    builder.standIn == null ? settings : SequenceBinding.StandIn.settingsOf(builder.standIn),
                    builder.tracks.build()));
            return this;
        }

        /** Which camera the viewers look through, and when. Every shot goes in this one call. */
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
         * Camera shakes over whatever the viewers look through, the game's own camera included when there is no shot.
         * A shake that belongs to one camera goes under it ({@link BindingBuilder#shake}).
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
         * A post-processing effect over the viewers' picture, its weight and parameters keyed.
         *
         * @param effect one of Photon's: a built-in by its bare name ({@code vignette}), or a post effect by its path
         */
        public Builder postEffect(String effect, Consumer<PostEffectTrack.Builder> keys) {
            PostEffectTrack.Builder builder = new PostEffectTrack.Builder(effect);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** A non-positional sound for the viewers at a moment: music, a sting. */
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

        /**
         * The same, naming which object each body or prefab parameter of a script event called {@code name} takes:
         * parameter name → object name, an empty name for none ({@link EventTrack.Key#objects}).
         */
        public Builder event(float time, String name, @Nullable CompoundTag payload, Map<String, String> objects) {
            tracks.event(time, name, payload, objects, false);
            return this;
        }

        /** The same, fired in an editor's preview too ({@link EventTrack.Key#inPreview}). */
        public Builder eventInPreview(
                float time, String name, @Nullable CompoundTag payload, Map<String, String> objects) {
            tracks.event(time, name, payload, objects, true);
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
            return new Sequence(duration, frameRate, bindings, tracks.build(), director);
        }
    }

    /** The tracks of one slot. */
    public static final class BindingBuilder {

        private final TrackList tracks = new TrackList();
        private boolean disabled;

        @Nullable
        private SequenceBinding.StandIn standIn;

        private BindingBuilder() {}

        /** Leaves it out of every playing, with its tracks ({@link SequenceBinding#disabled}). */
        public BindingBuilder disabled() {
            this.disabled = true;
            return this;
        }

        /**
         * For a role: where its stand-in stands in an editor's preview, from the origin, and the yaw it faces
         * ({@link SequenceBinding#standIn}). Nothing to do with where whoever fills it in the game stands.
         */
        public BindingBuilder standIn(float x, float y, float z, float yaw) {
            this.standIn = new SequenceBinding.StandIn(x, y, z, yaw);
            return this;
        }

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
         * A number on its first component of a kind, keyed.
         *
         * @param component the kind of component, as the Add Component menu lists it ({@code camera})
         * @param property  the property, as a script names it ({@code fieldOfView})
         */
        public BindingBuilder property(String component, String property, Consumer<PropertyTrack.Builder> keys) {
            return property(ComponentPath.of(component), property, keys);
        }

        /** A number on one of its components, keyed: for a body with several of the kind. */
        public BindingBuilder property(ComponentPath component, String property, Consumer<PropertyTrack.Builder> keys) {
            PropertyTrack.Builder builder = new PropertyTrack.Builder(component, property);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * Has it follow other bindings for stretches of the sequence: inside a section its transform keys are
         * measured from what the section names ({@link AttachTrack}). Every section in this one call.
         */
        public BindingBuilder attach(AttachTrack.Section... sections) {
            tracks.add(new AttachTrack(List.of(sections)));
            return this;
        }

        /**
         * Has it there only inside these sections ({@link LifetimeTrack}): what the sequence brings is made at a
         * section's start and taken away at its end, a role is the sequence's only inside them. Every section in this
         * one call.
         */
        public BindingBuilder lifetime(LifetimeTrack.Section... sections) {
            tracks.add(LifetimeTrack.of(sections));
            return this;
        }

        /** Keeps it turned towards the binding named {@code target}, as a camera holding a body in frame. */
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

        /** Keeps a camera focused on the binding named {@code target}; with an aperture set, the rest blurs. */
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
         * Shakes of this camera, weighted by how much the view is this camera's: fully through its shot, partly while
         * blending to or from it, not at all through another camera.
         */
        public BindingBuilder shake(Consumer<ShakeTrack.Builder> shakes) {
            ShakeTrack.Builder builder = new ShakeTrack.Builder();
            shakes.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * A colour on its first component of a kind, keyed.
         *
         * @param component the kind of component ({@code light})
         * @param property  the property, as a script names it ({@code color})
         */
        public BindingBuilder color(String component, String property, Consumer<ColorTrack.Builder> keys) {
            return color(ComponentPath.of(component), property, keys);
        }

        /** A colour on one of its components, keyed: for a body with several of the kind. */
        public BindingBuilder color(ComponentPath component, String property, Consumer<ColorTrack.Builder> keys) {
            ColorTrack.Builder builder = new ColorTrack.Builder(component, property);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /**
         * Material parameters of one of its mesh renderers, keyed: on every material it draws with unless
         * {@code keys.slot(n)} says one slot's ({@link MaterialParameterTrack}).
         */
        public BindingBuilder materialParameters(
                ComponentPath renderer, Consumer<MaterialParameterTrack.Builder> keys) {
            MaterialParameterTrack.Builder builder = new MaterialParameterTrack.Builder(renderer);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** The custom primitive data of one of its mesh renderers, keyed ({@link CustomPrimitiveDataTrack}). */
        public BindingBuilder customPrimitiveData(
                ComponentPath renderer, Consumer<CustomPrimitiveDataTrack.Builder> keys) {
            CustomPrimitiveDataTrack.Builder builder = new CustomPrimitiveDataTrack.Builder(renderer);
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** A burst of a Photon effect on it at a moment, following it and left to live out its own time. */
        public BindingBuilder fx(float time, String fx) {
            tracks.fx(FxTrack.Section.burst(time, fx));
            return this;
        }

        /** A Photon effect on it from {@code start} for {@code duration} seconds, then ended. */
        public BindingBuilder fx(float start, float duration, String fx) {
            tracks.fx(FxTrack.Section.of(start, duration, fx));
            return this;
        }

        /** {@code FxTrack.Section.of(1f, 0.5f, "mymod:trail").at("hand").offset(0, 0.2f, 0).scale(2)}. */
        public BindingBuilder fx(FxTrack.Section section) {
            tracks.fx(section);
            return this;
        }

        /** A sound from where it is, at a moment. */
        public BindingBuilder sound(float time, String sound) {
            tracks.sound(SoundTrack.Key.of(time, sound));
            return this;
        }

        /** {@code SoundTrack.Key.of(1f, "mymod:thud").volume(2).pitch(0.8f)}. */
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

        /** {@link Builder#event(float, String, CompoundTag, Map)}, about this object. */
        public BindingBuilder event(
                float time, String name, @Nullable CompoundTag payload, Map<String, String> objects) {
            tracks.event(time, name, payload, objects, false);
            return this;
        }

        /**
         * A rig's controls keyed on it: {@code keys.fk()} or {@code keys.rig(ref)} for one laid over its pose,
         * {@code keys.component(path)} for its Control Rig component's ({@link ControlRigTrack}).
         */
        public BindingBuilder controlRig(Consumer<ControlRigTrack.Builder> keys) {
            ControlRigTrack.Builder builder = ControlRigTrack.builder();
            keys.accept(builder);
            tracks.add(builder.build());
            return this;
        }

        /** A track of any kind, an add-on's included. */
        public BindingBuilder track(SequenceTrack track) {
            tracks.add(track);
            return this;
        }
    }

    /** Tracks in insertion order, with one-shot keys (events, effects, sounds) gathered into one track of each. */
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

        /** Objects by name, as {@link SequenceBinding#idOf} names a built binding. */
        void event(
                float time, String name, @Nullable CompoundTag payload, Map<String, String> objects, boolean preview) {
            Map<String, UUID> ids = new LinkedHashMap<>();
            objects.forEach((param, object) ->
                    ids.put(param, object.isEmpty() ? EventTrack.NOBODY : SequenceBinding.idOf(object)));
            events.add(new EventTrack.Key(time, name, payload, ids, preview));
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

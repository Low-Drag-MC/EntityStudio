package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.fx.FxAnchor;
import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.fx.FxSpawns;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.PreviewFxTimeline;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The tracks of a sequence that are seen and heard and nothing else, played on a client: post-processing effects
 * (through Photon), Photon effects on its bodies ({@link FxTrack}), and sounds ({@link SoundTrack}).
 */
final class ClientSequenceTracks {

    private ClientSequenceTracks() {}

    static void install() {
        PostEffectTrack.TYPE.playedOnClientBy(PostEffect::start);
        FxTrack.TYPE.playedOnClientBy(Effects::start);
        SoundTrack.TYPE.playedOnClientBy(Sounds::start);
    }

    /** A post effect asked of Photon again every frame it shows, with its numbers as they are then. */
    private static final class PostEffect implements TrackRuntime {

        private final PostEffectTrack track;

        @Nullable
        private final IResourcePath effect;

        private final Map<String, Object> params = new HashMap<>();

        private PostEffect(PostEffectTrack track) {
            this.track = track;
            IResourcePath found = null;
            try {
                found = PhotonPostFX.parsePath(track.effect());
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.warn("[es] a sequence asks for post effect '{}', which is no path", track.effect());
            }
            this.effect = found;
        }

        @Nullable
        static TrackRuntime start(PostEffectTrack track, TrackContext context) {
            return context.isViewer() && !track.effect().isEmpty() ? new PostEffect(track) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            float weight = track.weightAt(time);
            if (effect == null || weight <= 0f) {
                return;
            }
            params.clear();
            track.params().forEach((name, curve) -> {
                if (!curve.isEmpty()) {
                    params.put(name, curve.eval(time, 0f));
                }
            });
            PhotonPostFX.submit(effect, params, weight);
        }
    }

    /**
     * What a played-through moment is measured from, for the tracks whose keys begin something once: up to where
     * their keys have been begun.
     *
     * <p>Not simply "where the last evaluation was": a client put back in step with its server is moved a fraction of a
     * second either way, and that is neither a seek nor playing — the moments it steps back over have been played, and
     * the ones it steps forward over have not. Only a seek ({@link TrackRuntime#sought}) moves the mark.
     */
    private static final class Begun {

        private float upTo = -1f;
        private boolean anywhere;

        /** The sequence was sent to {@code time} by a seek. */
        void sought(float time) {
            anywhere = true;
            // sent to the top: its first moment is still to come
            upTo = time <= 0f ? -1f : time;
        }

        /**
         * The sequence is at {@code time} without having played there: where a playback joined part-way begins.
         *
         * @return whether this is where it begins, rather than somewhere it was already
         */
        boolean arrivedAt(float time) {
            if (anywhere) {
                return false;
            }
            sought(time);
            return true;
        }

        /** Whether a moment at {@code at} is behind where the sequence has been begun up to. */
        boolean isPast(float at) {
            return at <= upTo;
        }

        /** Whether a moment at {@code at} is played through as the sequence plays on to {@code time}. */
        boolean reaches(float at, float time) {
            return at > upTo && at <= time;
        }

        void playedTo(float time) {
            anywhere = true;
            upTo = Math.max(upTo, time);
        }
    }

    /** The object of a body that effects and sounds are hung from; null for a body with no prefab on it. */
    @Nullable
    private static ESObject rootOf(@Nullable SequenceTarget target) {
        if (target == null) {
            return null;
        }
        PrefabInstance local = target.local();
        if (local != null) {
            return local.isDestroyed() ? null : local.root();
        }
        Entity entity = target.entity();
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        List<PrefabInstance> trees = runtime.all();
        return trees.isEmpty() ? null : trees.get(0).root();
    }

    /** An entity itself as what an effect hangs from: where a prefab on it would stand, turned as one would be. */
    private record EntityAnchor(Entity entity) implements FxAnchor {

        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            Vec3 at = entity.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y, (float) at.z);
            dest.rotate(IESEntity.of(entity).esOrientation(partialTicks, new Quaternionf()));
            dest.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
            return true;
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    /** Photon effects on a body: there for their sections' lengths, or begun as bursts. */
    private static final class Effects implements TrackRuntime {

        private final FxTrack track;
        private final TrackContext context;
        private final Begun begun = new Begun();

        /** The effect of each section the sequence is inside, for as long as it is. */
        private final Map<FxTrack.Section, FxHandle> open = new IdentityHashMap<>();

        /** The sections the sequence is inside whose effect could not be begun. */
        private final Set<FxTrack.Section> failed = Collections.newSetFromMap(new IdentityHashMap<>());

        /** Bursts still living out their time. */
        private final Map<FxHandle, FxTrack.Section> bursts = new IdentityHashMap<>();

        /** What each section does to its effect's properties, read from the section the first time it is wanted. */
        private final Map<FxTrack.Section, List<FxDrive>> drives = new IdentityHashMap<>();

        /**
         * What an effect put part-way through its life starts its randomness from: this playing's own, so that going
         * back and forth over one moment shows one picture, and another playing another.
         */
        private final long seed = new Random().nextLong();

        private float[] scratch = new float[FxPropertyTypes.HDR_COLOR_CHANNELS];

        private boolean paused;

        /** Sent somewhere by a seek: what is there now stands for another moment. */
        private boolean landed;

        @Override
        public void sought(float time) {
            begun.sought(time);
            landed = true;
        }

        private Effects(FxTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(FxTrack track, TrackContext context) {
            return context.binding() != null && !track.sections().isEmpty() ? new Effects(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            // put down at this moment rather than played to it: by a seek, or as a playing joined part-way begins
            boolean put = landed;
            landed = false;
            if (!played && begun.arrivedAt(time)) {
                put = true;
            }
            if (put) {
                drop();
            }
            List<FxTrack.Section> sections = track.sections();
            for (int i = 0; i < sections.size(); i++) {
                FxTrack.Section section = sections.get(i);
                if (section.isBurst()) {
                    if (played && begun.reaches(section.start(), time)) {
                        FxHandle handle = spawn(section);
                        if (handle != null) {
                            bursts.put(handle, section);
                        }
                    } else if (put && begun.isPast(section.start())) {
                        // begun before the moment the sequence was put at: as far through its own time as that
                        FxHandle handle = spawn(section);
                        if (handle != null) {
                            catchUp(section, i, handle, time);
                            if (handle.isAlive()) {
                                bursts.put(handle, section);
                            }
                        }
                    }
                    continue;
                }
                // a section with a length is there while the sequence is in it, however it got there: one held or
                // dragged to shows what is in it
                boolean inside = section.covers(time);
                if (inside && !open.containsKey(section) && !failed.contains(section)) {
                    FxHandle handle = spawn(section);
                    if (handle != null) {
                        open.put(section, handle);
                        if (!(played && begun.reaches(section.start(), time))) {
                            // Not begun by playing across the section's start: as old as the section is by now, not
                            // new. However it came to be so — put down inside it, or its body here only some frames
                            // after the sequence was (a viewer joining part-way has the body a moment later).
                            catchUp(section, i, handle, time);
                        }
                    } else if (FxPickers.fxOf(section.fx()) == null) {
                        // an effect there is none of is asked for once each time the section is come into, not
                        // every frame. A body not here yet is another matter: asked for again until it is
                        failed.add(section);
                    }
                } else if (!inside) {
                    failed.remove(section);
                    FxHandle handle = open.remove(section);
                    if (handle != null && handle.isAlive()) {
                        // jumped out of: gone at once. Played out of: as the section says
                        handle.stop(!played || section.destroyAtEnd());
                    }
                }
            }
            if (played) {
                begun.playedTo(time);
            }
            open.forEach((section, handle) -> drive(section, handle, section.progressAt(time)));
            bursts.keySet().removeIf(handle -> !handle.isAlive());
        }

        /** Everything there is taken away at once: it stands for a moment the sequence is no longer at. */
        private void drop() {
            open.values().forEach(handle -> handle.stop(true));
            bursts.keySet().forEach(handle -> handle.stop(true));
            open.clear();
            bursts.clear();
            failed.clear();
        }

        /**
         * Runs an effect just begun on to where it would be had the sequence played from its section's start to
         * {@code time}, with what the section does to its properties written as it goes.
         *
         * @implNote What a montage's paused preview does for its effect notifies ({@code PreviewFxTimeline.replay}),
         *     for one effect rather than a scene of them: that one clears its own preview scene and runs all of it on,
         *     and a sequence's effects are among a world's others.
         */
        private void catchUp(FxTrack.Section section, int index, FxHandle handle, float time) {
            if (!(handle instanceof PhotonFxInstance effect)) {
                return;
            }
            int ticks = Math.min(PreviewFxTimeline.MAX_REPLAY_TICKS, PreviewFxTimeline.ticksOf(time - section.start()));
            if (ticks <= 0) {
                return;
            }
            effect.setPlayRate(section.playRate());
            effect.restartSeeded(seed + index);
            List<FxDrive> driven = section.isBurst() ? List.<FxDrive>of() : drivesOf(section);
            float from = time - ticks / PreviewFxTimeline.TICKS_PER_SECOND;
            effect.advance(
                    ticks,
                    driven.isEmpty()
                            ? null
                            : tick -> drive(
                                    section,
                                    effect,
                                    section.progressAt(from + tick / PreviewFxTimeline.TICKS_PER_SECOND)));
            effect.setPlayRate(paused ? 0f : section.playRate());
        }

        private List<FxDrive> drivesOf(FxTrack.Section section) {
            return drives.computeIfAbsent(section, each -> {
                if (each.drives().isEmpty()) {
                    return List.of();
                }
                try {
                    return List.copyOf(FxDrive.loadAll(each.drives()));
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.warn(
                            "[es] a sequence's effect '{}' animates what cannot be read", each.fx(), e);
                    return List.of();
                }
            });
        }

        /** Writes what the section does to its effect's properties, as of {@code progress} through it. */
        private void drive(FxTrack.Section section, FxHandle handle, float progress) {
            for (FxDrive drive : drivesOf(section)) {
                if (drive.channelCount() > scratch.length) {
                    scratch = new float[drive.channelCount()];
                }
                drive.push(handle, progress, scratch);
            }
        }

        @Nullable
        private FxHandle spawn(FxTrack.Section section) {
            if (section.fx().isEmpty()) {
                return null;
            }
            ESObject root = rootOf(context.target());
            if (root == null) {
                return spawnOnBare(section);
            }
            ESObject named = section.at().isEmpty() ? null : root.findByPath(section.at());
            // not an object of the tree: a bone of the body, then
            String bone = named == null ? section.at() : "";
            FxHandle handle = FxPlaybacks.spawn(
                    section.fx(),
                    named != null ? named : root,
                    bone,
                    new Vector3f(section.offset()),
                    new Vector3f(section.rotation()),
                    new Vector3f(section.scale()),
                    section.attached(),
                    "");
            if (handle != null) {
                handle.setPlayRate(paused ? 0f : section.playRate());
            }
            return handle;
        }

        /** On a body with no prefab on it — a villager, a player as the game draws them: at its feet, turned as it is. */
        @Nullable
        private FxHandle spawnOnBare(FxTrack.Section section) {
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            if (entity == null || !entity.level().isClientSide()) {
                return null;
            }
            FxHandle handle = FxSpawns.spawn(
                    entity.level(),
                    section.fx(),
                    new EntityAnchor(entity),
                    section.attached(),
                    new Vector3f(section.offset()),
                    new Vector3f(section.rotation()),
                    new Vector3f(section.scale()),
                    new PhotonFxSource.Script(""),
                    null);
            if (handle != null) {
                handle.setPlayRate(paused ? 0f : section.playRate());
            }
            return handle;
        }

        /** Held with the sequence: an effect is on a clock of its own, and would run on while everything else stood. */
        @Override
        public void paused(boolean paused) {
            this.paused = paused;
            open.forEach((section, handle) -> handle.setPlayRate(paused ? 0f : section.playRate()));
            bursts.forEach((handle, section) -> handle.setPlayRate(paused ? 0f : section.playRate()));
        }

        /**
         * The sections' effects end as their sections say, and bursts stop giving out and die away: one that loops
         * would otherwise outlive the sequence for good. Set going again first — an effect stopped while it stands
         * still never dies away.
         */
        @Override
        public void finish() {
            open.forEach((section, handle) -> {
                if (handle.isAlive()) {
                    handle.setPlayRate(section.playRate());
                    handle.stop(section.destroyAtEnd());
                }
            });
            bursts.forEach((handle, section) -> {
                if (handle.isAlive()) {
                    handle.setPlayRate(section.playRate());
                    handle.stop(false);
                }
            });
            open.clear();
            bursts.clear();
        }
    }

    /** Sounds begun as the sequence plays through their moments. */
    private static final class Sounds implements TrackRuntime {

        private final SoundTrack track;
        private final TrackContext context;
        private final Begun begun = new Begun();

        private Sounds(SoundTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void sought(float time) {
            begun.sought(time);
        }

        @Nullable
        static TrackRuntime start(SoundTrack track, TrackContext context) {
            // what belongs to the sequence itself (music) is the viewers'; what is at a body, everyone's who hears it
            boolean heard = context.binding() != null || context.isViewer();
            return heard && !track.keys().isEmpty() ? new Sounds(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            if (!played) {
                begun.arrivedAt(time);
                return;
            }
            for (SoundTrack.Key key : track.keys()) {
                if (begun.reaches(key.time(), time)) {
                    play(key);
                }
            }
            begun.playedTo(time);
        }

        private void play(SoundTrack.Key key) {
            ResourceLocation id = ResourceLocation.tryParse(key.sound());
            Minecraft minecraft = Minecraft.getInstance();
            if (id == null || minecraft.level == null) {
                return;
            }
            SoundEvent sound = SoundEvent.createVariableRangeEvent(id);
            SequenceTarget target = context.target();
            Entity entity = target == null ? null : target.entity();
            SoundInstance playing;
            if (context.binding() == null) {
                // the sequence's own: from nowhere, as music is
                playing = SimpleSoundInstance.forUI(sound, key.pitch(), key.volume());
            } else if (target == null) {
                return;
            } else if (entity != null && key.attached()) {
                playing = new EntityBoundSoundInstance(
                        sound,
                        SoundSource.NEUTRAL,
                        key.volume(),
                        key.pitch(),
                        entity,
                        minecraft.level.random.nextLong());
            } else {
                Vec3 at = target.point(key.at(), context.partialTicks());
                if (at == null) {
                    return;
                }
                playing = new SimpleSoundInstance(
                        sound,
                        SoundSource.NEUTRAL,
                        key.volume(),
                        key.pitch(),
                        RandomSource.create(minecraft.level.random.nextLong()),
                        at.x,
                        at.y,
                        at.z);
            }
            minecraft.getSoundManager().play(playing);
        }
    }
}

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
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.Begun;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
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
 * The client-only, presentation tracks of a sequence: post effects (through Photon), Photon effects on bodies
 * ({@link FxTrack}) and sounds ({@link SoundTrack}).
 */
final class ClientSequenceTracks {

    private ClientSequenceTracks() {}

    static void install() {
        PostEffectTrack.TYPE.playedOnClientBy(PostEffect::start);
        FxTrack.TYPE.playedOnClientBy(Effects::start);
        SoundTrack.TYPE.playedOnClientBy(Sounds::start);
    }

    /** Submitted to Photon again every frame it shows, with its parameters evaluated at that moment. */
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
     * The root object effects hang from: the prefab the body is drawn as ({@link ESEntityRuntime#bodyTree}), and null
     * for one drawn as itself, which has them at its feet. Not whatever else it wears: a villager with a hat on is still
     * a villager, and an effect bound to it does not hang from the hat.
     */
    @Nullable
    private static ESObject rootOf(@Nullable SequenceTarget target) {
        if (target == null) {
            return null;
        }
        PrefabInstance local = target.local();
        if (local != null) {
            return local.isDestroyed() ? null : local.root();
        }
        PrefabInstance body = ESEntityRuntime.bodyTree(target.entity());
        return body == null ? null : body.root();
    }

    /** Anchors an effect to a bare entity, posed as a prefab on it would be. */
    private record EntityAnchor(Entity entity) implements FxAnchor {

        @Override
        public boolean world(Matrix4f dest, float partialTicks) {
            Vec3 at = entity.getPosition(partialTicks);
            dest.translation((float) at.x, (float) at.y, (float) at.z);
            dest.rotate(IESEntity.of(entity).esOrientation(partialTicks, new Quaternionf()));
            dest.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
            FxAnchor.asDrawn(entity, partialTicks, dest);
            return true;
        }

        @Override
        public boolean alive() {
            return !entity.isRemoved();
        }
    }

    /**
     * Effects another has just been started in place of. The particle engine draws one from the tick that takes it in,
     * so they stay until that tick is through: removed as the other starts, they would leave pictures with neither.
     */
    private static final List<FxHandle> REPLACED = new ArrayList<>();

    /** After each tick the particle engine ran in, and with no level left. */
    static void removeReplaced() {
        REPLACED.forEach(handle -> handle.stop(true));
        REPLACED.clear();
    }

    /** Photon effects on a body: held for a section's length, or spawned as one-shot bursts. */
    private static final class Effects implements TrackRuntime {

        private final FxTrack track;
        private final TrackContext context;
        private final Begun begun = new Begun();

        /** The effect of each section the playhead is inside. */
        private final Map<FxTrack.Section, FxHandle> open = new IdentityHashMap<>();

        /** Sections the playhead is inside whose effect could not be spawned. */
        private final Set<FxTrack.Section> failed = Collections.newSetFromMap(new IdentityHashMap<>());

        private final Map<FxHandle, FxTrack.Section> bursts = new IdentityHashMap<>();

        /** Each section's property drives, loaded on first use. */
        private final Map<FxTrack.Section, List<FxDrive>> drives = new IdentityHashMap<>();

        /**
         * Seed for effects caught up part-way. One per playback: scrubbing back and forth over one moment shows the same
         * picture, while another playback draws its own.
         */
        private final long seed;

        private float[] scratch = new float[FxPropertyTypes.HDR_COLOR_CHANNELS];

        private boolean paused;

        /** Set by a seek: the effects alive now belong to another moment and are dropped. */
        private boolean landed;

        /** The tick the effects alive were put in or after: none of them has been drawn while it is still that one. */
        private long putAt = ClientSequences.ticks();

        /** {@link FXHelper#generation} when the effects alive were last known to show their FX as it is now. */
        private int seenFx = FXHelper.generation();

        /** The tree the effects alive hang from; null on a body without one. */
        @Nullable
        private PrefabInstance hungFrom;

        @Override
        public void sought(float time) {
            begun.sought(time);
            landed = true;
        }

        /** Not landed: a burst keyed before its body came in never happened, and is not caught up. */
        @Override
        public void cameIn(float time) {
            begun.sought(time);
        }

        private Effects(FxTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
            this.seed = seedOf(track, context.binding(), context.player().seed());
        }

        private static long seedOf(FxTrack track, SequenceBinding binding, int playing) {
            int index = 0;
            for (SequenceTrack each : binding.tracks()) {
                if (each == track) {
                    break;
                }
                index++;
            }
            return new Random((playing * 31L + binding.id().hashCode()) * 31L + index).nextLong();
        }

        @Nullable
        static TrackRuntime start(FxTrack track, TrackContext context) {
            return context.binding() != null && !track.sections().isEmpty() ? new Effects(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            // arrived here by a seek or by joining part-way, not by playing to it
            boolean put = landed;
            landed = false;
            if (!played && begun.arrivedAt(time)) {
                put = true;
            }
            if (savedSince() || bodyBuiltAnew()) {
                put = true;
            }
            if (!put) {
                show(time, played, false);
                return;
            }
            Map<FxHandle, FxTrack.Section> before = setAside(paused);
            try {
                show(time, played, true);
            } finally {
                before.forEach((handle, section) -> {
                    if (open.containsKey(section) || bursts.containsValue(section)) {
                        REPLACED.add(handle);
                    } else {
                        handle.stop(true);
                    }
                });
            }
        }

        /**
         * Takes everything alive off this track: it belongs to a moment the sequence is no longer at.
         *
         * @param shownAgain it may be shown again at once: what has been drawn is returned, not removed
         */
        private Map<FxHandle, FxTrack.Section> setAside(boolean shownAgain) {
            Map<FxHandle, FxTrack.Section> alive = new IdentityHashMap<>(bursts);
            open.forEach((section, handle) -> alive.put(handle, section));
            open.clear();
            bursts.clear();
            failed.clear();
            boolean drawn = ClientSequences.ticks() != putAt;
            putAt = ClientSequences.ticks();
            if (shownAgain && drawn) {
                return alive;
            }
            alive.keySet().forEach(handle -> handle.stop(true));
            return Map.of();
        }

        /** @param put whether the moment was arrived at, not played to: what is under way there is caught up */
        private void show(float time, boolean played, boolean put) {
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
                        // a burst that began before the moment arrived at: caught up to its age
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
                // a section with a length shows while the playhead is in it, however it got there (scrubbing too)
                boolean inside = section.covers(context.within(time));
                if (inside && !open.containsKey(section) && !failed.contains(section)) {
                    FxHandle handle = spawn(section);
                    if (handle != null) {
                        open.put(section, handle);
                        if (!(played && begun.reaches(section.start(), time))) {
                            // not begun by playing across the start: caught up to the section's age. This also covers
                            // a body that arrives some frames after the sequence (a viewer joining part-way).
                            catchUp(section, i, handle, time);
                        }
                    } else if (FxPickers.fxOf(section.fx()) == null) {
                        // a missing effect is tried once per entry into the section, not every frame; a body that is
                        // not here yet is retried until it is
                        failed.add(section);
                    }
                } else if (!inside) {
                    failed.remove(section);
                    FxHandle handle = open.remove(section);
                    if (handle != null && handle.isAlive()) {
                        // jumped out of: removed at once; played out of: as the section says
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

        /** Whether an effect alive shows an FX saved since: the moment is put again with it as it is now. */
        private boolean savedSince() {
            int now = FXHelper.generation();
            if (now == seenFx) {
                return false;
            }
            seenFx = now;
            failed.clear();
            return open.values().stream().anyMatch(Effects::isSuperseded)
                    || bursts.keySet().stream().anyMatch(Effects::isSuperseded);
        }

        private static boolean isSuperseded(FxHandle handle) {
            return handle instanceof PhotonFxInstance effect && effect.isSuperseded();
        }

        /** Whether another tree has taken the place of theirs (its prefab was saved), which took the effects with it. */
        private boolean bodyBuiltAnew() {
            if (hungFrom == null
                    || hungFrom.endingFor() != EndPlayReason.REPLACED
                    || rootOf(context.target()) == null) {
                return false;
            }
            hungFrom = null;
            return true;
        }

        /**
         * Runs a just-spawned effect on to where it would be had the sequence played from the section's start to
         * {@code time}, applying the section's property drives as it goes.
         *
         * @implNote Like {@code PreviewFxTimeline.replay} for a montage preview, but for one effect: that one clears
         *     and reruns its whole preview scene, while a sequence's effects share the world with others.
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

        /** Applies the section's property drives at {@code progress} (0..1) through it. */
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
            // not an object of the tree: taken as a bone name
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
                hungFrom = root.tree();
                handle.setForcedDeath(section.destroyAtEnd());
                handle.setPlayRate(paused ? 0f : section.playRate());
            }
            return handle;
        }

        /** For a body with no prefab (a villager, a vanilla-drawn player): at its feet, turned as it is. */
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
                handle.setForcedDeath(section.destroyAtEnd());
                handle.setPlayRate(paused ? 0f : section.playRate());
            }
            return handle;
        }

        /** Effects run on their own clock, so a paused sequence has to freeze them itself. */
        @Override
        public void paused(boolean paused) {
            this.paused = paused;
            open.forEach((section, handle) -> handle.setPlayRate(paused ? 0f : section.playRate()));
            bursts.forEach((handle, section) -> handle.setPlayRate(paused ? 0f : section.playRate()));
        }

        /**
         * Section effects end as their sections say; bursts stop emitting and die away, or a looping one would outlive
         * the sequence. The play rate is restored first: an effect stopped while paused never dies away.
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

        @Override
        public void giveWay(Consumer<Runnable> afterwards) {
            REPLACED.addAll(setAside(true).keySet());
        }
    }

    /** Sound keys, started as playback crosses them. */
    private static final class Sounds implements TrackRuntime {

        private final SoundTrack track;
        private final TrackContext context;
        private final Begun begun = new Begun();

        private final Map<SoundInstance, SoundTrack.Key> sounding = new IdentityHashMap<>();

        private Sounds(SoundTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void sought(float time) {
            begun.sought(time);
            // seeking back before a key stops its sound: it will play again and would otherwise overlap itself
            stop(key -> !begun.isPast(key.time()));
        }

        /** Sounds are cut if the sequence was stopped early; played out, a sound still ringing rings out. */
        @Override
        public void finish() {
            if (!context.player().hasPlayedOut()) {
                stop(key -> true);
            }
            sounding.clear();
        }

        private void stop(Predicate<SoundTrack.Key> which) {
            SoundManager sounds = Minecraft.getInstance().getSoundManager();
            sounding.entrySet().removeIf(each -> {
                if (sounds.isActive(each.getKey()) && which.test(each.getValue())) {
                    sounds.stop(each.getKey());
                    return true;
                }
                return !sounds.isActive(each.getKey());
            });
        }

        @Nullable
        static TrackRuntime start(SoundTrack track, TrackContext context) {
            // the sequence's own sounds (music) are for viewers only; a body's are for anyone in earshot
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
                // the sequence's own: non-positional, like music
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
            // prunes the sounds that ended by themselves
            stop(each -> false);
            sounding.put(playing, key);
        }
    }
}

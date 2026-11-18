package com.lowdragmc.entitystudio.client.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.sequence.track.CueTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.photon.client.postfx.PhotonPostFX;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.joml.Vector3f;

/**
 * The tracks of a sequence that are seen and heard and nothing else, played on a client: post-processing effects
 * (through Photon), and the effects and sounds keyed at moments ({@link CueTrack}).
 */
final class ClientSequenceTracks {

    private ClientSequenceTracks() {}

    static void install() {
        PostEffectTrack.TYPE.playedOnClientBy(PostEffect::start);
        CueTrack.TYPE.playedOnClientBy(Cues::start);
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

    /** Effects and sounds begun as the sequence plays through their moments. */
    private static final class Cues implements TrackRuntime {

        private final CueTrack track;
        private final TrackContext context;
        private final List<FxHandle> effects = new ArrayList<>();

        private Cues(CueTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(CueTrack track, TrackContext context) {
            // what belongs to the sequence itself (music) is the viewers'; what is at a body, everyone's who sees it
            boolean heard = context.binding() != null || context.isViewer();
            return heard && !track.cues().isEmpty() ? new Cues(track, context) : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            if (!played) {
                // Gone to, not played to. A seek starts nothing it passes over, and what it goes back before is to
                // be played again; but a client put back in step with its server is moved by a fraction of a second
                // either way, and that is neither — the cues it steps back over have been played, and the ones it
                // steps forward over have not.
                if (Math.abs(time - begun) > SEEK) {
                    // sent to the top, or held there before anything was played: its first moment is still to come
                    begun = time <= 0f ? -1f : time;
                }
                return;
            }
            for (CueTrack.Cue cue : track.cues()) {
                // after the last one begun, up to where it is: a moment is played once, as an event is said once
                if (cue.time() > begun && cue.time() <= time) {
                    begin(cue);
                }
            }
            begun = Math.max(begun, time);
        }

        /** How far a jump must go to be a seek rather than a client being put back in step with its server. */
        private static final float SEEK = 0.5f;

        /** Up to where its cues have been begun; before the first moment until something is played. */
        private float begun = -1f;

        private void begin(CueTrack.Cue cue) {
            SequenceTarget target = context.target();
            if (cue.kind() == CueTrack.Kind.SOUND) {
                sound(cue, target);
            } else if (target != null) {
                effect(cue, target);
            }
        }

        private void effect(CueTrack.Cue cue, SequenceTarget target) {
            ESObject root = root(target);
            if (root == null) {
                // a body with no prefab on it has nothing for an effect to hang from
                return;
            }
            ESObject named = cue.at().isEmpty() ? null : root.findByPath(cue.at());
            // not an object of the tree: a bone of the body, then
            String bone = named == null ? cue.at() : "";
            FxHandle handle = FxPlaybacks.spawn(
                    cue.what(),
                    named != null ? named : root,
                    bone,
                    new Vector3f(),
                    new Vector3f(),
                    new Vector3f(cue.scale()),
                    cue.attached(),
                    "");
            if (handle != null) {
                effects.add(handle);
            }
        }

        @Nullable
        private static ESObject root(SequenceTarget target) {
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

        private void sound(CueTrack.Cue cue, @Nullable SequenceTarget target) {
            ResourceLocation id = ResourceLocation.tryParse(cue.what());
            Minecraft minecraft = Minecraft.getInstance();
            if (id == null || minecraft.level == null) {
                return;
            }
            SoundEvent sound = SoundEvent.createVariableRangeEvent(id);
            SoundInstance playing;
            Entity entity = target == null ? null : target.entity();
            if (target == null) {
                // the sequence's own: from nowhere, as music is
                playing = SimpleSoundInstance.forUI(sound, cue.pitch(), cue.scale());
            } else if (entity != null && cue.attached()) {
                playing = new EntityBoundSoundInstance(
                        sound,
                        SoundSource.NEUTRAL,
                        cue.scale(),
                        cue.pitch(),
                        entity,
                        minecraft.level.random.nextLong());
            } else {
                Vec3 at = target.point(cue.at(), context.partialTicks());
                if (at == null) {
                    return;
                }
                playing = new SimpleSoundInstance(
                        sound,
                        SoundSource.NEUTRAL,
                        cue.scale(),
                        cue.pitch(),
                        RandomSource.create(minecraft.level.random.nextLong()),
                        at.x,
                        at.y,
                        at.z);
            }
            minecraft.getSoundManager().play(playing);
        }

        /** Effects still going are let drain rather than cut; sounds ring out. */
        @Override
        public void finish() {
            for (FxHandle handle : effects) {
                if (handle.isAlive()) {
                    handle.stop(false);
                }
            }
            effects.clear();
        }
    }
}

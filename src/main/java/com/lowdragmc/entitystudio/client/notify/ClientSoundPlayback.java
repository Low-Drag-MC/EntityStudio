package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The client's sounds for common code — {@link SoundPlayback} over Minecraft's sound manager, placed the way
 * {@link PlaySoundNotify} places its sound: at a bone when the pose knows it, else at the body.
 */
public final class ClientSoundPlayback implements SoundPlayback {

    public static final ClientSoundPlayback INSTANCE = new ClientSoundPlayback();

    private ClientSoundPlayback() {}

    @Nullable
    @Override
    public SoundHandle play(
            ESObject body,
            String sound,
            SoundSource category,
            float volume,
            float pitch,
            String bone,
            @Nullable Vec3 at,
            boolean follow,
            boolean looping) {
        PrefabInstance tree = body.tree();
        if (tree == null) {
            return null;
        }
        // The tree's side first, as ClientFxPlayback asks: this playback is process-wide, and an integrated server's
        // tree must hear nothing
        Entity host = tree.host();
        if (host != null
                ? !host.level().isClientSide()
                : tree.level() == null || !tree.level().isClientSide()) {
            return null;
        }
        SoundEvent event = audible(sound, category);
        if (event == null) {
            return null;
        }
        PoseSourceComponent source = body.getComponentInParent(PoseSourceComponent.class);
        BoneLocator bones = source == null ? BoneLocator.NONE : new PoseBoneLocator(source);
        Playing playing = new Playing(
                event, category, volume, pitch, host, body, bones, bone == null ? "" : bone, at, follow, looping);
        Minecraft.getInstance().getSoundManager().play(playing);
        return playing;
    }

    @Nullable
    @Override
    public SoundHandle play(
            Entity entity,
            String sound,
            SoundSource category,
            float volume,
            float pitch,
            @Nullable Vec3 at,
            boolean follow,
            boolean looping) {
        if (!entity.level().isClientSide()) {
            return null;
        }
        SoundEvent event = audible(sound, category);
        if (event == null) {
            return null;
        }
        Playing playing =
                new Playing(event, category, volume, pitch, entity, null, BoneLocator.NONE, "", at, follow, looping);
        Minecraft.getInstance().getSoundManager().play(playing);
        return playing;
    }

    /** The sound event, or null when it is not registered or would be stopped as soon as it started. */
    @Nullable
    private static SoundEvent audible(@Nullable String sound, SoundSource category) {
        ResourceLocation id = ResourceLocation.tryParse(sound == null ? "" : sound);
        SoundEvent event = id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id);
        if (event == null) {
            return null;
        }
        // The sound engine stops whatever plays on a slider at 0 the tick after it starts (SoundEngine.tickNonPaused);
        // a loop kept going by whoever holds it would otherwise be started and stopped every tick. The master slider is
        // the listener's gain and stops nothing
        if (category != SoundSource.MASTER && Minecraft.getInstance().options.getSoundSourceVolume(category) <= 0f) {
            return null;
        }
        return event;
    }

    @Override
    public void preview(SoundEvent sound, float volume, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    /** One sound: placed once or every tick, played once or again and again, faded out when stopped. */
    private static final class Playing extends AbstractTickableSoundInstance implements SoundHandle {
        @Nullable
        private final Entity host;

        /** Null for an entity that carries no prefab. */
        @Nullable
        private final ESObject body;

        private final BoneLocator bones;
        private final String bone;
        private final boolean follow;
        private final Vector3f placed = new Vector3f();
        /** The volume asked for; {@link #volume} is what plays, a fade's share of it while one goes on. */
        private float fullVolume;

        private int fadeTicks;
        private int fadeLeft = -1;
        private float fadeVolume;

        Playing(
                SoundEvent event,
                SoundSource category,
                float volume,
                float pitch,
                @Nullable Entity host,
                @Nullable ESObject body,
                BoneLocator bones,
                String bone,
                @Nullable Vec3 at,
                boolean follow,
                boolean looping) {
            super(event, category, SoundInstance.createUnseededRandom());
            this.volume = volume;
            this.fullVolume = volume;
            this.pitch = pitch;
            this.looping = looping;
            this.host = host;
            this.body = body;
            this.bones = bones;
            this.bone = bone;
            this.follow = follow && at == null;
            if (at != null) {
                x = at.x;
                y = at.y;
                z = at.z;
            } else {
                place();
            }
        }

        /**
         * A loop starts even silent, as vanilla's minecart does: its volume can be raised while it plays (an engine
         * idling at 0), and without this the engine would drop it at the start (SoundEngine.play).
         */
        @Override
        public boolean canStartSilent() {
            return looping;
        }

        @Override
        public void tick() {
            // gone with its entity, or — with none — with its tree
            if (host != null ? host.isRemoved() : body == null || body.tree() == null) {
                stop();
                return;
            }
            if (follow) {
                place();
            }
            if (fadeLeft >= 0) {
                if (fadeLeft == 0) {
                    stop();
                    return;
                }
                float progress = 1f - (float) fadeLeft / fadeTicks;
                volume = fullVolume + (fullVolume * fadeVolume - fullVolume) * progress;
                fadeLeft--;
            }
        }

        private void place() {
            if (PlaySoundNotify.locate(bones, bone, host, body, placed)) {
                x = placed.x;
                y = placed.y;
                z = placed.z;
            }
        }

        @Override
        public boolean isPlaying() {
            return !isStopped() && Minecraft.getInstance().getSoundManager().isActive(this);
        }

        @Override
        public void stop(float fadeSeconds, float fadeVolume) {
            int ticks = Math.round(fadeSeconds * 20f);
            if (ticks <= 0) {
                stop();
                return;
            }
            this.fadeTicks = ticks;
            this.fadeLeft = ticks;
            this.fadeVolume = Math.clamp(fadeVolume, 0f, 1f);
        }

        @Override
        public void setVolume(float volume) {
            fullVolume = volume;
            if (fadeLeft < 0) {
                this.volume = volume;
            }
        }

        @Override
        public void setPitch(float pitch) {
            this.pitch = pitch;
        }

        @Override
        public void setPosition(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}

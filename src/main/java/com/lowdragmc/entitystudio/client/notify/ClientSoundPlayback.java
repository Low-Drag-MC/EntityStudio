package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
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
 * <b>The client's sounds for common code</b> — {@link SoundPlayback} over Minecraft's sound manager, placed the way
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
        // ⚠️ The tree's side first, as ClientFxPlayback asks: this playback is process-wide, and an integrated server's
        // tree must hear nothing
        Entity host = tree.host();
        if (host != null
                ? !host.level().isClientSide()
                : tree.level() == null || !tree.level().isClientSide()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(sound == null ? "" : sound);
        SoundEvent event = id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id);
        if (event == null) {
            return null;
        }
        PoseSourceComponent source = body.getComponentInParent(PoseSourceComponent.class);
        BoneLocator bones = source == null ? BoneLocator.NONE : new PoseBoneLocator(source);
        Playing playing =
                new Playing(event, volume, pitch, host, body, bones, bone == null ? "" : bone, at, follow, looping);
        Minecraft.getInstance().getSoundManager().play(playing);
        return playing;
    }

    /** One sound: placed once or every tick, played once or again and again, faded out when stopped. */
    private static final class Playing extends AbstractTickableSoundInstance implements SoundHandle {
        @Nullable
        private final Entity host;

        private final ESObject body;
        private final BoneLocator bones;
        private final String bone;
        private final boolean follow;
        private final float fullVolume;
        private final Vector3f placed = new Vector3f();
        private int fadeTicks;
        private int fadeLeft = -1;
        private float fadeVolume;

        Playing(
                SoundEvent event,
                float volume,
                float pitch,
                @Nullable Entity host,
                ESObject body,
                BoneLocator bones,
                String bone,
                @Nullable Vec3 at,
                boolean follow,
                boolean looping) {
            super(event, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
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

        @Override
        public void tick() {
            // gone with its entity, or — with none — with its tree
            if (host != null ? host.isRemoved() : body.tree() == null) {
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
    }
}

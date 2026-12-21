package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One sound a cue plays — Unreal's {@code FGameplayCueNotify_SoundInfo}: where and whether as an FX entry is
 * ({@link CueParticle}), and for a looping one how it fades as it stops.
 *
 * @param sound            the sound event, {@code namespace:path}
 * @param bone             where on the body, by bone name; empty for the body itself
 * @param attached         whether it moves with the body — Unreal's {@code AttachPolicy}. Only on the body: one
 *                         played at a hit or a given place stays there
 * @param volume           how loud. Not Unreal's: its volume is the sound asset's, and a Minecraft sound event has
 *                         none an author can set
 * @param pitch            how high — the same
 * @param loopingFadeOutDuration a looping sound's fade as it stops, in seconds — Unreal's
 *                         {@code LoopingFadeOutDuration}
 * @param loopingFadeVolumeLevel the volume, of its own, it fades to — Unreal's {@code LoopingFadeVolumeLevel}
 * @param chanceToPlay     {@code 0..1}
 * @param locallyControlledSource whose control {@code locallyControlledPolicy} asks about
 * @param locallyControlledPolicy whether it plays for the player in control, for everyone else, or for all
 * @param sourceTagRequirements what the cue's source tags must hold for it to play — as an FX row's
 * @param targetTagRequirements what the tags of the body it landed on must hold — as an FX row's
 */
public record CueSound(
        String sound,
        String bone,
        boolean attached,
        float volume,
        float pitch,
        float loopingFadeOutDuration,
        float loopingFadeVolumeLevel,
        float chanceToPlay,
        CueParticle.LocallyControlledSource locallyControlledSource,
        CueParticle.LocallyControlledPolicy locallyControlledPolicy,
        GameplayTagRequirements sourceTagRequirements,
        GameplayTagRequirements targetTagRequirements) {

    /** Unreal's {@code LoopingFadeOutDuration} default ({@code FGameplayCueNotify_SoundInfo}'s constructor). */
    public static final float DEFAULT_FADE_OUT = 0.5f;

    public CueSound {
        sound = sound == null ? "" : sound;
        bone = bone == null ? "" : bone;
        loopingFadeOutDuration = Math.max(0f, loopingFadeOutDuration);
        loopingFadeVolumeLevel = Math.clamp(loopingFadeVolumeLevel, 0f, 1f);
        chanceToPlay = Math.clamp(chanceToPlay, 0f, 1f);
        locallyControlledSource = locallyControlledSource == null
                ? CueParticle.LocallyControlledSource.INSTIGATOR
                : locallyControlledSource;
        locallyControlledPolicy =
                locallyControlledPolicy == null ? CueParticle.LocallyControlledPolicy.ALWAYS : locallyControlledPolicy;
        sourceTagRequirements = CueParticle.ownCopy(sourceTagRequirements);
        targetTagRequirements = CueParticle.ownCopy(targetTagRequirements);
    }

    /**
     * A sound at the body, played every time — Unreal's defaults (the {@code FGameplayCueNotify_PlacementInfo} and
     * {@code FGameplayCueNotify_SoundInfo} constructors).
     */
    public static CueSound of(String sound) {
        return new CueSound(sound, "", false, 1f, 1f, DEFAULT_FADE_OUT, 0f, 1f, null, null, null, null);
    }

    /** The same, played only when the cue's tags meet these — see the record's two requirements. */
    public CueSound onlyWhen(@Nullable GameplayTagRequirements source, @Nullable GameplayTagRequirements target) {
        return new CueSound(
                sound,
                bone,
                attached,
                volume,
                pitch,
                loopingFadeOutDuration,
                loopingFadeVolumeLevel,
                chanceToPlay,
                locallyControlledSource,
                locallyControlledPolicy,
                source,
                target);
    }

    /** A copy, so the row's own stays as the asset said — as an FX row's. */
    @Override
    public GameplayTagRequirements sourceTagRequirements() {
        return sourceTagRequirements.copy();
    }

    /** A copy, so the row's own stays as the asset said — as an FX row's. */
    @Override
    public GameplayTagRequirements targetTagRequirements() {
        return targetTagRequirements.copy();
    }

    /** A half-filled row — skipped. */
    public boolean isEmpty() {
        return sound.isEmpty();
    }

    /**
     * Plays it for one event on {@code target}, or nothing when it does not play.
     *
     * @param looping play it until stopped — a looping notify's loop
     */
    @Nullable
    public SoundPlayback.SoundHandle play(ESObject target, GameplayCueParameters parameters, boolean looping) {
        SoundPlayback playback = SoundPlaybacks.current();
        CueSpawnContext spawn = CueSpawnContext.of(target, parameters);
        if (isEmpty()
                || playback == null
                || !parameters.meets(sourceTagRequirements, targetTagRequirements)
                || spawn == null
                || !spawn.shouldSpawn(chanceToPlay, locallyControlledSource, locallyControlledPolicy)) {
            return null;
        }
        Vec3 place = spawn.place();
        return playback.play(
                spawn.anchor(),
                sound,
                SoundSource.NEUTRAL,
                volume,
                pitch,
                bone,
                place,
                attached && place == null,
                looping);
    }
}

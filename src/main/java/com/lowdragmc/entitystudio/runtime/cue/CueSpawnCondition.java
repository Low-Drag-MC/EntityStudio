package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import org.jetbrains.annotations.Nullable;

/**
 * Whether one row of a cue plays — an FX row's ({@link CueParticle}) and a sound row's ({@link CueSound}) alike:
 * Unreal's {@code FGameplayCueNotify_SpawnCondition}, with the cue's tags asked too.
 *
 * @param chanceToPlay            {@code 0..1} — Unreal's {@code ChanceToPlay}
 * @param locallyControlledSource whose control {@link #locallyControlledPolicy} asks about
 * @param locallyControlledPolicy whether it plays for the player in control, for everyone else, or for all
 * @param sourceTagRequirements   what the cue's source tags must hold for it to play
 *                                ({@link GameplayCueParameters#aggregatedSourceTags}) — a critical hit's bigger spark
 *                                requires effect.critical, the plain one ignores it. Empty, it always plays
 * @param targetTagRequirements   what the tags of the body it landed on must hold
 *                                ({@link GameplayCueParameters#aggregatedTargetTags})
 * @implNote The two tag requirements are not Unreal's: its data-only notifies have no tag condition, and a Blueprint
 *           notify asks {@code DoesGameplayCueMeetTagRequirements} itself. Here a notify is data only, so the
 *           condition is on each row. Unreal's surface types are not here: a hit here carries no physical material.
 */
public record CueSpawnCondition(
        float chanceToPlay,
        LocallyControlledSource locallyControlledSource,
        LocallyControlledPolicy locallyControlledPolicy,
        GameplayTagRequirements sourceTagRequirements,
        GameplayTagRequirements targetTagRequirements) {

    /** Plays every time, for everyone — Unreal's defaults. */
    public static final CueSpawnCondition ALWAYS = new CueSpawnCondition(1f, null, null, null, null);

    /** Unreal's {@code EGameplayCueNotify_LocallyControlledSource}. */
    public enum LocallyControlledSource {
        /** Whoever caused the effect. */
        INSTIGATOR,
        /** The body it plays on. */
        TARGET
    }

    /** Unreal's {@code EGameplayCueNotify_LocallyControlledPolicy}. */
    public enum LocallyControlledPolicy {
        ALWAYS,
        /** Only for the player in control — a first-person flash. */
        LOCAL_ONLY,
        /** For everyone but that player. */
        NOT_LOCAL
    }

    public CueSpawnCondition {
        chanceToPlay = Math.clamp(chanceToPlay, 0f, 1f);
        locallyControlledSource =
                locallyControlledSource == null ? LocallyControlledSource.INSTIGATOR : locallyControlledSource;
        locallyControlledPolicy =
                locallyControlledPolicy == null ? LocallyControlledPolicy.ALWAYS : locallyControlledPolicy;
        sourceTagRequirements = ownCopy(sourceTagRequirements);
        targetTagRequirements = ownCopy(targetTagRequirements);
    }

    /** The same chance and control, asking these of the cue's tags instead. */
    public CueSpawnCondition withTagRequirements(
            @Nullable GameplayTagRequirements source, @Nullable GameplayTagRequirements target) {
        return new CueSpawnCondition(chanceToPlay, locallyControlledSource, locallyControlledPolicy, source, target);
    }

    /** A copy, so the row's own stays as the asset said — see {@link #ownCopy}. */
    @Override
    public GameplayTagRequirements sourceTagRequirements() {
        return sourceTagRequirements.copy();
    }

    /** A copy, so the row's own stays as the asset said — see {@link #ownCopy}. */
    @Override
    public GameplayTagRequirements targetTagRequirements() {
        return targetTagRequirements.copy();
    }

    /**
     * Whether the row plays now — the cue's tags first, so a row whose tags say no spends no roll of its chance; then
     * Unreal's {@code ShouldSpawn}: who is in control, and the chance.
     */
    boolean allows(CueSpawnContext spawn, GameplayCueParameters parameters) {
        return parameters.meets(sourceTagRequirements, targetTagRequirements)
                && spawn.shouldSpawn(chanceToPlay, locallyControlledSource, locallyControlledPolicy);
    }

    /**
     * A copy nobody else holds: requirements are mutable, as an Inspector edits them in place, and an asset's row must
     * not change under a notify already playing it. Handed out as copies too.
     */
    private static GameplayTagRequirements ownCopy(@Nullable GameplayTagRequirements requirements) {
        return requirements == null ? new GameplayTagRequirements() : requirements.copy();
    }
}

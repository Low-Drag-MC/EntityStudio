package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * One FX a cue plays — Unreal's {@code FGameplayCueNotify_ParticleInfo} with its placement
 * ({@code FGameplayCueNotify_PlacementInfo}) and spawn condition ({@code FGameplayCueNotify_SpawnCondition}).
 *
 * <p>Where: at the hit, when the effect landed somewhere (its normal turned up out of the surface); otherwise at the
 * place the cue was given; otherwise on the body, at {@link #bone} — Unreal's {@code FindSpawnTransform}.
 *
 * @param fx       the Photon FX, {@code namespace:path}
 * @param bone     where on the body, by bone name; empty for the body itself
 * @param attached whether it follows the body — Unreal's {@code AttachPolicy}; off, it stays where it spawned. Only on
 *                 the body: one played at a hit or a given place stays there, where Unreal's would attach to the
 *                 target at that point
 * @param offset   from where it spawns, in that place's own frame
 * @param rotation Euler degrees, XYZ, on top of the place's
 * @param scale    how large
 * @param chanceToPlay {@code 0..1} — Unreal's {@code ChanceToPlay}
 * @param locallyControlledSource whose control {@link #locallyControlledPolicy} asks about
 * @param locallyControlledPolicy whether it plays for the player in control, for everyone else, or for all
 * @param sourceTagRequirements what the cue's source tags must hold for it to play
 *                 ({@link GameplayCueParameters#aggregatedSourceTags}) — a critical hit's bigger spark requires
 *                 effect.critical, the plain one ignores it. Empty, it always plays
 * @param targetTagRequirements what the tags of the body it landed on must hold
 *                 ({@link GameplayCueParameters#aggregatedTargetTags})
 * @implNote The two tag requirements are not Unreal's: its data-only notifies have no tag condition, and a Blueprint
 *           notify asks {@code DoesGameplayCueMeetTagRequirements} itself. Here a notify is data only, so the
 *           condition is on each row.
 */
public record CueParticle(
        String fx,
        String bone,
        boolean attached,
        Vector3f offset,
        Vector3f rotation,
        Vector3f scale,
        float chanceToPlay,
        LocallyControlledSource locallyControlledSource,
        LocallyControlledPolicy locallyControlledPolicy,
        GameplayTagRequirements sourceTagRequirements,
        GameplayTagRequirements targetTagRequirements) {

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

    public CueParticle {
        fx = fx == null ? "" : fx;
        bone = bone == null ? "" : bone;
        offset = offset == null ? new Vector3f() : new Vector3f(offset);
        rotation = rotation == null ? new Vector3f() : new Vector3f(rotation);
        scale = scale == null ? new Vector3f(1f) : new Vector3f(scale);
        chanceToPlay = Math.clamp(chanceToPlay, 0f, 1f);
        locallyControlledSource =
                locallyControlledSource == null ? LocallyControlledSource.INSTIGATOR : locallyControlledSource;
        locallyControlledPolicy =
                locallyControlledPolicy == null ? LocallyControlledPolicy.ALWAYS : locallyControlledPolicy;
        sourceTagRequirements = ownCopy(sourceTagRequirements);
        targetTagRequirements = ownCopy(targetTagRequirements);
    }

    /** An FX at a bone, played every time. */
    public static CueParticle of(String fx, String bone, boolean attached) {
        return new CueParticle(fx, bone, attached, null, null, null, 1f, null, null, null, null);
    }

    /** The same, played only when the cue's tags meet these — see the record's two requirements. */
    public CueParticle onlyWhen(@Nullable GameplayTagRequirements source, @Nullable GameplayTagRequirements target) {
        return new CueParticle(
                fx,
                bone,
                attached,
                offset,
                rotation,
                scale,
                chanceToPlay,
                locallyControlledSource,
                locallyControlledPolicy,
                source,
                target);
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
     * A copy nobody else holds: requirements are mutable, as an Inspector edits them in place, and an asset's row must
     * not change under a notify already playing it. Handed out as copies too.
     */
    static GameplayTagRequirements ownCopy(@Nullable GameplayTagRequirements requirements) {
        return requirements == null ? new GameplayTagRequirements() : requirements.copy();
    }

    /** A half-filled row — skipped. */
    public boolean isEmpty() {
        return fx.isEmpty();
    }

    /**
     * Spawns it for one event on {@code target}, or nothing when it does not play — no FX, this side draws nothing,
     * the condition says no, or the body has nowhere to put it.
     */
    @Nullable
    public FxHandle play(ESObject target, GameplayCueParameters parameters) {
        FxPlayback playback = FxPlaybacks.current();
        CueSpawnContext spawn = CueSpawnContext.of(target, parameters);
        if (isEmpty()
                || playback == null
                || !parameters.meets(sourceTagRequirements, targetTagRequirements)
                || spawn == null
                || !spawn.shouldSpawn(chanceToPlay, locallyControlledSource, locallyControlledPolicy)) {
            return null;
        }
        String tag = parameters.matchedTagName().name();
        Vec3 place = spawn.place();
        if (place != null) {
            return playback.spawnAtLocation(spawn.tree(), fx, place, spawn.normal(), offset, rotation, scale, tag);
        }
        ESObject on = spawn.anchor();
        return bone.isEmpty()
                ? playback.spawnAt(on, fx, attached, offset, rotation, scale, tag)
                : playback.spawnAtBone(on, bone, fx, attached, offset, rotation, scale, tag);
    }
}

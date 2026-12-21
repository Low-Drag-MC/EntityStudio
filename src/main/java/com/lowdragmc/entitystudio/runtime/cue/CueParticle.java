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
 * ({@code FGameplayCueNotify_PlacementInfo}) and spawn condition ({@link CueSpawnCondition}).
 *
 * <p>Where: at the hit, when the effect landed somewhere (its normal turned up out of the surface); otherwise at the
 * place the cue was given; otherwise on the body, at {@link #bone} — Unreal's {@code FindSpawnTransform}.
 *
 * @param fx        the Photon FX, {@code namespace:path}
 * @param bone      where on the body, by bone name; empty for the body itself
 * @param attached  whether it follows the body — Unreal's {@code AttachPolicy}; off, it stays where it spawned. Only on
 *                  the body: one played at a hit or a given place stays there, where Unreal's would attach to the
 *                  target at that point
 * @param offset    from where it spawns, in that place's own frame
 * @param rotation  Euler degrees, XYZ, on top of the place's
 * @param scale     how large
 * @param condition whether it plays — its chance, whose control, and the cue's tags
 */
public record CueParticle(
        String fx,
        String bone,
        boolean attached,
        Vector3f offset,
        Vector3f rotation,
        Vector3f scale,
        CueSpawnCondition condition) {

    public CueParticle {
        fx = fx == null ? "" : fx;
        bone = bone == null ? "" : bone;
        offset = offset == null ? new Vector3f() : new Vector3f(offset);
        rotation = rotation == null ? new Vector3f() : new Vector3f(rotation);
        scale = scale == null ? new Vector3f(1f) : new Vector3f(scale);
        condition = condition == null ? CueSpawnCondition.ALWAYS : condition;
    }

    /** An FX at a bone, played every time. */
    public static CueParticle of(String fx, String bone, boolean attached) {
        return new CueParticle(fx, bone, attached, null, null, null, null);
    }

    /** The same, played only when the cue's tags meet these — see {@link CueSpawnCondition}. */
    public CueParticle onlyWhen(@Nullable GameplayTagRequirements source, @Nullable GameplayTagRequirements target) {
        return new CueParticle(
                fx, bone, attached, offset, rotation, scale, condition.withTagRequirements(source, target));
    }

    /** A half-filled row — skipped. */
    public boolean isEmpty() {
        return fx.isEmpty();
    }

    /**
     * Spawns it for one event on {@code target}, or nothing when it does not play — no FX, this side draws nothing,
     * the body has nowhere to put it, or the condition says no.
     */
    @Nullable
    public FxHandle play(ESObject target, GameplayCueParameters parameters) {
        FxPlayback playback = FxPlaybacks.current();
        CueSpawnContext spawn = CueSpawnContext.of(target, parameters);
        if (isEmpty() || playback == null || spawn == null || !condition.allows(spawn, parameters)) {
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

package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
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
 * @param fx          the Photon FX, {@code namespace:path}
 * @param placement   where it plays
 * @param bone        where on the body, by bone name; empty for the body itself. Not asked
 *                    {@link Placement#ABOVE_BODY} nor {@link Placement#AROUND_BODY}
 * @param attached    whether it follows the body — Unreal's {@code AttachPolicy}; off, it stays where it spawned. Only
 *                    on the body: one played at a hit or a given place stays there, where Unreal's would attach to the
 *                    target at that point
 * @param forcedDeath whether it is dropped at once when the body is gone, rather than let come to its end
 *                    ({@link FxHandle#setForcedDeath})
 * @param offset      from where it spawns, in that place's own frame
 * @param rotation    Euler degrees, XYZ, on top of the place's
 * @param scale       how large
 * @param firstPerson whether it shows to who looks out of the body the cue is on, wherever it plays
 * @param condition   whether it plays — its chance, whose control, and the cue's tags
 */
public record CueParticle(
        String fx,
        Placement placement,
        String bone,
        boolean attached,
        boolean forcedDeath,
        Vector3f offset,
        Vector3f rotation,
        Vector3f scale,
        FirstPersonEffect firstPerson,
        CueSpawnCondition condition) {

    /**
     * Where a cue's FX plays.
     *
     * @implNote Unreal's has only {@link #HIT_OR_BODY}. What shows a state a body is in belongs on the body, however the
     *           effect came to it, and the blow that brought it would leave it at the hit.
     */
    public enum Placement {
        /**
         * At the hit, when the effect landed against something (its normal turned up out of the surface); otherwise at
         * the place the cue was given; otherwise on the body — Unreal's {@code FindSpawnTransform}.
         */
        HIT_OR_BODY,
        /** On the body, wherever the effect landed. */
        BODY,
        /** Over the body's top, upright, larger over a wider body. Not shown over one that is invisible. */
        ABOVE_BODY,
        /**
         * At the body's feet, upright and facing where it faces, larger for a larger body: for what goes round it or
         * before it. Not shown round one that is invisible.
         */
        AROUND_BODY
    }

    public CueParticle {
        fx = fx == null ? "" : fx;
        placement = placement == null ? Placement.HIT_OR_BODY : placement;
        bone = bone == null ? "" : bone;
        offset = offset == null ? new Vector3f() : new Vector3f(offset);
        rotation = rotation == null ? new Vector3f() : new Vector3f(rotation);
        scale = scale == null ? new Vector3f(1f) : new Vector3f(scale);
        firstPerson = firstPerson == null ? FirstPersonEffect.WORLD : firstPerson;
        condition = condition == null ? CueSpawnCondition.ALWAYS : condition;
    }

    /** One that ends naturally once the body is gone. */
    public CueParticle(
            String fx,
            Placement placement,
            String bone,
            boolean attached,
            Vector3f offset,
            Vector3f rotation,
            Vector3f scale,
            FirstPersonEffect firstPerson,
            CueSpawnCondition condition) {
        this(fx, placement, bone, attached, false, offset, rotation, scale, firstPerson, condition);
    }

    /** One where the effect landed, or on the body. */
    public CueParticle(
            String fx,
            String bone,
            boolean attached,
            Vector3f offset,
            Vector3f rotation,
            Vector3f scale,
            CueSpawnCondition condition) {
        this(fx, Placement.HIT_OR_BODY, bone, attached, offset, rotation, scale, null, condition);
    }

    /** An FX at a bone, played every time. */
    public static CueParticle of(String fx, String bone, boolean attached) {
        return new CueParticle(fx, bone, attached, null, null, null, null);
    }

    /** An FX that goes where the body goes, played every time. */
    public static CueParticle following(String fx, Placement placement) {
        return new CueParticle(fx, placement, "", true, null, null, null, null, null);
    }

    /** The same, played only when the cue's tags meet these — see {@link CueSpawnCondition}. */
    public CueParticle onlyWhen(@Nullable GameplayTagRequirements source, @Nullable GameplayTagRequirements target) {
        return new CueParticle(
                fx,
                placement,
                bone,
                attached,
                forcedDeath,
                offset,
                rotation,
                scale,
                firstPerson,
                condition.withTagRequirements(source, target));
    }

    /** The same, shown or not to who looks out of the body the cue is on. */
    public CueParticle inFirstPerson(FirstPersonEffect shown) {
        return new CueParticle(fx, placement, bone, attached, forcedDeath, offset, rotation, scale, shown, condition);
    }

    /** The same, dropped at once when the body is gone. */
    public CueParticle withForcedDeath() {
        return new CueParticle(fx, placement, bone, attached, true, offset, rotation, scale, firstPerson, condition);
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
        FxHandle made = spawn(playback, spawn, parameters.matchedTagName().name());
        if (made != null) {
            made.setFirstPerson(firstPerson);
            made.setForcedDeath(forcedDeath);
        }
        return made;
    }

    @Nullable
    private FxHandle spawn(FxPlayback playback, CueSpawnContext spawn, String tag) {
        if (placement == Placement.ABOVE_BODY) {
            return playback.spawnAbove(spawn.tree(), fx, attached, offset, rotation, scale, tag);
        }
        if (placement == Placement.AROUND_BODY) {
            return playback.spawnAround(spawn.tree(), fx, attached, offset, rotation, scale, tag);
        }
        Vec3 place = placement == Placement.HIT_OR_BODY ? spawn.place() : null;
        if (place != null) {
            return playback.spawnAtLocation(spawn.tree(), fx, place, spawn.normal(), offset, rotation, scale, tag);
        }
        ESObject on = spawn.anchor();
        return bone.isEmpty()
                ? playback.spawnAt(on, fx, attached, offset, rotation, scale, tag)
                : playback.spawnAtBone(on, bone, fx, attached, offset, rotation, scale, tag);
    }
}

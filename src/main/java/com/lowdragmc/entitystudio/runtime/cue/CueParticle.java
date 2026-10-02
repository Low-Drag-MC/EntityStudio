package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.concurrent.ThreadLocalRandom;

/**
 * <b>One FX a cue plays</b> — Unreal's {@code FGameplayCueNotify_ParticleInfo} with its placement
 * ({@code FGameplayCueNotify_PlacementInfo}) and spawn condition ({@code FGameplayCueNotify_SpawnCondition}).
 *
 * <p>Where: at the hit, when the effect landed somewhere (its normal turned up out of the surface); otherwise at the
 * place the cue was given; otherwise on the body, at {@link #bone} — Unreal's {@code FindSpawnTransform}
 * ({@code GameplayCueNotifyTypes.cpp:225-271}).
 *
 * @param fx       the Photon FX, {@code namespace:path}
 * @param bone     where on the body, by bone name; empty for the body itself
 * @param attached whether it follows the body — Unreal's {@code AttachPolicy}; off, it stays where it spawned.
 *                 ⚠️ Only on the body: one played at a hit or a given place stays there, where Unreal's would attach to
 *                 the target at that point
 * @param offset   from where it spawns, in that place's own frame
 * @param rotation Euler degrees, XYZ, on top of the place's
 * @param scale    how large
 * @param chanceToPlay {@code 0..1} — Unreal's {@code ChanceToPlay}
 * @param locallyControlledSource whose control {@link #locallyControlledPolicy} asks about
 * @param locallyControlledPolicy whether it plays for the player in control, for everyone else, or for all
 */
public record CueParticle(String fx, String bone, boolean attached, Vector3f offset, Vector3f rotation,
                          Vector3f scale, float chanceToPlay, LocallyControlledSource locallyControlledSource,
                          LocallyControlledPolicy locallyControlledPolicy) {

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
        locallyControlledSource = locallyControlledSource == null ? LocallyControlledSource.INSTIGATOR
                : locallyControlledSource;
        locallyControlledPolicy = locallyControlledPolicy == null ? LocallyControlledPolicy.ALWAYS
                : locallyControlledPolicy;
    }

    /** An FX at a bone, played every time. */
    public static CueParticle of(String fx, String bone, boolean attached) {
        return new CueParticle(fx, bone, attached, null, null, null, 1f, null, null);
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
    public FxHandle play(AbilitySystemComponent target, GameplayCueParameters parameters) {
        FxPlayback playback = FxPlaybacks.current();
        ESObject body = target.owner();
        PrefabInstance tree = body == null ? null : body.tree();
        if (isEmpty() || playback == null || tree == null || !shouldSpawn(target, parameters)) {
            return null;
        }
        String tag = parameters.matchedTag().name();
        KeptHit hit = parameters.context().hit();
        if (hit != null && hit.blocking()) {
            Vector3f normal = hit.impactNormal();
            return playback.spawnAtLocation(tree, fx, hit.impactPoint(), normal, offset, rotation, scale, tag);
        }
        if (!parameters.location().equals(Vec3.ZERO)) {
            Vec3 normal = parameters.normal();
            return playback.spawnAtLocation(tree, fx, parameters.location(),
                    new Vector3f((float) normal.x, (float) normal.y, (float) normal.z), offset, rotation, scale, tag);
        }
        ESObject root = tree.root() == null ? body : tree.root();
        return bone.isEmpty()
                ? playback.spawnAt(root, fx, attached, offset, rotation, scale, tag)
                : playback.spawnAtBone(root, bone, fx, attached, offset, rotation, scale, tag);
    }

    /** Unreal's {@code FGameplayCueNotify_SpawnCondition::ShouldSpawn} ({@code GameplayCueNotifyTypes.cpp:150-205}). */
    private boolean shouldSpawn(AbilitySystemComponent target, GameplayCueParameters parameters) {
        if (locallyControlledPolicy != LocallyControlledPolicy.ALWAYS) {
            boolean local = isLocallyControlled(sourceOf(target, parameters.context()));
            if (local != (locallyControlledPolicy == LocallyControlledPolicy.LOCAL_ONLY)) {
                return false;
            }
        }
        return chanceToPlay >= 1f || ThreadLocalRandom.current().nextFloat() < chanceToPlay;
    }

    @Nullable
    private Entity sourceOf(AbilitySystemComponent target, EffectContext context) {
        PrefabInstance tree = target.owner() == null ? null : target.owner().tree();
        Entity host = tree == null ? null : tree.host();
        if (locallyControlledSource == LocallyControlledSource.TARGET) {
            return host;
        }
        Level level = host == null ? null : host.level();
        return context.instigator(level);
    }

    /** Unreal's {@code FindLocalPlayerController}: a player of this process steers it. */
    private static boolean isLocallyControlled(@Nullable Entity entity) {
        Player player = ESEntityRuntime.owningPlayer(entity);
        return player != null && player.isLocalPlayer();
    }
}

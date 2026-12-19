package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Where and whether one cue effect plays — Unreal's {@code FGameplayCueNotify_SpawnContext} with its placement and
 * spawn condition: what an FX entry and a sound entry both ask.
 *
 * @param body       the body it plays on — its tree's root; null on an entity that is no prefab
 * @param tree       the body's tree; null with it
 * @param bare       the entity it plays on when there is no body — a vanilla mob drawn as itself
 * @param parameters what the cue was told
 */
record CueSpawnContext(
        @Nullable ESObject body,
        @Nullable PrefabInstance tree,
        @Nullable Entity bare,
        GameplayCueParameters parameters) {

    /** For {@code target}'s body, or null when it is on no tree. */
    @Nullable
    static CueSpawnContext of(@Nullable ESObject target, GameplayCueParameters parameters) {
        ESObject body = target == null ? null : target.root();
        PrefabInstance tree = body == null ? null : body.tree();
        return tree == null ? null : new CueSpawnContext(body, tree, null, parameters);
    }

    /**
     * For an entity with no ability system: on the prefab it is drawn as ({@code ESEntityRuntime.bodyTree}) — asked at
     * each event, so a loop told before the prefab was built here plays its removal on it — else on the entity itself;
     * null for none.
     */
    @Nullable
    static CueSpawnContext of(@Nullable Entity target, GameplayCueParameters parameters) {
        if (target == null) {
            return null;
        }
        CueSpawnContext worn = of(GameplayCueManager.wornBody(target), parameters);
        return worn != null ? worn : new CueSpawnContext(null, null, target, parameters);
    }

    /**
     * What it plays on when it plays on the body — Unreal's {@code TargetComponent}, as {@code InitializeContext} picks
     * it: the attach component it was told, when that is of this body's tree, else the body itself. Unreal's
     * falls back to a character's mesh, which is smoothed where its capsule is not; a body here is not smoothed apart
     * from its tree. Null on an entity that carries no prefab.
     */
    @Nullable
    ESObject anchor() {
        ESObject attach = parameters.targetAttachComponent();
        return attach != null && tree != null && attach.tree() == tree ? attach : body;
    }

    /**
     * Where it plays when not on the body: at the hit, when the effect landed against something; otherwise at the
     * place the cue was given; otherwise null — on the body. Unreal's {@code FindSpawnTransform}.
     */
    @Nullable
    Vec3 place() {
        KeptHit hit = parameters.effectContext().hit();
        if (hit != null && hit.blocking()) {
            return hit.impactPoint();
        }
        if (parameters.hasLocation()) {
            var at = parameters.location();
            return new Vec3(at.x(), at.y(), at.z());
        }
        return null;
    }

    /** The surface's normal at {@link #place()} — zero when it has none. */
    Vector3f normal() {
        KeptHit hit = parameters.effectContext().hit();
        if (hit != null && hit.blocking()) {
            return hit.impactNormal();
        }
        var normal = parameters.normal();
        return new Vector3f((float) normal.x(), (float) normal.y(), (float) normal.z());
    }

    /** The entity it plays on: the body's host, or the bare entity; null for a tree that rides none. */
    @Nullable
    Entity entity() {
        return bare != null ? bare : tree == null ? null : tree.host();
    }

    /** Unreal's {@code FGameplayCueNotify_SpawnCondition::ShouldSpawn}. */
    boolean shouldSpawn(
            float chanceToPlay,
            CueParticle.LocallyControlledSource source,
            CueParticle.LocallyControlledPolicy policy) {
        if (policy != CueParticle.LocallyControlledPolicy.ALWAYS) {
            boolean local = isLocallyControlled(sourceOf(source));
            if (local != (policy == CueParticle.LocallyControlledPolicy.LOCAL_ONLY)) {
                return false;
            }
        }
        return chanceToPlay >= 1f || ThreadLocalRandom.current().nextFloat() < chanceToPlay;
    }

    @Nullable
    private Entity sourceOf(CueParticle.LocallyControlledSource source) {
        Entity host = entity();
        if (source == CueParticle.LocallyControlledSource.TARGET) {
            return host;
        }
        Level level = host == null ? null : host.level();
        return parameters.effectContext().instigator(level);
    }

    /** Unreal's {@code FindLocalPlayerController}: a player of this process steers it. */
    private static boolean isLocallyControlled(@Nullable Entity entity) {
        Player player = ESEntityRuntime.owningPlayer(entity);
        return player != null && player.isLocalPlayer();
    }
}

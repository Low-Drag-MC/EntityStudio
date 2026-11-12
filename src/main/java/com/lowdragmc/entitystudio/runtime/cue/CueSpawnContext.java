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
 * <b>Where and whether one cue effect plays</b> — Unreal's {@code FGameplayCueNotify_SpawnContext} with its placement
 * and spawn condition ({@code GameplayCueNotifyTypes.cpp:150-271}): what an FX entry and a sound entry both ask.
 *
 * @param body       the body it plays on — its tree's root
 * @param tree       the body's tree
 * @param parameters what the cue was told
 */
record CueSpawnContext(ESObject body, PrefabInstance tree, GameplayCueParameters parameters) {

    /** For {@code target}'s body, or null when it is on no tree. */
    @Nullable
    static CueSpawnContext of(@Nullable ESObject target, GameplayCueParameters parameters) {
        ESObject body = target == null ? null : target.root();
        PrefabInstance tree = body == null ? null : body.tree();
        return tree == null ? null : new CueSpawnContext(body, tree, parameters);
    }

    /**
     * What it plays on when it plays on the body — Unreal's {@code TargetComponent} ({@code :330-336}): the attach
     * component it was told, when that is of this body's tree, else the body itself. ⚠️ Unreal's falls back to a
     * character's mesh, which is smoothed where its capsule is not; a body here is not smoothed apart from its tree.
     */
    ESObject anchor() {
        ESObject attach = parameters.targetAttachComponent();
        return attach != null && attach.tree() == tree ? attach : body;
    }

    /**
     * Where it plays when not on the body: at the hit, when the effect landed against something; otherwise at the
     * place the cue was given; otherwise null — on the body. Unreal's {@code FindSpawnTransform} ({@code :225-271}).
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

    /** Unreal's {@code FGameplayCueNotify_SpawnCondition::ShouldSpawn} ({@code :150-205}). */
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
        Entity host = tree.host();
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

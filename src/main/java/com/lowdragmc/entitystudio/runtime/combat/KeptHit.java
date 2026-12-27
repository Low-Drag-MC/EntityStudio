package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A hit as something that outlives it keeps it — what an effect's context holds ({@code EffectContext.hit}), as
 * Unreal's {@code FGameplayEffectContext} holds its own copy of an {@code FHitResult}.
 *
 * <p>The numbers are kept; the bodies are not. Unreal's hit result points at its actor and component through weak
 * pointers, so a poison that lives a minute does not keep its attacker alive. A {@link Hit} holds the attacker, its
 * tree and both volumes outright, and a context that held one held all of them for as long as the effect lived — an
 * attacker who logged out stayed in memory, tree and all, under every effect he had landed. Entities are kept by id, as
 * the context's instigator already was, and volumes and trees by weak reference.
 *
 * <p>So {@link #result} and {@link #hit} are rebuilt when asked, with whatever is still there: an attacker that is gone
 * reads as null, as Unreal's {@code GetActor()} does. The part's name, bone and surface are kept as they were, so "it
 * hit the head" survives the head's volume being rebuilt.
 */
public final class KeptHit {

    private final int targetId;
    /** Who the hit is on: {@link #targetId}, or the owner of the vanilla part that was ({@link Body#ownerOf}). */
    private final int bodyId;

    private final WeakReference<ColliderComponent> volume;
    private final WeakReference<ColliderComponent> myVolume;
    private final String partName;
    private final String bone;
    private final GameplayTag surface;

    @Nullable
    private final BlockPos blockPos;

    @Nullable
    private final Direction face;

    private final String objectType;
    private final Vec3 location;
    private final Vec3 impactPoint;
    private final Vector3f normal;
    private final Vector3f impactNormal;
    private final float time;
    private final double distance;
    private final Vec3 traceStart;
    private final Vec3 traceEnd;
    private final boolean blocking;
    private final boolean startPenetrating;

    @Nullable
    private final Attack attack;

    /** The attack's half, when an attack of ours made the hit. */
    private record Attack(
            int attackerId,
            WeakReference<PrefabInstance> attackerTree,
            String name,
            int windowId,
            int montageInstanceId,
            AttackActions actions,
            boolean authority,
            int causerId,
            boolean vanilla,
            boolean hitsAllies,
            WeakReference<ColliderComponent> source,
            String sourceBone,
            float fraction,
            boolean firstHitOnTarget,
            boolean reported) {}

    private KeptHit(HitResult result, @Nullable Attack attack) {
        Entity entity = result.entity();
        this.targetId = entity == null ? 0 : entity.getId();
        this.bodyId = entity == null ? 0 : Body.ownerOf(entity).getId();
        this.volume = new WeakReference<>(result.volume());
        this.myVolume = new WeakReference<>(result.myVolume());
        this.partName = result.partName();
        this.bone = result.bone();
        this.surface = result.surface();
        this.blockPos = result.blockPos();
        this.face = result.face();
        this.objectType = result.objectType();
        this.location = result.location();
        this.impactPoint = result.impactPoint();
        this.normal = new Vector3f(result.normal());
        this.impactNormal = new Vector3f(result.impactNormal());
        this.time = result.time();
        this.distance = result.distance();
        this.traceStart = result.traceStart();
        this.traceEnd = result.traceEnd();
        this.blocking = result.blocking();
        this.startPenetrating = result.startPenetrating();
        this.attack = attack;
    }

    /** A trace's hit, kept. */
    public static KeptHit of(HitResult result) {
        return new KeptHit(result, null);
    }

    /** An attack's hit, kept — with which swing it was. */
    public static KeptHit of(Hit hit) {
        AttackInfo info = hit.attack();
        Entity attacker = info.attacker();
        Entity causer = info.causer();
        return new KeptHit(
                hit.result(),
                new Attack(
                        attacker == null ? 0 : attacker.getId(),
                        new WeakReference<>(info.attackerTree()),
                        info.name(),
                        info.windowId(),
                        info.montageInstanceId(),
                        info.actions(),
                        info.authority(),
                        causer == null ? 0 : causer.getId(),
                        info.vanilla(),
                        info.hitsAllies(),
                        new WeakReference<>(hit.source()),
                        hit.sourceBone(),
                        hit.fraction(),
                        hit.firstHitOnTarget(),
                        hit.reported()));
    }

    // ---- what was kept ----

    /** The network id of the body that was hit, or {@code 0} for a block. */
    public int targetId() {
        return targetId;
    }

    /** Whether {@code entity} is the body this hit — the owner of the vanilla part it hit, or that part. */
    public boolean isOn(@Nullable Entity entity) {
        return entity != null && targetId != 0 && (entity.getId() == targetId || entity.getId() == bodyId);
    }

    /** The part's name as it was — {@code Head} — or empty for a plain body or a block. */
    public String partName() {
        return partName;
    }

    public String bone() {
        return bone;
    }

    public GameplayTag surface() {
        return surface;
    }

    public Vec3 impactPoint() {
        return impactPoint;
    }

    public Vec3 location() {
        return location;
    }

    public Vec3 traceStart() {
        return traceStart;
    }

    public Vec3 traceEnd() {
        return traceEnd;
    }

    public Vector3f normal() {
        return new Vector3f(normal);
    }

    public Vector3f impactNormal() {
        return new Vector3f(impactNormal);
    }

    /** Unreal's {@code bBlockingHit}: it stopped against something, rather than only overlapping it. */
    public boolean blocking() {
        return blocking;
    }

    /** Whether an attack of ours made it, rather than a trace. */
    public boolean isAttack() {
        return attack != null;
    }

    /** The attack's name — a window's Name — or empty. */
    public String window() {
        return attack == null ? "" : attack.name();
    }

    // ---- rebuilt ----

    /**
     * The hit result again, with the body looked up in {@code level} and the volumes as they still are —
     * null where they are gone.
     */
    public HitResult result(@Nullable Level level) {
        Entity entity = level == null || targetId == 0 ? null : Body.byId(level, targetId);
        return new HitResult(
                entity,
                live(volume, entity),
                blockPos,
                face,
                objectType,
                location,
                impactPoint,
                new Vector3f(normal),
                new Vector3f(impactNormal),
                time,
                distance,
                traceStart,
                traceEnd,
                blocking,
                startPenetrating,
                live(myVolume, null));
    }

    /** The attack's hit again, or null for a trace's — see {@link #result}. */
    @Nullable
    public Hit hit(@Nullable Level level) {
        if (attack == null) {
            return null;
        }
        Entity attacker = level == null || attack.attackerId() == 0 ? null : Body.byId(level, attack.attackerId());
        Entity causer = level == null || attack.causerId() == 0 ? null : Body.byId(level, attack.causerId());
        PrefabInstance tree = attacker == null ? null : attack.attackerTree().get();
        AttackInfo info = new AttackInfo(
                attacker,
                tree,
                attack.name(),
                attack.windowId(),
                attack.montageInstanceId(),
                attack.actions(),
                attack.authority(),
                causer,
                attack.vanilla(),
                attack.hitsAllies());
        return new Hit(
                result(level),
                info,
                live(attack.source(), attacker),
                attack.sourceBone(),
                attack.fraction(),
                attack.firstHitOnTarget(),
                attack.reported());
    }

    /** A volume still carried by a body in the world, or null. */
    @Nullable
    private static ColliderComponent live(WeakReference<ColliderComponent> held, @Nullable Entity expectedHost) {
        ColliderComponent volume = held.get();
        if (volume == null) {
            return null;
        }
        Entity host = volume.host();
        if (host == null || host.isRemoved() || (expectedHost != null && host != expectedHost)) {
            return null;
        }
        return volume;
    }

    @Override
    public String toString() {
        return "KeptHit[" + (attack == null ? "trace" : attack.name()) + " on #" + targetId
                + (partName.isEmpty() ? "" : "/" + partName) + " at " + impactPoint + "]";
    }
}

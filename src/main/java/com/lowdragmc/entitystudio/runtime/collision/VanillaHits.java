package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * <b>Minecraft's own aiming, against our volumes</b> — the crosshair, an arrow, a snowball (doc 41 §9).
 *
 * <p>Every vanilla path that asks "what did this line hit" tests one box per entity. Two hooks make
 * it ask us too, asking as {@code es:vanilla_aim}:
 * <ul>
 *   <li>{@link #nearest} — the volume a ray meets, compared with vanilla's own answer
 *       ({@code ProjectileUtilMixin}); a volume sticking out of its body's box is found here too;</li>
 *   <li>{@link #aimsAtVolumes} — <b>precise first</b> (doc 41 §18 #5): an entity with a live volume
 *       answering the aim is not tested as a box at all, so an arrow through the gap between two
 *       legs misses, as against Unreal's per-bone bodies.</li>
 * </ul>
 *
 * <p>And it remembers <b>where</b> vanilla's blows land (doc 41 §8.5), so a vanilla damage names a part
 * too ({@code EsDamage.hitOf}): what a projectile's flight met ({@link #aimed}), and what a player's
 * look meets when their swing lands ({@link #onAttack}) — the server only checks a melee's distance, so
 * it is found again there.
 *
 * <p>⚠️ Narrow on purpose: {@code Level.getEntities(box)} is also how vanilla pushes, suffocates and
 * finds targets; answering it with volumes would make a wing push players around. Only the aiming
 * helper is hooked; area effects keep the body's box ({@code Expose To Vanilla AoE} is the opt-in).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaHits {

    private VanillaHits() {
    }

    /**
     * Where an entity's own aiming last met something: a projectile's flight, a player's swing.
     *
     * @param tick the level's game time it was met at — the damage follows in the same tick, and
     *             anything older is some other blow's
     */
    public record Aimed(@Nullable HitResult hit, long tick) {
        public static final Aimed NONE = new Aimed(null, Long.MIN_VALUE);
    }

    /**
     * The nearest volume a vanilla-style ray meets, or null — bodies are left to vanilla's own test.
     *
     * @param filter vanilla's predicate for this call, applied to the volume's <b>entity</b>, which is
     *               what vanilla would have been testing
     */
    @Nullable
    public static HitResult nearest(Entity shooter, Vec3 from, Vec3 to, Predicate<Entity> filter) {
        Level level = shooter.level();
        if (CollisionWorld.existing(level) == null) {
            return null;   // nothing has ever placed a volume here
        }
        for (HitResult hit : Collision.trace(level, from, to).byChannel(CollisionChannels.VANILLA_AIM_ID)
                .ignore(shooter).bodies(false).world(false).filter(filter).multi()) {
            // the first thing met, blocking or not: an arrow through a cape into a shield met the cape
            if (hit.entity() != null) {
                return hit;
            }
        }
        return null;
    }

    /**
     * Where vanilla's own box test met {@code entity}: the box grown by the caller's inflation, clipped
     * by the segment — a body hit, as the query layer would have reported it. The segment starting
     * inside the box meets it where it starts.
     */
    public static HitResult bodyHit(Entity entity, Vec3 from, Vec3 to, double inflation) {
        AABB box = entity.getBoundingBox().inflate(inflation);
        Vec3 at = box.contains(from) ? from : box.clip(from, to).orElse(from);
        double length = from.distanceTo(to);
        Vector3f normal = faceOf(box, at, from);
        return new HitResult(entity, null, null, null, CollisionChannels.BODY_ID, at, at, normal,
                length < 1.0E-9 ? 0f : (float) Math.min(1.0, from.distanceTo(at) / length), from.distanceTo(at),
                from, to, true, box.contains(from), null);
    }

    /** The outward normal of the box face {@code at} lies on; back towards {@code from} when on none. */
    private static Vector3f faceOf(AABB box, Vec3 at, Vec3 from) {
        final double eps = 1.0E-6;
        if (Math.abs(at.x - box.minX) < eps) {
            return new Vector3f(-1f, 0f, 0f);
        }
        if (Math.abs(at.x - box.maxX) < eps) {
            return new Vector3f(1f, 0f, 0f);
        }
        if (Math.abs(at.y - box.minY) < eps) {
            return new Vector3f(0f, -1f, 0f);
        }
        if (Math.abs(at.y - box.maxY) < eps) {
            return new Vector3f(0f, 1f, 0f);
        }
        if (Math.abs(at.z - box.minZ) < eps) {
            return new Vector3f(0f, 0f, -1f);
        }
        if (Math.abs(at.z - box.maxZ) < eps) {
            return new Vector3f(0f, 0f, 1f);
        }
        Vector3f back = new Vector3f((float) (from.x - at.x), (float) (from.y - at.y), (float) (from.z - at.z));
        return back.lengthSquared() > 1.0E-12f ? back.normalize() : back.set(0f, 1f, 0f);
    }

    /**
     * Remembers where {@code aimer}'s own aiming met something this tick — null forgets. What
     * {@link #aimedHit} reads back when the damage arrives.
     */
    public static void aimed(Entity aimer, @Nullable HitResult hit) {
        if (hit != null) {
            aimer.setData(ESAttachments.AIMED, new Aimed(hit, aimer.level().getGameTime()));
        } else if (aimer.hasData(ESAttachments.AIMED)) {
            aimer.removeData(ESAttachments.AIMED);
        }
    }

    /**
     * Where {@code aimer} — the damage's direct entity: an arrow, a player — met {@code victim} this
     * tick, or null. Another victim, or another tick, is another blow's.
     */
    @Nullable
    public static HitResult aimedHit(@Nullable Entity aimer, @Nullable Entity victim) {
        if (aimer == null || victim == null || !aimer.hasData(ESAttachments.AIMED)) {
            return null;
        }
        Aimed aimed = aimer.getData(ESAttachments.AIMED);
        HitResult hit = aimed.hit();
        return hit != null && hit.entity() == victim && aimed.tick() == aimer.level().getGameTime() ? hit : null;
    }

    /**
     * <b>A player's swing lands: which part of the target did it meet?</b> The client picked the target
     * and sent only its id; the server checks the distance and nothing else (doc 41 §2.2). So the
     * player's look is cast again here, on the server, against that one target — precise first, its
     * volumes if it has live ones, else its box.
     *
     * <p>⚠️ Reach plus the padding the server's own reach check allows, so a swing the server accepted
     * finds its target. A look the server has slightly behind the client's can still miss it; the
     * damage then names no part, which is the honest answer.
     */
    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        Entity target = event.getTarget();
        if (player.level().isClientSide() || target == null) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 reach = eye.add(player.getViewVector(1f).scale(player.entityInteractionRange() + 1.0));
        HitResult met = null;
        for (HitResult hit : Collision.trace(player.level(), eye, reach).byChannel(CollisionChannels.VANILLA_AIM_ID)
                .ignore(player).world(false).filter(e -> e == target).multi()) {
            if (hit.entity() == target) {
                met = hit;
                break;
            }
        }
        aimed(player, met);
    }

    /** Whether vanilla's box test should skip this entity, because its volumes answer the aim instead. */
    public static boolean aimsAtVolumes(Entity entity) {
        return Body.answersByVolumes(entity, CollisionChannels.VANILLA_AIM_ID, ~0L);
    }

    /**
     * Whether any of this entity's aimable volumes is within the player's reach — the server's side of
     * a melee hit, which checks distance against the entity's own box and would refuse a click on a
     * wing five blocks from the body. A box per volume, never one around all of them.
     */
    public static boolean anyColliderWithinReach(Player player, Entity target, double padding) {
        ESEntityRuntime runtime = ESEntityRuntime.of(target);
        if (runtime == null) {
            return false;
        }
        List<ColliderComponent> colliders = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
        }
        for (ColliderComponent collider : colliders) {
            if (!collider.isActive() || !collider.isInWorld()
                    || collider.responseTo(CollisionChannels.VANILLA_AIM_ID) == ChannelResponse.IGNORE) {
                continue;
            }
            Vec3 at = collider.worldPositionAbsolute();
            double r = collider.shape().boundingRadius() * collider.worldScale();
            AABB box = new AABB(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
            if (player.canInteractWithEntity(box, padding)) {
                return true;
            }
        }
        return false;
    }
}

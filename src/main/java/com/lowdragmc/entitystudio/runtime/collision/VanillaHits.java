package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.mixin.LivingEntityInvoker;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.UnlivingTarget;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Minecraft's own aiming, against our volumes — the crosshair, an arrow, a snowball (doc 41 §9).
 *
 * <p>Every vanilla path that asks "what did this line hit" tests one box per entity. Two hooks make it ask us too,
 * asking as {@code es:vanilla_aim}:
 * <ul>
 *   <li>{@link #nearest} — the volume a ray meets, compared with vanilla's own answer ({@code ProjectileUtilMixin}); a
 *       volume sticking out of its body's box is found here too;</li>
 *   <li>{@link #aimsAtVolumes} — precise first (doc 41 §18 #5): an entity with a live volume answering the aim is not
 *       tested as a box at all, so an arrow through the gap between two legs misses, as against Unreal's per-bone
 *       bodies.</li>
 * </ul>
 *
 * <p>It also tells of vanilla's blows as hits (doc 41 §6.3) and remembers where they landed (§8.5), so the defender
 * hears {@code On Take Hit} with the part and a vanilla damage names it too ({@code EsDamage.hitOf}): what a
 * projectile's flight met ({@link #aimed}, told on impact — {@link #onProjectileImpact}), and what a player's look
 * meets when their swing lands ({@link #onAttack}) — the server only checks a melee's distance, so it is found again
 * there. A mob's own blow is a hit too, on the box ({@link #onBlowLands}).
 *
 * <p>Narrow on purpose: {@code Level.getEntities(box)} is also how vanilla pushes, suffocates and finds targets;
 * answering it with volumes would make a wing push players around. Only the aiming helper is hooked; area effects keep
 * the body's box ({@code Expose To Vanilla AoE} is the opt-in).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaHits {

    private VanillaHits() {}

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
     * @param filter vanilla's predicate for this call, applied to the volume's entity, which is
     *               what vanilla would have been testing
     * @param thrown the thrown overload's rules rather than the crosshair's: see the two notes below
     */
    @Nullable
    public static HitResult nearest(Entity shooter, Vec3 from, Vec3 to, Predicate<Entity> filter, boolean thrown) {
        Level level = shooter.level();
        if (CollisionWorld.existing(level) == null) {
            return null; // nothing has ever placed a volume here
        }
        TraceQuery query = Collision.trace(level, from, to)
                .byChannel(CollisionChannels.VANILLA_AIM_ID)
                .ignore(shooter)
                .bodies(false)
                .world(false)
                .filter(filter);
        if (thrown) {
            // a thrown thing never meets what it starts inside — vanilla's thrown overload of
            // ProjectileUtil.getEntityHitResult only clips: a mob firing from a socket inside its own hurt box shot
            // itself, and a snowball the client keeps moving struck again from inside the volume it had just hit
            query.ignoreWhatItStartsIn();
        } else {
            // the rider's own mount is looked past, as vanilla's crosshair overload of getEntityHitResult does
            Entity ridden = shooter.getRootVehicle();
            query.filter(entity -> entity.canRiderInteract() || entity.getRootVehicle() != ridden);
        }
        for (HitResult hit : query.multi()) {
            // the crosshair met a buildable collider as a block's face (doc 83), not its entity. A thrown thing strikes
            // the entity here: vanilla's own projectiles met the face first and drop this
            // (BuildableSurfaces.metAsFace),
            // and another mod's, which looks for blocks by itself, still has something to hit
            if (!thrown && hit.volume() != null && BuildableSurfaces.isSurface(hit.volume())) {
                return null;
            }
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
        // a segment that misses the box (a look the server has a tick behind) meets it nearest the start
        Vec3 at = box.contains(from)
                ? from
                : box.clip(from, to)
                        .orElseGet(() -> new Vec3(
                                Math.max(box.minX, Math.min(box.maxX, from.x)),
                                Math.max(box.minY, Math.min(box.maxY, from.y)),
                                Math.max(box.minZ, Math.min(box.maxZ, from.z))));
        double length = from.distanceTo(to);
        Vector3f normal = faceOf(box, at, from, to);
        return new HitResult(
                entity,
                null,
                null,
                null,
                CollisionChannels.BODY_ID,
                at,
                at,
                normal,
                length < 1.0E-9 ? 0f : (float) Math.min(1.0, from.distanceTo(at) / length),
                from.distanceTo(at),
                from,
                to,
                true,
                box.contains(from),
                null);
    }

    /**
     * The outward normal of the box face {@code at} lies on — on an edge, the one the segment ran into
     * hardest ({@link Narrowphase#opposingFace}); back towards {@code from} when on none.
     */
    private static Vector3f faceOf(AABB box, Vec3 at, Vec3 from, Vec3 to) {
        Vector3f face = Narrowphase.opposingFace(
                Narrowphase.facesAt(box, at.x, at.y, at.z), to.x - from.x, to.y - from.y, to.z - from.z);
        if (face.lengthSquared() > 1.0E-12f) {
            return face;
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
        if (hit == null || aimed.tick() != aimer.level().getGameTime()) {
            return null;
        }
        // a part's damage arrives at the entity it belongs to: an arrow in a dragon's head hurts the dragon
        Entity struck = hit.entity();
        return struck == victim || struck instanceof PartEntity<?> part && part.getParent() == victim ? hit : null;
    }

    /**
     * A player's swing lands: which part of the target did it meet? The client picked the target and sent only its
     * id; the server checks the distance and nothing else (doc 41 §2.2). So the player's look is cast again here
     * against that one target — precise first, its volumes if it has live ones, else its box — and the swing is a hit
     * on both sides (doc 41 §6.3): the defender hears {@code On Take Hit}, a vanilla one, with the part.
     *
     * <p>Reach plus the padding the server's own reach check allows, so a swing the server accepted finds its target.
     * A look the server has slightly behind the client's can still miss it; the hit then lands on the box and the
     * damage names no part, which is the honest answer.
     *
     * <p>Last, so a mod that cancels the swing has done so before anybody is told it landed.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        Entity target = event.getTarget();
        // an effect's gate is not a swing: the effect's hit is told by the effect
        if (target == null || event instanceof UnlivingTarget.EffectAttack) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 reach = eye.add(player.getViewVector(1f).scale(player.entityInteractionRange() + 1.0));
        HitResult met = null;
        for (HitResult hit : Collision.trace(player.level(), eye, reach)
                .byChannel(CollisionChannels.VANILLA_AIM_ID)
                .ignore(player)
                .world(false)
                .filter(e -> e == target)
                .multi()) {
            if (hit.entity() == target) {
                met = hit;
                break;
            }
        }
        if (!player.level().isClientSide()) {
            aimed(player, met);
        }
        dispatch(met != null ? met : bodyHit(target, eye, reach, 0.0), player, player);
    }

    /**
     * A vanilla projectile struck somebody — an arrow, a snowball, a trident: a hit, on both sides (doc 41 §6.3),
     * where its flight met the target this tick ({@link #aimed}) — a volume, or the box. Last, so a mod that cancels
     * the impact has done so before anybody is told of it.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult struck)) {
            return;
        }
        Projectile projectile = event.getProjectile();
        Entity target = struck.getEntity();
        HitResult met = aimedHit(projectile, target);
        if (met == null) {
            // a projectile that finds its targets some other way than the helper we refine
            Vec3 at = projectile.position();
            met = bodyHit(target, at, at.add(projectile.getDeltaMovement()), 0.0);
        }
        Entity owner = projectile.getOwner();
        dispatch(met, owner != null ? owner : projectile, projectile);
    }

    /**
     * A mob's own blow lands ({@link VanillaActions#strikerOf}) — a melee, a slime's touch, a guardian's beam: a hit,
     * on the server alone, the only side that learns of it. On the victim's box, seen from the striker's eyes, naming
     * no part, as its damage names none ({@code EsDamage.hitOf}). Not a player's: their swing is told as it lands
     * ({@link #onAttack}).
     *
     * <p>Last, as a swing and an impact are: the damage is the blow, so one refused — a disarmed striker, an invulnerable
     * victim, a teammate, a body a sequence holds, On Damage Incoming's Cancel, another mod — is none. Nor is one inside
     * the victim's hurt cooldown no stronger than the blow before it, which Minecraft drops.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlowLands(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        LivingEntity striker = VanillaActions.strikerOf(source);
        if (striker == null
                || striker == victim
                || striker instanceof Player
                || victim.level().isClientSide()
                || victim.invulnerableTime > 10
                        && !source.is(DamageTypeTags.BYPASSES_COOLDOWN)
                        && event.getAmount() <= ((LivingEntityInvoker) victim).entitystudio$lastHurt()) {
            return;
        }
        dispatch(
                bodyHit(
                        victim,
                        striker.getEyePosition(),
                        victim.getBoundingBox().getCenter(),
                        0.0),
                striker,
                striker);
    }

    /**
     * Not on a teammate the blow may not hurt (doc 52 §4.19.21): its damage is refused at the door
     * ({@code TeamDamageGate}), and a hit told first would play its hit reactions for a blow that did nothing — the
     * same leaving-out an attack of ours does in its sweep ({@code AttackExclusion}).
     */
    private static void dispatch(HitResult met, Entity attacker, Entity causer) {
        if (!Teams.canCauseDamage(attacker, met.entity())) {
            return;
        }
        HitEvents.dispatch(new Hit(met, AttackInfo.vanilla(attacker, causer), null, "", met.time(), true));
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
        // vanilla's own measure (Player.canInteractWithEntity): from the eyes to the nearest point, within
        // reach plus the padding — to the volume's own shape, where a box around its bounding sphere let a
        // long thin capsule be struck two blocks to its side
        Vec3 eye = player.getEyePosition();
        double reach = player.entityInteractionRange() + padding;
        EsShape shape = new EsShape();
        for (ColliderComponent collider : colliders) {
            if (!collider.isActive()
                    || !collider.isInWorld()
                    || collider.responseTo(CollisionChannels.VANILLA_AIM_ID) == ChannelResponse.IGNORE) {
                continue;
            }
            Vec3 at = collider.worldPositionAbsolute();
            if (Narrowphase.pointDistanceSqr(
                            collider.worldShape(shape), collider.worldRotation(), at.x, at.y, at.z, eye.x, eye.y, eye.z)
                    < reach * reach) {
                return true;
            }
        }
        return false;
    }
}

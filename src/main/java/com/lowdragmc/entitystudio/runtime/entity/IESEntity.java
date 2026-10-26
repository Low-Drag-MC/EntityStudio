package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.List;

/**
 * <b>The way into EntityStudio for any Minecraft entity.</b>
 *
 * <p>An entity that implements this can carry EntityStudio prefabs — one, several, or none — and
 * the components on those prefabs are what give it an animation graph, a presentation and a mover.
 * Every {@code Entity} implements it, via mixin, so the answer to "can this thing wear our content"
 * is always yes: a pig, a boat, an armour stand, the player.
 *
 * <p><b>This is an enhancement framework, not a replacement one.</b> A mount can be purely additive
 * (a pair of wings on an otherwise untouched pig), it can modify what the host does, or it can
 * replace the host's own rendering — and which of those is a per-mount decision, not a property of
 * this interface (see {@link ESMountFlags}). Nothing here obliges an entity to give anything up.
 *
 * <p><b>Both sides have both halves.</b> The declaration (which prefabs) is a replicated data
 * attachment; the instantiated tree ({@link #esInstance}) is built from it wherever the entity
 * ticks. That is doc 17 §3': the tree is entity data, and a component's replicated state cannot be
 * addressed if the two sides disagree about what is in it. What differs is the library behind
 * {@code PrefabInstance.forEntity} — the server's loads no client-only kind
 * ({@code ESAssets.forServer}) — and what each side then does with a component.
 */
public interface IESEntity {

    /** The entity this is. Implementations are entities; the cast is the whole implementation. */
    default Entity esSelf() {
        return (Entity) this;
    }

    /**
     * What this entity is carrying. Empty for the overwhelming majority of entities.
     *
     * <p><b>Never {@code getData} on a read path.</b> {@code AttachmentHolder.getData} is a write:
     * on a miss it allocates the holder's attachment map, stores the default value in it, and calls
     * {@code syncData} — which broadcasts a payload to everyone tracking the entity and, worse,
     * leaves the type present in that entity's map forever, so an empty list then rides in every
     * future pairing bundle sent to every player who ever starts tracking it. Since this is read for
     * every entity in the world on every tick, that turned "carry nothing, cost nothing" into "every
     * cow in the world permanently gains an attachment and a packet".
     */
    default List<ESMount> esMounts() {
        ESMounts mounts = esSelf().getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts == null ? List.of() : mounts.view();
    }

    @Nullable
    default ESMount esMount(String id) {
        ESMounts mounts = esSelf().getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts == null ? null : mounts.find(id);
    }

    /**
     * Adds a mount, or replaces the one with the same id.
     *
     * <p>Server-side: writing the attachment is what replicates it. Calling this on the client
     * changes only that client, and the next update from the server overwrites it.
     */
    default void addESMount(ESMount mount) {
        Entity self = esSelf();
        self.setData(ESAttachments.MOUNTS, current(self).with(mount));
    }

    /** @return false when nothing had that id, in which case no sync was provoked either */
    default boolean removeESMount(String id) {
        Entity self = esSelf();
        ESMounts current = current(self);
        ESMounts next = current.without(id);
        if (next == current) {
            return false;
        }
        self.setData(ESAttachments.MOUNTS, next);
        return true;
    }

    /**
     * The live object tree for one mount, or null while it has not been built.
     *
     * <p>Null is ordinary, not an error: the tree is built from a prefab, and a side that does not
     * have that prefab installed never gets one. It is also null for a moment after the mount
     * arrives — the tick that follows is what builds it.
     */
    @Nullable
    default PrefabInstance esInstance(String id) {
        return ESEntityRuntime.instance(esSelf(), id);
    }

    /**
     * The mover describing this entity's movement, or null when nothing attached to it has one.
     *
     * <p><b>It comes from an attached prefab, and there is no other way for an entity to have one.</b>
     * A movement component is a component: something put it on a prefab and something attached that
     * prefab here. No entity class holds a mover in a field — {@code StudioEntity} used to, which
     * made "can this move" a question about which class you spawned rather than about what you
     * attached, and left every other entity in the game permanently unable to.
     *
     * <p>Null is an ordinary answer, not a degraded one: a vanilla mob wearing a decorative prefab is
     * moved by its own AI and has nothing here to report.
     *
     * <p><b>Not overridable.</b> The chain used to be "ask the entity, and if it says nothing ask
     * somewhere else", and every fallback in it was a place the answer could quietly come from
     * something other than what the author attached.
     */
    @Nullable
    default MovementView esMovement() {
        return ESEntityRuntime.mover(esSelf());
    }

    /**
     * <b>Which way this body is pointing — not where it is looking.</b>
     *
     * <p>The question with four different answers depending on what the entity is, given once:
     * a mover's if it has one, {@code yBodyRot} for a living entity, a projectile's own two
     * conventions read back ({@link #projectileYaw}) — an eye of ender's among them — and {@code yRot}
     * for anything else, which is the only angle those carry (a minecart's a quarter turn round). Callers that had to work that out themselves got it wrong in the
     * obvious direction — {@code getYRot()} reads perfectly and is the <i>look</i> direction, so the
     * mount on a mob's back swung a quarter turn every time the mob glanced sideways.
     *
     * <p>A <b>driving</b> mover comes first because it is the one that is <i>replicated</i>. Vanilla
     * broadcasts no body angle at all: every client re-derives {@code yBodyRot} locally from the
     * direction it has watched the entity travel, which is a good guess for a cow and exactly the
     * wrong answer for a body deliberately facing somewhere other than its travel direction. A driven
     * entity's {@code yBodyRot} does agree with this — the mover writes it there every tick, and
     * {@code LivingEntityMixin} stops vanilla writing over it — so the two are consistent; this is
     * simply the one that is true first.
     *
     * <p>⚠️⚠️⚠️ <b>Driving, and that word is the whole of it.</b> A mover on a mount without
     * {@code CONTROL} is <i>observing</i>: {@code applyOrientation} returns without writing, and
     * nothing ever writes the host's facing back into its {@code state.yaw} either — it is seeded once
     * when the prefab is attached and from then on it is whatever our own solver makes of it, which
     * follows the direction of <b>travel</b>. Asking that mover which way the body faces therefore
     * answered with the travel direction while the player's body faced the mouse, so anything worn
     * additively swam against the body it was worn on: it did not turn when the player turned on the
     * spot, and it turned when they strafed. Reported as <i>"一点都不贴身会有闪烁瞬移感"</i>. When
     * nothing is driving, the host <b>is</b> the authority on its own facing.
     */
    default float esBodyYaw() {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.yaw();
        }
        return hostBodyYaw(esSelf());
    }

    /**
     * Which way {@code entity} itself says its body points, a mover left out: {@code yBodyRot}, a projectile's yaw read
     * back, a minecart's turned round — what a mover lent to it is seeded with ({@code EntityMovementTarget.bodyYaw}),
     * so that a borrowed mover on an arrow flying east does not start out facing west.
     */
    static float hostBodyYaw(Entity entity) {
        if (entity instanceof LivingEntity living) {
            return living.yBodyRot;
        }
        return hostLookYaw(entity);
    }

    /**
     * Where {@code entity} looks, as a body's yaw: a living entity's {@code yRot} as it is, a projectile's and a minecart's
     * read back as {@link #hostBodyYaw} reads them — what a mover lent to it reads the look from
     * ({@code EntityMovementTarget.yaw}).
     */
    static float hostLookYaw(Entity entity) {
        if (entity instanceof LivingEntity) {
            return entity.getYRot();
        }
        return fliesNoseFirst(entity) ? projectileYaw(entity, entity.getYRot()) : otherYaw(entity, entity.getYRot());
    }

    /** Its pitch the same way: a projectile's nose up read as a body's nose down, anything else's as it is. */
    static float hostLookPitch(Entity entity) {
        return fliesNoseFirst(entity) ? projectilePitch(entity, entity.getXRot()) : entity.getXRot();
    }

    /**
     * {@code yaw}, a body's, as {@code entity}'s own {@code yRot} holds it — {@link #hostLookYaw} undone, so what a mover
     * lent to a minecart or an arrow writes back is what vanilla draws it by, not a quarter or a half turn off.
     */
    static float hostYRot(Entity entity, float yaw) {
        if (entity instanceof LivingEntity) {
            return yaw;
        }
        if (fliesNoseFirst(entity)) {
            return projectileYaw(entity, yaw);   // its own inverse: a mirror, or a half turn
        }
        return entity instanceof net.minecraft.world.entity.vehicle.AbstractMinecart ? yaw + 90f : yaw;
    }

    /** {@code pitch}, a body's, as {@code entity}'s own {@code xRot} holds it — {@link #hostLookPitch} undone. */
    static float hostXRot(Entity entity, float pitch) {
        return fliesNoseFirst(entity) ? projectilePitch(entity, pitch) : pitch;
    }

    /**
     * The mover that is allowed to <b>write</b> to this entity, or null — see {@link #esBodyYaw}.
     *
     * <p>Not {@link #esMovement}, which answers "is there a mover here at all" and is what a script
     * reading speed or a debug view wants. The difference only matters for the questions whose answer
     * the host also holds, which is why it is two methods rather than one with a flag.
     */
    @Nullable
    default MovementView esDrivingMovement() {
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(esSelf());
    }

    /**
     * This body's full orientation, including the roll no Minecraft entity can hold.
     *
     * <p>Level unless a <b>driving</b> mover says otherwise, because two of the three angles have
     * nowhere else to come from — see {@code MovementView.roll()} — and because only a mover that
     * writes to this body is describing it rather than guessing: see {@link #esBodyYaw}, whose rule
     * this follows exactly. The one exception is a vanilla projectile, which flies nose first and
     * keeps the pitch it carries ({@link #projectileYaw}).
     *
     * <p>⚠️ So a prefab attached <b>without</b> {@code CONTROL} no longer contributes pitch or roll: a
     * banking decoration on a body nothing is driving draws level. That is the honest answer — an
     * observer's angles are its own simulation's, not the host's — and it is the one thing this change
     * takes away rather than fixes.
     *
     * @param partialTicks where between the last tick and this one to draw. Pass 1 to ask about
     *                     <i>now</i> rather than about a frame
     */
    default Quaternionf esOrientation(float partialTicks, Quaternionf dest) {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.renderOrientation(partialTicks, dest);
        }
        return esLocalOrientation(partialTicks, dest);
    }

    /**
     * {@link #esOrientation} without the frame the body stands in (doc 43): the orientation as its
     * own up sees it, which is the whole of it for anything nothing has turned. What a renderer
     * already turned into {@link #esGravityFrame} draws with — {@code EntityRenderDispatcherMixin}
     * turns the whole entity, vanilla model and our meshes alike.
     */
    default Quaternionf esLocalOrientation(float partialTicks, Quaternionf dest) {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.renderLocalOrientation(partialTicks, dest);
        }
        Entity self = esSelf();
        if (self instanceof LivingEntity living) {
            return Orientation.toQuaternion(Mth.rotLerp(partialTicks, living.yBodyRotO, living.yBodyRot), 0f, 0f,
                    dest);
        }
        float yaw = Mth.rotLerp(partialTicks, self.yRotO, self.getYRot());
        if (fliesNoseFirst(self)) {
            // the one non-living kind whose pitch is its own: it flies nose first
            float pitch = Mth.rotLerp(partialTicks, self.xRotO, self.getXRot());
            return Orientation.toQuaternion(projectileYaw(self, yaw), projectilePitch(self, pitch), 0f, dest);
        }
        return Orientation.toQuaternion(otherYaw(self, yaw), 0f, 0f, dest);
    }

    /**
     * What flies nose first and turns as it flies: a vanilla projectile, and an eye of ender — which is none, and turns
     * as an arrow does ({@code EyeOfEnder.java:97-98, 112-113}).
     */
    private static boolean fliesNoseFirst(Entity entity) {
        return entity instanceof Projectile || entity instanceof net.minecraft.world.entity.projectile.EyeOfEnder;
    }

    /**
     * The yaw of anything else, as a body's: its {@code yRot}, which is a body's for most — a boat, a frame — and a
     * minecart's measured from east toward south ({@code atan2(z, x)}, {@code AbstractMinecart.java:298}), a quarter turn
     * from a body's; which end is its front a minecart decides by which way it rolls (the half turn at :300, :306). Its
     * tilt on a slope is the renderer's alone, so it draws level here.
     */
    private static float otherYaw(Entity entity, float yRot) {
        return entity instanceof net.minecraft.world.entity.vehicle.AbstractMinecart ? yRot - 90f : yRot;
    }

    /**
     * A vanilla projectile's {@code yRot} as a body's yaw. Vanilla turns its projectiles its own two ways, neither a
     * living entity's: an arrow, a snowball, a trident, a rocket face yaw {@code atan2(x, z)} — the mirror of a body's
     * — and pitch {@code atan2(y, across)}, nose up (Projectile.updateRotation); a fireball, a wither skull and a
     * shulker's bullet yaw {@code atan2(z, x) + 90} and pitch {@code atan2(across, y) - 90}
     * (ProjectileUtil.rotateTowardsMovement). Read as a body's, an arrow flying east faced west.
     */
    private static float projectileYaw(Entity projectile, float yRot) {
        return turnsTowardsMovement(projectile) ? yRot - 180f : -yRot;
    }

    /** A vanilla projectile's {@code xRot} as a body's pitch, nose down — see {@link #projectileYaw}. */
    private static float projectilePitch(Entity projectile, float xRot) {
        return turnsTowardsMovement(projectile) ? xRot : -xRot;
    }

    private static boolean turnsTowardsMovement(Entity projectile) {
        return projectile instanceof AbstractHurtingProjectile || projectile instanceof ShulkerBullet;
    }

    /**
     * <b>The frame this body is drawn in</b> — {@code MovementView.renderGravityFrame} of the mover
     * that turned it, or the identity. Cheap for every body nothing has turned: see
     * {@link #esBodyFrame}.
     */
    default Quaternionf esGravityFrame(float partialTicks, Quaternionf dest) {
        MovementView frame = esBodyFrame();
        return frame == null ? dest.identity() : frame.renderGravityFrame(partialTicks, dest);
    }

    /**
     * <b>The mover this body stands in a frame of, when that frame is not the world's</b> (doc 43)
     * — null for every body standing the world's way up, which is every body but the ones
     * something turned. Kept on the entity rather than looked up, because the vanilla code that
     * has to ask — where are its eyes, which way is it looking, how is it drawn — asks for every
     * entity, many times a tick, and the answer is nearly always no.
     *
     * <p>Written by the mover that writes this body's angles, and only by it
     * ({@code MovementComponent.publishFrame}); it stays set until the drawing has come back
     * upright, which is after the simulation has — ask {@link MovementView#upDirection} for the
     * simulation's answer.
     *
     * <p>A default only so that {@code StudioEntity} compiles: {@code EntityMixin} keeps the field on
     * every entity and overrides both of these.
     */
    @Nullable
    default MovementView esBodyFrame() {
        return null;
    }

    /** See {@link #esBodyFrame}. */
    default void esSetBodyFrame(@Nullable MovementView frame) {
    }

    /**
     * <b>This body's up, when something has turned it off the world's</b> — else null. The first
     * question for the vanilla code that measures from a body's feet or its eyes the world's way up
     * (doc 43), answered with a field read for every body nothing turned.
     */
    @Nullable
    default org.joml.Vector3f esTurnedUp() {
        MovementView frame = esBodyFrame();
        if (frame == null) {
            return null;
        }
        org.joml.Vector3f up = frame.upDirection(new org.joml.Vector3f());
        return com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up) ? null : up;
    }

    /**
     * True when this entity carries anything at all — the cheap check before doing any work.
     *
     * <p>Genuinely cheap, and it has to be: this runs for every entity in the world every tick.
     * See {@link #esMounts()} for why it must not be {@code getData}.
     */
    default boolean hasESContent() {
        ESMounts mounts = esSelf().getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts != null && !mounts.isEmpty();
    }

    /** The current set without materialising an attachment on an entity that has none. */
    private static ESMounts current(Entity entity) {
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts == null ? ESMounts.EMPTY : mounts;
    }

    /** Convenience for the common "is this entity one of ours" test at a call site with an Entity. */
    static IESEntity of(Entity entity) {
        return (IESEntity) entity;
    }
}

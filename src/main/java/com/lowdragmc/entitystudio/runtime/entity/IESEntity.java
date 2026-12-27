package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.movement.VanillaLayeredMoves;
import com.lowdragmc.entitystudio.runtime.movement.VanillaMoveWindows;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The way into EntityStudio for any Minecraft entity. Every {@code Entity} implements it via mixin, so any entity (a
 * pig, a boat, an armour stand, the player) can carry prefabs — none, one or several — whose components give it an
 * animation graph, a presentation and a mover.
 *
 * <p>An enhancement framework, not a replacement one: a mount can be purely additive (wings on an untouched pig),
 * modify what the host does, or replace its rendering, and which is a per-mount decision ({@link ESMountFlags}).
 * Nothing here obliges an entity to give anything up.
 *
 * <p>Both sides have both halves. The declaration (which prefabs) is a replicated data attachment; the tree
 * ({@link #esInstance}) is built from it wherever the entity ticks (doc 17 §3'), because a component's replicated state
 * cannot be addressed if the two sides disagree about what is in it. What differs is the library behind
 * {@code PrefabInstance.forEntity} (the server's loads no client-only kind, {@code ESAssets.forServer}) and what each
 * side does with a component.
 */
public interface IESEntity {

    /** The entity this is. Implementations are entities; the cast is the whole implementation. */
    default Entity esSelf() {
        return (Entity) this;
    }

    /**
     * What this entity is carrying; empty for nearly every entity.
     *
     * <p>Never {@code getData} on a read path: {@code AttachmentHolder.getData} writes on a miss. It stores the default
     * and calls {@code syncData}, broadcasting to everyone tracking the entity and leaving the type in its map for ever,
     * so the empty list rides in every later pairing bundle. Read for every entity every tick, that gives every cow in
     * the world an attachment and a packet.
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
     * Adds a mount, or replaces the one with the same id. Server side: writing the attachment replicates it. On a client
     * it changes only that client until the server's next update overwrites it.
     */
    default void addESMount(ESMount mount) {
        Entity self = esSelf();
        ESMounts current = ESMounts.of(self);
        ESMount worn = current.find(mount.id());
        // the same prefab worn again keeps its tree and its overrides, taking only the new flags
        if (worn != null
                && worn.prefab().equals(mount.prefab())
                && mount.overrides().isEmpty()) {
            mount = mount.withOverrides(worn.overrides());
        }
        MountStates.remounted(self, mount.id(), worn, mount);
        self.setData(ESAttachments.MOUNTS, current.with(mount));
        ESLevelRuntime.arrived(self);
    }

    /** The mount with {@code mount}'s id changed where it stands among the others ({@link ESMounts#updated}). */
    default void updateESMount(ESMount mount) {
        Entity self = esSelf();
        MountStates.remounted(self, mount.id(), ESMounts.of(self).find(mount.id()), mount);
        self.setData(ESAttachments.MOUNTS, ESMounts.of(self).updated(mount));
    }

    /** @return false when nothing had that id, in which case no sync was provoked either */
    default boolean removeESMount(String id) {
        Entity self = esSelf();
        ESMounts current = ESMounts.of(self);
        ESMounts next = current.without(id);
        if (next == current) {
            return false;
        }
        MountStates.remounted(self, id, current.find(id), null);
        self.setData(ESAttachments.MOUNTS, next);
        return true;
    }

    /**
     * The live object tree for one mount, or null while it has not been built. Null is ordinary: a side without the
     * prefab never builds one, and the tick after the mount arrives is what builds it.
     */
    @Nullable
    default PrefabInstance esInstance(String id) {
        return ESEntityRuntime.instance(esSelf(), id);
    }

    /**
     * The mover describing this entity's movement, or null when nothing attached to it has one. It comes only from an
     * attached prefab ({@link ESEntityRuntime#mover}). Null is ordinary: a vanilla mob wearing a decorative prefab is
     * moved by its own AI.
     *
     * <p>Not meant to be overridden: the chain used to be "ask the entity, and if it says nothing ask somewhere else",
     * and every fallback was a place the answer could come from something other than what the author attached.
     */
    @Nullable
    default MovementView esMovement() {
        return ESEntityRuntime.mover(esSelf());
    }

    /**
     * Which way this body points, not where it looks. One answer to a question with four: a driving mover's yaw, else
     * {@code yBodyRot} for a living entity, a projectile's own conventions read back ({@link #projectileYaw}, an eye of
     * ender among them), and {@code yRot} for anything else (a minecart's a quarter turn round). {@code getYRot()} is the
     * look, and a mount on a mob's back read from it swung a quarter turn whenever the mob glanced sideways.
     *
     * <p>A driving mover comes first because it is replicated. Vanilla broadcasts no body angle: each client re-derives
     * {@code yBodyRot} from the direction it watched the entity travel, wrong for a body deliberately facing elsewhere.
     * (A driven entity's {@code yBodyRot} agrees with this: the mover writes it every tick and {@code LivingEntityMixin}
     * stops vanilla overwriting it.)
     *
     * <p>Driving only. A mover on a mount without {@code CONTROL} observes: it writes nothing to the host, and its own
     * yaw, seeded once on attach, follows the direction of travel. Asking it made anything worn additively turn when the
     * player strafed and not when they turned on the spot. Without a driving mover the host is the authority on its own
     * facing.
     */
    default float esBodyYaw() {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.yaw();
        }
        return hostBodyYaw(esSelf());
    }

    /**
     * Which way {@code entity} itself says its body points, any mover left out: {@code yBodyRot}, a projectile's yaw
     * read back, a minecart's turned round. A mover lent to it is seeded with this ({@code EntityMovementTarget.bodyYaw}),
     * so a borrowed mover on an arrow flying east does not start out facing west.
     */
    static float hostBodyYaw(Entity entity) {
        if (entity instanceof LivingEntity living) {
            float bed = bedYaw(living);
            return Float.isNaN(bed) ? living.yBodyRot : bed;
        }
        return hostLookYaw(entity);
    }

    /**
     * A body asleep in a bed faces the foot of it, or NaN for one that is not. Minecraft never turns a sleeper's
     * {@code yBodyRot}, which stays wherever it was when the bed was clicked; its renderer turns the model by the bed
     * instead ({@code LivingEntityRenderer.setupRotations}), and a body drawn in its place has to as well.
     */
    static float bedYaw(LivingEntity living) {
        Direction bed = living.hasPose(Pose.SLEEPING) ? living.getBedOrientation() : null;
        return bed == null ? Float.NaN : bed.getOpposite().toYRot();
    }

    /**
     * Where {@code entity} looks, as a body's yaw: a living entity's {@code yRot} as is, a projectile's and a minecart's
     * read back as {@link #hostBodyYaw} reads them. A mover lent to it reads the look from this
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
            return projectileYaw(entity, yaw); // its own inverse: a mirror, or a half turn
        }
        return entity instanceof AbstractMinecart ? yaw - 90f : yaw;
    }

    /** {@code pitch}, a body's, as {@code entity}'s own {@code xRot} holds it — {@link #hostLookPitch} undone. */
    static float hostXRot(Entity entity, float pitch) {
        return fliesNoseFirst(entity) ? projectilePitch(entity, pitch) : pitch;
    }

    /**
     * The mover allowed to write to this entity, or null — see {@link #esBodyYaw}. Not {@link #esMovement}, which
     * answers "is there a mover here at all" (what a script reading speed or a debug view wants); the difference
     * matters for questions whose answer the host also holds.
     */
    @Nullable
    default MovementView esDrivingMovement() {
        return ESEntityRuntime.drivingMover(esSelf());
    }

    /**
     * This body's full orientation, including the roll no Minecraft entity can hold. Level unless a driving mover says
     * otherwise, by {@link #esBodyYaw}'s rule: pitch and roll have nowhere else to come from ({@code MovementView.roll()}),
     * and only a mover that writes to the body describes it. A vanilla projectile, which flies nose first, keeps its
     * pitch ({@link #projectileYaw}).
     *
     * <p>So a prefab mounted without {@code CONTROL} contributes no pitch or roll: a banking decoration on a body nothing
     * drives draws level, as an observer's angles are its own simulation's, not the host's.
     *
     * @param partialTicks where between the last tick and this one to draw; 1 asks about now rather than a frame
     */
    default Quaternionf esOrientation(float partialTicks, Quaternionf dest) {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.renderOrientation(partialTicks, dest);
        }
        return esLocalOrientation(partialTicks, dest);
    }

    /**
     * {@link #esOrientation} without the frame the body stands in (doc 43): the orientation as its own up sees it, which
     * is all of it for anything nothing has turned. What a renderer already turned into {@link #esGravityFrame} draws
     * with ({@code EntityRenderDispatcherMixin} turns the whole entity, vanilla model and our meshes alike).
     */
    default Quaternionf esLocalOrientation(float partialTicks, Quaternionf dest) {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.renderLocalOrientation(partialTicks, dest);
        }
        Entity self = esSelf();
        if (self instanceof LivingEntity living) {
            float bed = bedYaw(living);
            float yaw = Float.isNaN(bed) ? Mth.rotLerp(partialTicks, living.yBodyRotO, living.yBodyRot) : bed;
            return Orientation.toQuaternion(yaw, 0f, 0f, dest);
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
     * What flies nose first and turns as it flies: a vanilla projectile, and an eye of ender, which is not one but turns
     * as an arrow does.
     */
    private static boolean fliesNoseFirst(Entity entity) {
        return entity instanceof Projectile || entity instanceof EyeOfEnder;
    }

    /**
     * The yaw of anything else, as a body's: its {@code yRot}, which is a body's for most (a boat, a frame). A minecart's
     * points from where it is to where it was ({@code atan2(zo - z, xo - x)}, from east toward south), so its front is
     * a quarter turn on from it ({@code AbstractMinecart.getMotionDirection}). One that rolls back keeps its front, and
     * its tilt on a slope is the renderer's alone, so it draws level here.
     */
    private static float otherYaw(Entity entity, float yRot) {
        return entity instanceof AbstractMinecart ? yRot + 90f : yRot;
    }

    /**
     * A vanilla projectile's {@code yRot} as a body's yaw. Vanilla turns projectiles two ways, neither a living
     * entity's: an arrow, a snowball, a trident, a rocket take yaw {@code atan2(x, z)} (the mirror of a body's) and pitch
     * {@code atan2(y, across)}, nose up ({@code Projectile.updateRotation}); a fireball, a wither skull and a shulker
     * bullet take yaw {@code atan2(z, x) + 90} and pitch {@code atan2(across, y) - 90}
     * ({@code ProjectileUtil.rotateTowardsMovement}). Read as a body's, an arrow flying east faced west.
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
     * The frame this body is drawn in: {@code MovementView.renderGravityFrame} of the mover that turned it, or the
     * identity. Cheap for every body nothing has turned ({@link #esBodyFrame}).
     */
    default Quaternionf esGravityFrame(float partialTicks, Quaternionf dest) {
        MovementView frame = esBodyFrame();
        return frame == null ? dest.identity() : frame.renderGravityFrame(partialTicks, dest);
    }

    /**
     * The mover whose frame this body stands in, when that frame is not the world's (doc 43); null for every body the
     * world's way up. Kept on the entity rather than looked up, because the vanilla code that asks (where are its eyes,
     * which way does it look, how is it drawn) asks for every entity many times a tick, and the answer is nearly always
     * no.
     *
     * <p>Written only by the mover that writes this body's angles ({@code MovementComponent.publishFrame}). It stays set
     * until the drawing is upright again, which is after the simulation is; {@link MovementView#upDirection} has the
     * simulation's answer.
     *
     * <p>A default only so that {@code StudioEntity} compiles: {@code EntityMixin} keeps the field on every entity and
     * overrides both of these.
     */
    @Nullable
    default MovementView esBodyFrame() {
        return null;
    }

    /** See {@link #esBodyFrame}. */
    default void esSetBodyFrame(@Nullable MovementView frame) {}

    /**
     * The facing a layered move's turn holds this body at, as a body yaw; NaN when nothing does — a body no mover of
     * ours drives, turned by a montage's root motion ({@link VanillaLayeredMoves}) or facing a way of its own
     * ({@link BodyFacing}). The copy that moves the body publishes it and every copy holds {@code yBodyRot} to it
     * ({@code LivingEntityMixin}). Kept on the entity, as {@link #esBodyFrame} is, because it is asked for every living
     * body every tick and is nearly always NaN.
     *
     * <p>A default only so that {@code StudioEntity} compiles: {@code EntityMixin} keeps the field on every entity.
     */
    default float esRootMotionYaw() {
        return Float.NaN;
    }

    /** See {@link #esRootMotionYaw}. */
    default void esSetRootMotionYaw(float yaw) {}

    /**
     * This body's layered moves on this copy while it has any, else null — asked by vanilla's {@code travel} every tick
     * for every living body ({@code LivingEntityMixin}), so kept here rather than looked up.
     */
    @Nullable
    default VanillaLayeredMoves esLayeredMoves() {
        return null;
    }

    /** See {@link #esLayeredMoves}. */
    default void esSetLayeredMoves(@Nullable VanillaLayeredMoves moves) {}

    /**
     * A player's body facing a way of its own, or coming round to the view again, while it does; else null — asked by
     * the end of every living body's tick ({@code LivingEntityMixin}), so kept here rather than looked up.
     */
    @Nullable
    default BodyFacing esBodyFacing() {
        return null;
    }

    /** See {@link #esBodyFacing}. */
    default void esSetBodyFacing(@Nullable BodyFacing facing) {}

    /**
     * The move windows of a body no mover of ours drives, on the copy that moves it, while any is open or armed; else
     * null — asked as a player's keys are read and after a mob's AI step, so kept here rather than looked up.
     */
    @Nullable
    default VanillaMoveWindows esMoveWindows() {
        return null;
    }

    /** See {@link #esMoveWindows}. */
    default void esSetMoveWindows(@Nullable VanillaMoveWindows windows) {}

    /** Once it has been moved between its ticks; read as every entity's tick starts, so a field, not a lookup. */
    @Nullable
    default MovedBetweenTicks esMovedBetweenTicks() {
        return null;
    }

    /** See {@link #esMovedBetweenTicks}. */
    default void esSetMovedBetweenTicks(@Nullable MovedBetweenTicks moved) {}

    /** On a client, whether this tick got as far as the entity's {@code EntityTickEvent}: {@link ESEntityTicker#tickLeftOut}. */
    default boolean esTickReached() {
        return true;
    }

    /** See {@link #esTickReached}. */
    default void esSetTickReached(boolean reached) {}

    /**
     * On a client, the box round all it draws as last measured for a frame ({@code RenderBounds}); null when none was,
     * and past its draw distance, where none is. What {@code Entity.getBoundingBoxForCulling} answers, on any thread.
     */
    @Nullable
    default AABB esDrawnBox() {
        return null;
    }

    /** See {@link #esDrawnBox}. */
    default void esSetDrawnBox(@Nullable AABB box) {}

    /**
     * Which way this body faces in play, a body yaw — {@link BodyFacing#actorYaw}: where a player looks while their
     * body follows the view, where it is drawn otherwise.
     */
    default float esActorYaw() {
        return BodyFacing.actorYaw(esSelf());
    }

    /**
     * {@link #esOrientation} now, as play sees it rather than as it is drawn: a player's yaw is {@link #esActorYaw}. What
     * "in front of it" means to an ability — Unreal's {@code GetActorRotation}, which for a character turning with its
     * controller is where it looks.
     */
    default Quaternionf esActorOrientation(Quaternionf dest) {
        MovementView mover = esDrivingMovement();
        if (mover != null) {
            return mover.renderOrientation(1f, dest);
        }
        if (esSelf() instanceof Player) {
            return Orientation.toQuaternion(esActorYaw(), 0f, 0f, dest);
        }
        return esLocalOrientation(1f, dest);
    }

    /**
     * This body's up when something has turned it off the world's, else null. The first question for vanilla code that
     * measures from a body's feet or eyes the world's way up (doc 43), a field read for every body nothing turned.
     */
    @Nullable
    default Vector3f esTurnedUp() {
        MovementView frame = esBodyFrame();
        if (frame == null) {
            return null;
        }
        Vector3f up = frame.upDirection(new Vector3f());
        return MovementUtils.isWorldUp(up) ? null : up;
    }

    /**
     * True when this entity carries anything at all: the cheap check run for every entity every tick. See
     * {@link #esMounts()} for why it must not be {@code getData}.
     */
    default boolean hasESContent() {
        ESMounts mounts = esSelf().getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts != null && !mounts.isEmpty();
    }

    /** Convenience for the common "is this entity one of ours" test at a call site with an Entity. */
    static IESEntity of(Entity entity) {
        return (IESEntity) entity;
    }
}

package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.body.BodyShapes;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The rest of the vanilla integrator, which {@code LivingEntityMixin} could not reach.
 *
 * <p>{@code Player.travel} overrides {@code LivingEntity.travel} and wraps it: it writes {@code deltaMovement} before
 * calling {@code super}, and again after. Cancelling the super at HEAD left both of those running.
 *
 * <p>The one after is {@code setDeltaMovement(x, previousY × 0.6, z)}, vanilla's vertical damping for creative
 * flight. {@code FlyingMode} has a drag term of its own, so vanilla's copy is duplication, and worse than extra drag:
 * {@code MovementComponent.absorbExternalPush} diffs {@code deltaMovement} against what the mover left there and
 * treats any difference as the world shoving the body, so the 40% loss became an upward push of 40% of the velocity
 * every tick. Its fixed point is half the commanded descent speed, and only on the server, the side that absorbs
 * pushes: client and server disagreed every few ticks and the corrections made creative flight descend in lurches.
 * Three mechanisms, none wrong on its own: suppressing a thing leaves something small behind, and whatever is
 * downstream picks it up.
 *
 * <p>A re-assert, not a cancel. Cancelling {@code Player.travel} would drop {@code resetFallDistance()} and
 * {@code setSharedFlag(7, false)} (stop gliding when creative flight takes over), neither of which is integration and
 * both of which vanilla is welcome to keep doing. So the method runs in full and only its writes to
 * {@code deltaMovement} are undone; this class has no opinion about anything else it does. The body angle in
 * {@code LivingEntityMixin} takes the same shape for the same reason.
 *
 * <p>The same predicate as every other suppression, deliberately: one {@code DrivenEntities.isDriven} keeps the set of
 * suppressed things and the set of reimplemented things from drifting apart.
 */
@Mixin(Player.class)
public abstract class PlayerMixin {

    /**
     * What the mover left in {@code deltaMovement}, held across the method. Null when the body is not driven, which is
     * also the flag for "put nothing back": deciding twice whether this player is ours would let the two decisions
     * disagree across the one call that can change the answer.
     */
    @Unique
    private Vec3 entitystudio$velocityBeforeTravel;

    @Inject(method = "travel", at = @At("HEAD"))
    private void entitystudio$rememberVelocity(Vec3 travelVector, CallbackInfo callback) {
        Player self = (Player) (Object) this;
        entitystudio$velocityBeforeTravel = DrivenEntities.isDriven(self) ? self.getDeltaMovement() : null;
    }

    @Inject(method = "travel", at = @At("TAIL"))
    private void entitystudio$putItBack(Vec3 travelVector, CallbackInfo callback) {
        Vec3 ours = entitystudio$velocityBeforeTravel;
        if (ours != null) {
            entitystudio$velocityBeforeTravel = null;
            ((Player) (Object) this).setDeltaMovement(ours);
        }
    }

    /**
     * A sprinting hit ends the sprint, as vanilla's does: {@code Player.attack} spends the sprint's knockback and calls
     * {@code setSprinting(false)}. A driven body's flag is published from its mover every tick, so the call alone was
     * undone on the next; the mover's sprint is stopped instead, on this copy, as the client's own attack and the
     * server's each make it.
     */
    @WrapOperation(
            method = "attack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V"))
    private void entitystudio$aSprintingHitEndsTheSprint(Player self, boolean sprinting, Operation<Void> original) {
        original.call(self, sprinting);
        if (!sprinting && DrivenEntities.drivingMover(self) instanceof CharacterMovementComponent legs) {
            legs.setSprinting(false);
        }
    }

    /**
     * A blow one player strikes another stays struck on the server when the one struck is a driven body.
     * {@code Player.attack} knocks a struck player back, sends that player its velocity and then puts the server's copy
     * back as it was: vanilla leaves the knockback to the struck player's client. A client steering a driven body takes
     * no shove it did not work out from its own world (the server decides those and puts them on one of its frames,
     * {@code MovementComponent.absorbExternalPush}, doc 54 §9), so with the server's copy put back the blow moved
     * nobody on either end. Left in place, the server's mover takes it as the shove it is.
     */
    @WrapOperation(
            method = "attack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void entitystudio$theBlowStaysStruck(Entity target, Vec3 before, Operation<Void> original) {
        if (target != (Object) this && DrivenEntities.isDriven(target)) {
            return;
        }
        original.call(target, before);
    }

    /**
     * A driven player's stance is its mover's, whatever the shift key says. {@code Player.updatePlayerPose} decides
     * between standing, crouching, swimming and fall-flying from the shift key, the sprint flag and the elytra flag —
     * none of which a mover reads, and all of which keep being set for a driven player because they sit outside
     * {@code travel} ({@code LocalPlayer.aiStep}, {@code Entity.baseTick}). Without this, a dragon whose mover has no
     * crouch still crouched when its rider held shift.
     *
     * <p>A re-assert on the tail, not a cancel, like the body angle in {@code LivingEntityMixin}: the method also
     * decides poses a mover has no opinion about. Sleeping, dying and the riptide spin stay as vanilla chose them; only
     * when vanilla landed on one of the four movement poses is it replaced by the pose the mover's stance draws as (doc
     * 28 §4.4). Another mod's {@code forcedPose} returns early, never reaches the tail, and so is respected too.
     *
     * <p>The box does not depend on this: {@code BodyShapes} sizes it from the row of the body shape the mover settled
     * into, so a wrong pose here would be a wrong picture, not a wrong hitbox. What this fixes is everything that reads
     * the pose as gameplay ({@code isCrouching()}, the scaffolding descent, the nametag) and the vanilla model of a
     * mount that keeps the host's look.
     */
    @Inject(method = "updatePlayerPose", at = @At("TAIL"))
    private void entitystudio$moverOwnsTheStance(CallbackInfo callback) {
        Player self = (Player) (Object) this;
        MovementComponent mover = DrivenEntities.drivingMover(self);
        if (mover == null) {
            return;
        }
        Pose current = self.getPose();
        if (!BodyShapes.isMovementPose(current)) {
            return;
        }
        Pose ours = BodyShapes.poseOf(mover.stance());
        if (ours != current) {
            self.setPose(ours);
        }
    }

    /**
     * What a turned player drops leaves from its eyes, toward where it looks (doc 43). Vanilla puts the item at the
     * feet's x and z and the eyes' height above them the world's way up, and throws it by the player's angles with its
     * own trigonometry; a turned body's angles are measured in its own frame, so the throw is too, and it is turned out
     * of that frame here. What the item does afterwards is the world's: it falls the world's way down.
     */
    @Inject(
            method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("RETURN"))
    private void entitystudio$droppedFromATurnedBodysEyes(
            ItemStack stack,
            boolean dropAround,
            boolean includeThrowerName,
            CallbackInfoReturnable<ItemEntity> callback) {
        ItemEntity item = callback.getReturnValue();
        Vector3f up = IESEntity.of((Player) (Object) this).esTurnedUp();
        if (item == null || up == null) {
            return;
        }
        Vec3 eye = ((Player) (Object) this).getEyePosition();
        item.setPos(eye.x - up.x * 0.3, eye.y - up.y * 0.3, eye.z - up.z * 0.3);
        Vec3 thrown = item.getDeltaMovement();
        Vector3f world =
                MovementUtils.localToWorld(up, new Vector3f((float) thrown.x, (float) thrown.y, (float) thrown.z));
        item.setDeltaMovement(world.x, world.y, world.z);
    }
}

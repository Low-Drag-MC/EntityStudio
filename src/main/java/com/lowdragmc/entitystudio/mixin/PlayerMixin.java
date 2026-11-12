package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>The rest of the vanilla integrator, which {@code LivingEntityMixin} could not reach.</b>
 *
 * <p>{@code Player.travel} <i>overrides</i> {@code LivingEntity.travel} and <b>wraps</b> it: it writes
 * {@code deltaMovement} before calling {@code super}, and again after. Cancelling the super at HEAD
 * therefore left both of those running — the cancel looked complete and covered the middle only.
 *
 * <h2>⚠️ What that cost, and why it did not look like a suppression bug</h2>
 *
 * <p>The line is {@code setDeltaMovement(x, previousY × 0.6, z)} ({@code Player.java:1592}), vanilla's
 * vertical damping for creative flight. Our {@code FlyingMode} models it as a drag term of its own,
 * so vanilla's copy is duplication — but it does not merely add drag, because of what reads
 * {@code deltaMovement} next: {@code MovementComponent.absorbExternalPush} diffs it against what the
 * mover left there and treats any difference as <b>the world shoving the body</b>. So a 40% loss
 * became a 40%-of-velocity <i>upward push</i>, every tick, as a layered move.
 *
 * <p>The fixed point of that is <b>exactly half the commanded descent speed</b>. And it only happened
 * on the side that absorbs pushes — the server — so the client descended at the authored rate, the
 * server at half, they disagreed past the 1.7 cm tolerance every third tick, and the correction
 * yanked the player back up. Which a person sees as <b>creative flight descending in lurches</b>,
 * and which measures as 15 stalled ticks in 60 with the server sitting at {@code vy = -3.750}
 * against an authored 7.5.
 *
 * <p>Three mechanisms had to line up to produce it and none of them is wrong on its own. That is the
 * shape {@code entitystudio-suppression-cost} keeps recording: suppressing a thing leaves something
 * small behind, and the small thing gets picked up by whatever is downstream.
 *
 * <h2>⚠️ A re-assert, not a cancel — and that is the second half of the same lesson</h2>
 *
 * <p>Cancelling {@code Player.travel} would be shorter and would take two things with it that have
 * nothing to do with movement. {@code super.travel} is where {@code LivingEntityMixin} calls
 * {@code calculateEntityAnimation} — the limb swing every vanilla renderer reads, kept on purpose —
 * and a cancel here means the super is never reached, so a driven player's vanilla model would stand
 * with its arms down while plainly running. It would also drop {@code resetFallDistance()} and
 * {@code setSharedFlag(7, false)} (stop gliding when creative flight takes over), neither of which is
 * integration and both of which vanilla is welcome to keep doing.
 *
 * <p>So the method runs in full and only its <b>writes to {@code deltaMovement}</b> are undone. That
 * is exactly the scope of the problem: this class has no opinion about anything else the method does.
 * {@code entitystudio$moverOwnsTheBodyAngle} takes the same shape for the same reason.
 *
 * <p>Same predicate as every other suppression in this project, deliberately: one
 * {@code DrivenEntities.isDriven} is what stops the set of suppressed things and the set of
 * reimplemented things from drifting apart.
 */
@Mixin(Player.class)
public abstract class PlayerMixin {

    /**
     * What the mover left in {@code deltaMovement}, held across the method.
     *
     * <p>Null when the body is not driven, which is also the flag for "put nothing back": deciding
     * twice whether this player is ours would let the two decisions disagree across the one call
     * that can change the answer.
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
     * <b>A sprinting hit ends the sprint</b>, as vanilla's does: {@code Player.attack} spends the
     * sprint's knockback and calls {@code setSprinting(false)}. A driven body's flag is published
     * from its mover every tick, so the call alone was undone on the next — the sprint is handed the
     * stop instead, on this copy, as the client's own attack and the server's each make it.
     */
    @WrapOperation(
            method = "attack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V"))
    private void entitystudio$aSprintingHitEndsTheSprint(Player self, boolean sprinting, Operation<Void> original) {
        original.call(self, sprinting);
        if (!sprinting
                && DrivenEntities.drivingMover(self)
                        instanceof com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent legs) {
            legs.setSprinting(false);
        }
    }

    /**
     * <b>A blow one player strikes another stays struck on the server</b> when the one struck is a driven body.
     *
     * <p>{@code Player.attack} knocks a struck player back, sends that player its velocity and then puts the server's
     * copy back as it was ({@code Player.java:1341-1345}): vanilla leaves the knockback to the struck player's client.
     * A client steering a driven body takes no shove it did not work out from its own world — the server decides those
     * and puts them on one of its frames ({@code MovementComponent.absorbExternalPush}, doc 54 §9) — so with the server's
     * copy put back, the blow moved nobody on either end. Left in place, the server's mover takes it as the shove it is.
     */
    @WrapOperation(
            method = "attack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void entitystudio$theBlowStaysStruck(
            net.minecraft.world.entity.Entity target, Vec3 before, Operation<Void> original) {
        if (target != (Object) this && DrivenEntities.isDriven(target)) {
            return;
        }
        original.call(target, before);
    }

    /**
     * <b>A driven player's stance is its mover's, whatever the shift key says.</b>
     *
     * <p>{@code Player.updatePlayerPose} decides between standing, crouching, swimming and
     * fall-flying from the shift key, the sprint flag and the elytra flag — none of which a mover
     * reads, and all of which keep being set for a driven player because they sit outside
     * {@code travel} ({@code LocalPlayer.aiStep:737}, {@code Entity.baseTick:457}). So without this,
     * a dragon whose mover has no crouch still crouched when its rider held shift.
     *
     * <p><b>A re-assert on the tail, not a cancel</b> — the same shape as the body angle in
     * {@code LivingEntityMixin}, and for the same reason: the method also decides the poses a mover
     * has no opinion about. Sleeping, dying and the riptide spin are left exactly as vanilla chose
     * them; only when vanilla landed on one of the four <i>movement</i> poses is it replaced by the
     * pose the mover's stance draws as (doc 28 §4.4). An early return — another mod's
     * {@code forcedPose} — never reaches the tail, and so is respected too.
     *
     * <p>The box does not depend on this: {@code BodyShapes} sizes it from the row of the body shape
     * the mover settled into, so a wrong pose here would be a wrong picture, not a wrong hitbox. What this fixes is everything
     * that reads the pose as gameplay — {@code isCrouching()}, the scaffolding descent, the nametag
     * — and the vanilla model of a mount that keeps the host's look.
     */
    @Inject(method = "updatePlayerPose", at = @At("TAIL"))
    private void entitystudio$moverOwnsTheStance(CallbackInfo callback) {
        Player self = (Player) (Object) this;
        com.lowdragmc.entitystudio.runtime.movement.MovementComponent mover = DrivenEntities.drivingMover(self);
        if (mover == null) {
            return;
        }
        net.minecraft.world.entity.Pose current = self.getPose();
        if (!com.lowdragmc.entitystudio.runtime.body.BodyShapes.isMovementPose(current)) {
            return;
        }
        net.minecraft.world.entity.Pose ours =
                com.lowdragmc.entitystudio.runtime.body.BodyShapes.poseOf(mover.stance());
        if (ours != current) {
            self.setPose(ours);
        }
    }

    /**
     * <b>What a turned player drops leaves from its eyes, toward where it looks</b> (doc 43).
     * Vanilla puts the item at the feet's x and z and the eyes' height above them the world's way
     * up, and throws it by its angles with its own trigonometry — the angles of a turned body are
     * measured in its own frame, so the throw is too: it is turned out of it here, the way it was
     * worked out. What it does afterwards is the world's; an item falls the world's way down.
     */
    @Inject(
            method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("RETURN"))
    private void entitystudio$droppedFromATurnedBodysEyes(
            net.minecraft.world.item.ItemStack stack,
            boolean dropAround,
            boolean includeThrowerName,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<
                            net.minecraft.world.entity.item.ItemEntity>
                    callback) {
        net.minecraft.world.entity.item.ItemEntity item = callback.getReturnValue();
        org.joml.Vector3f up = com.lowdragmc.entitystudio.runtime.entity.IESEntity.of((Player) (Object) this)
                .esTurnedUp();
        if (item == null || up == null) {
            return;
        }
        Vec3 eye = ((Player) (Object) this).getEyePosition();
        item.setPos(eye.x - up.x * 0.3, eye.y - up.y * 0.3, eye.z - up.z * 0.3);
        Vec3 thrown = item.getDeltaMovement();
        org.joml.Vector3f world = com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(
                up, new org.joml.Vector3f((float) thrown.x, (float) thrown.y, (float) thrown.z));
        item.setDeltaMovement(world.x, world.y, world.z);
    }
}

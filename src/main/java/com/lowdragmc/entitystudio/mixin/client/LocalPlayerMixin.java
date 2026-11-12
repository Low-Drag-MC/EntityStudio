package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>Stops the client reporting a position the server did not compute.</b>
 *
 * <p>Vanilla's server does not simulate players: {@code handleMovePlayer} takes the position the
 * client sent, moves the player by the difference, and calls {@code absMoveTo} to land exactly on
 * it. With our mover simulating on the server, that packet is a second authority — and the client's
 * would win, every tick, which is server-authoritative movement in name only.
 *
 * <p><b>Done through {@code isControlledCamera} rather than by cancelling {@code sendPosition}</b>,
 * and the choice is worth recording. That predicate is vanilla's own answer to "is this player's
 * body being driven by the thing the camera is attached to" — it is what {@code /spectate} flips —
 * and it gates exactly the three places that matter, all inside {@code LocalPlayer}
 * (21.1: lines 277, 689, 842):
 *
 * <ul>
 *   <li>{@code sendPosition} skips the position and rotation packets — <b>but still sends the
 *       sprint and sneak state changes above the check</b>, which a HEAD cancel of the method would
 *       have silently dropped. Those are how the server learns to shrink the hitbox and apply the
 *       sprint attribute, so losing them is a player whose pose is wrong for everyone else.</li>
 *   <li>{@code serverAiStep} stops copying {@code input} into {@code xxa}/{@code zza}/{@code jumping},
 *       so nothing downstream is steered by keys we have already taken. ⚠️ <b>The same block also
 *       carries the camera bob, which we very much do want</b> — see
 *       {@link #entitystudio$theFirstPersonHandStillFollowsTheCamera}.</li>
 *   <li>{@code aiStep}'s creative-flight branch stops reading the jump and sneak keys for vertical
 *       flight. That one is a genuine loss and is the price of the other two: a driven player in
 *       creative flies with whatever their mover's modes provide, not with vanilla's.</li>
 * </ul>
 *
 * <p>The rotation still reaches the server — it travels in the {@code MoveIntent} instead, which is
 * where it has to be anyway: the request and the look direction it was made relative to must arrive
 * together or the server reconstructs a different world-space push than the client did.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "isControlledCamera", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverDrivesTheBody(CallbackInfoReturnable<Boolean> callback) {
        if (ESClientInput.isDrivingLocalPlayer()) {
            callback.setReturnValue(false);
        }
    }

    /**
     * <b>The double tap on jump is not vanilla's to answer any more.</b>
     *
     * <p>{@code aiStep} asks {@code mayFly()} and, if so, watches for the second tap and flips
     * {@code Abilities.flying} — a toggle that runs on the keyboard, outside {@code travel}, and
     * therefore survived every suppression this project has made. That is exactly the thing doc 28
     * §4 says must move: a prefab's mover should have creative flight because it <b>bound an
     * action</b> to it ({@code es_toggle_fly}), not because the body happens to be a player.
     *
     * <p><b>Wrapping {@code mayFly()} rather than cancelling anything</b>, because the flag is still
     * true and every other reader of it must go on seeing it — the permission has not gone away, only
     * vanilla's opinion about how it is switched. Answering false here takes out the whole
     * {@code if} that contains the double tap and the always-flying branch, and nothing else in the
     * method calls it.
     *
     * <p>⚠️ <b>The value itself is still written by us, every tick</b>
     * ({@code MovementComponent.publishVanillaFlags}), so fall damage, swimming and the flight speed
     * keep reading a field that agrees with the simulation. This stops the client from <i>deciding</i>
     * it — including the packet the decision would have sent.
     *
     * <p>⚠️ <b>The same predicate as everything else that takes a vanilla behaviour off a body</b>,
     * and deliberately: "the client is predicting a mover" and "a mover is driving this body" are
     * different questions, and taking the toggle away on the first would have taken creative flight
     * off a player whose body vanilla is still moving — nobody would then be writing
     * {@code Abilities.flying} at all. Suppressing more than one thing behind one predicate is this
     * project's rule precisely because the extra thing it takes is never the one you were thinking
     * about.
     */
    @WrapOperation(
            method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;mayFly()Z"))
    private boolean entitystudio$flightIsToggledByAnAction(LocalPlayer self, Operation<Boolean> original) {
        return com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.drivingMover(self) == null
                && original.call(self);
    }

    /**
     * <b>A turned body is not nudged out of blocks by vanilla's upright rule</b> (doc 43, R9.4).
     *
     * <p>{@code LocalPlayer.aiStep} pushes a player whose feet are inside a block toward the nearest
     * open side — measured at the feet, round the world's up, from the corners of an upright box. A
     * body standing on a wall has its feet against the wall's face and its width across the wall, so
     * one of those corners is always in the wall: every tick it was shoved off, on this client only,
     * and the server — which does no such thing — corrected it back. Measured: six corrections
     * in a second of walking along a wall, and a body that kept falling off it. The turned sweep
     * resolves its own overlaps ({@code OrientedMover}), as Unreal's does.
     */
    @WrapOperation(
            method = "aiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/player/LocalPlayer;moveTowardsClosestSpace(DD)V"))
    private void entitystudio$notNudgedWhenTurned(LocalPlayer self, double x, double z, Operation<Void> original) {
        var frame = com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(self).esBodyFrame();
        if (frame != null
                && !com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(
                        frame.upDirection(new org.joml.Vector3f()))) {
            return;
        }
        original.call(self, x, z);
    }

    /**
     * <b>"Is it sneaking" is the mover's answer, not the shift key's.</b>
     *
     * <p>⚠️ <b>{@code LocalPlayer} overrides this to read the key directly</b> — {@code input.shiftKeyDown},
     * not the shared flag every other entity answers from. So publishing our stance onto the entity
     * ({@code MovementComponent.publishVanillaFlags}) fixes the server and every watching client and
     * leaves the steering client reading the keyboard, which is the copy that matters most: the
     * ledge protection runs <i>inside</i> {@code Entity.move}
     * ({@code Player.maybeBackOffFromEdge}, gated on {@code isStayingOnGroundSurface()} =
     * this method), and the mover calls {@code move} on this very object.
     *
     * <p>The visible symptom without it: a dragon whose mover has no crouch at all still refuses to
     * walk off a one-block drop while its rider holds shift — a body obeying a key its own movement
     * never heard of.
     */
    @Inject(method = "isShiftKeyDown", at = @At("HEAD"), cancellable = true)
    private void entitystudio$sneakingIsTheMoversAnswer(CallbackInfoReturnable<Boolean> callback) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        var mover = com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.drivingMover(self);
        if (mover != null) {
            callback.setReturnValue(mover.stance() == com.lowdragmc.entitystudio.core.movement.Stance.CROUCHING);
        }
    }

    /**
     * <b>The first-person hand goes back to being fixed relative to the camera.</b>
     *
     * <p>{@code xBob}/{@code yBob} are a smoothed copy of the look angles, chasing them at 0.5 per
     * tick, and {@code LocalPlayer.serverAiStep} is the <b>only</b> place in the game that writes
     * them (21.1 lines 693–696) — inside the same {@code isControlledCamera()} block as the
     * {@code xxa}/{@code zza} copy that the injection above exists to switch off. So switching it
     * off froze them.
     *
     * <p>What reads them is {@code ItemInHandRenderer.renderHandsWithItems}, which turns the whole
     * first-person hand and its item by
     * {@code (getViewYRot(partialTicks) − lerp(yBobO, yBob)) × 0.1}. With {@code yBob} frozen, that
     * is {@code yaw × 0.1} — and <b>a player's yaw is not wrapped</b>: {@code LocalPlayer.turn}
     * accumulates it without bound. So the offset never comes back, it only grows: spin the camera
     * 3600° and the hand has turned a full 360° and needs 3600° the other way to come home. That is
     * exactly what was reported, and the factor of ten in it is the {@code 0.1} in that line.
     *
     * <p>Restored rather than worked around, and gated on <b>this injection being the reason vanilla
     * skipped it</b>: the camera really is on this body and only our override said otherwise. Under
     * {@code /spectate}, where vanilla itself would skip the update, so do we.
     *
     * <p>The same shape as {@code LivingEntityMixin} keeping {@code calculateEntityAnimation} when it
     * cancels {@code travel}: suppressing a broad thing to get one effect takes a small visual thing
     * with it, and the small thing is the one nobody connects back to the suppression.
     */
    @Inject(method = "serverAiStep", at = @At("TAIL"))
    private void entitystudio$theFirstPersonHandStillFollowsTheCamera(CallbackInfo callback) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        if (!ESClientInput.isDrivingLocalPlayer() || Minecraft.getInstance().getCameraEntity() != self) {
            return;
        }
        self.yBobO = self.yBob;
        self.xBobO = self.xBob;
        self.xBob += (self.getXRot() - self.xBob) * 0.5F;
        self.yBob += (self.getYRot() - self.yBob) * 0.5F;
    }
}

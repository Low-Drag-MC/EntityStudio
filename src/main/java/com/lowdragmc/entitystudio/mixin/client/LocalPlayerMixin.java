package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stops the client reporting a position the server did not compute.
 *
 * <p>Vanilla's server does not simulate players: {@code handleMovePlayer} takes the position the client sent, moves
 * the player by the difference, and calls {@code absMoveTo} to land exactly on it. With our mover simulating on the
 * server that packet is a second authority, and the client's would win every tick.
 *
 * <p>Done through {@code isControlledCamera} rather than by cancelling {@code sendPosition}. That predicate is
 * vanilla's own "is this player's body driven by what the camera is attached to" (what {@code /spectate} flips), and it
 * gates exactly the three places that matter, all in {@code LocalPlayer}:
 *
 * <ul>
 *   <li>{@code sendPosition} skips the position and rotation packets but still sends the sprint and sneak changes
 *       above the check, which a HEAD cancel would have silently dropped. They are how the server learns to shrink the
 *       hitbox and apply the sprint attribute; without them the player's pose is wrong for everyone else.</li>
 *   <li>{@code serverAiStep} stops copying {@code input} into {@code xxa}/{@code zza}/{@code jumping}, so nothing
 *       downstream is steered by keys we have already taken. The same block also carries the camera bob, which we do
 *       want ({@link #entitystudio$theFirstPersonHandStillFollowsTheCamera}).</li>
 *   <li>{@code aiStep}'s creative-flight branch stops reading the jump and sneak keys for vertical flight. A genuine
 *       loss, and the price of the other two: a driven player in creative flies with whatever their mover's modes
 *       provide, not with vanilla's.</li>
 * </ul>
 *
 * <p>The other way round for a body vanilla moves while a sequence's shot has the view: it goes on being this client's
 * ({@link SequenceEye#leftToMove}), though the camera is not on it. Its montages still carry it, and keys held down as
 * the shot began would otherwise go on walking it.
 *
 * <p>The rotation still reaches the server, in the {@code MoveIntent}, which is where it has to be: the request and
 * the look direction it was made relative to must arrive together, or the server reconstructs a different world-space
 * push than the client did.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "isControlledCamera", at = @At("HEAD"), cancellable = true)
    private void entitystudio$moverDrivesTheBody(CallbackInfoReturnable<Boolean> callback) {
        if (ESClientInput.isDrivingLocalPlayer()) {
            callback.setReturnValue(false);
        } else if (SequenceEye.leftToMove((LocalPlayer) (Object) this)) {
            callback.setReturnValue(true);
        }
    }

    /**
     * The same rule for a vehicle this player steers (doc 80 §4.1.5): vanilla's passenger tick sends the root
     * vehicle's position when it is "controlled by the local instance", making the client its authority. A mover
     * predicts a driven vehicle and sends its requests on its own channel, so the vehicle packet is not sent; the look
     * and the input packet in the same branch still are, which is how vanilla tracks the passenger's chunks and gets
     * them off.
     */
    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;isControlledByLocalInstance()Z"))
    private boolean entitystudio$noPositionForADrivenVehicle(Entity vehicle, Operation<Boolean> original) {
        return !DrivenEntities.isDriven(vehicle) && original.call(vehicle);
    }

    /**
     * The double tap on jump is not vanilla's to answer any more. {@code aiStep} asks {@code mayFly()} and, if so,
     * watches for the second tap and flips {@code Abilities.flying}: a toggle on the keyboard, outside {@code travel},
     * so it survived every other suppression. Doc 28 §4 says it must move: a prefab's mover has creative flight because
     * it bound an action to it ({@code es_toggle_fly}), not because the body happens to be a player.
     *
     * <p>Wrapping {@code mayFly()} rather than cancelling anything, because the permission has not gone away and every
     * other reader must go on seeing it; only vanilla's way of switching it has. Answering false here takes out the
     * whole {@code if} holding the double tap and the always-flying branch, and nothing else in the method calls it.
     *
     * <p>The flag itself is still written by us every tick ({@code MovementComponent.publishVanillaFlags}), so fall
     * damage, swimming and the flight speed read a field that agrees with the simulation. This only stops the client
     * deciding it, including the packet the decision would have sent.
     *
     * <p>The same predicate as everything else that takes a vanilla behaviour off a body, deliberately. "The client is
     * predicting a mover" and "a mover is driving this body" are different questions; taking the toggle away on the
     * first would take creative flight off a player whose body vanilla is still moving, and nobody would write
     * {@code Abilities.flying} at all. Suppressing more than one thing behind one predicate is this project's rule
     * precisely because the extra thing it takes is never the one you were thinking about.
     */
    @WrapOperation(
            method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;mayFly()Z"))
    private boolean entitystudio$flightIsToggledByAnAction(LocalPlayer self, Operation<Boolean> original) {
        return DrivenEntities.drivingMover(self) == null && original.call(self);
    }

    /**
     * The elytra is not vanilla's to open either: a driven body's wing is its mover's ({@code CharacterMoveBlock.gliding},
     * opened by the same press in the simulation, on both ends at the same frame). Vanilla's would set the flag here
     * and send {@code START_FALL_FLYING}, opening it a second time on the server when the packet came.
     */
    @WrapOperation(
            method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;tryToStartFallFlying()Z"))
    private boolean entitystudio$glidingIsOpenedByTheMover(LocalPlayer self, Operation<Boolean> original) {
        return DrivenEntities.drivingMover(self) == null && original.call(self);
    }

    /**
     * A turned body is not nudged out of blocks by vanilla's upright rule (doc 43, R9.4). {@code LocalPlayer.aiStep}
     * pushes a player whose feet are inside a block toward the nearest open side, measured at the feet, round the
     * world's up, from the corners of an upright box. A body standing on a wall has one of those corners in the wall
     * always, so every tick it was shoved off on this client only, the server (which does no such thing) corrected it
     * back, and the body kept falling off the wall. The turned sweep resolves its own overlaps ({@code OrientedMover}),
     * as Unreal's does.
     */
    @WrapOperation(
            method = "aiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/player/LocalPlayer;moveTowardsClosestSpace(DD)V"))
    private void entitystudio$notNudgedWhenTurned(LocalPlayer self, double x, double z, Operation<Void> original) {
        var frame = IESEntity.of(self).esBodyFrame();
        if (frame != null && !MovementUtils.isWorldUp(frame.upDirection(new Vector3f()))) {
            return;
        }
        original.call(self, x, z);
    }

    /**
     * "Is it sneaking" is the mover's answer, not the shift key's. {@code LocalPlayer} overrides this to read the key
     * directly ({@code input.shiftKeyDown}), not the shared flag every other entity answers from, so publishing our
     * stance onto the entity ({@code MovementComponent.publishVanillaFlags}) fixes the server and every watching client
     * and leaves the steering client reading the keyboard. That is the copy that matters most: the ledge protection
     * runs inside {@code Entity.move} ({@code Player.maybeBackOffFromEdge}, gated on
     * {@code isStayingOnGroundSurface()}, which is this method), and the mover calls {@code move} on this very object.
     *
     * <p>Without it, a dragon whose mover has no crouch at all still refuses to walk off a one-block drop while its
     * rider holds shift.
     */
    @Inject(method = "isShiftKeyDown", at = @At("HEAD"), cancellable = true)
    private void entitystudio$sneakingIsTheMoversAnswer(CallbackInfoReturnable<Boolean> callback) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        var mover = DrivenEntities.drivingMover(self);
        if (mover != null) {
            callback.setReturnValue(mover.stance() == Stance.CROUCHING);
        }
    }

    /**
     * The first-person hand goes back to being fixed relative to the camera.
     *
     * <p>{@code xBob}/{@code yBob} are a smoothed copy of the look angles, chasing them at 0.5 per tick, and
     * {@code LocalPlayer.serverAiStep} is the only place in the game that writes them, inside the same
     * {@code isControlledCamera()} block as the {@code xxa}/{@code zza} copy the injection above switches off. So
     * switching it off froze them.
     *
     * <p>{@code ItemInHandRenderer.renderHandsWithItems} turns the whole first-person hand and its item by
     * {@code (getViewYRot(partialTicks) − lerp(yBobO, yBob)) × 0.1}. With {@code yBob} frozen that is
     * {@code yaw × 0.1}, and a player's yaw is not wrapped ({@code LocalPlayer.turn} accumulates it without bound), so
     * the offset only grows: spin the camera 3600° and the hand has turned a full 360° and needs 3600° back to come
     * home.
     *
     * <p>Restored rather than worked around, and only when this mixin is the reason vanilla skipped it: the camera
     * really is on this body and only our override said otherwise. Under {@code /spectate}, where vanilla itself would
     * skip the update, so do we. Suppressing a broad thing to get one effect takes a small visual thing with it, and
     * the small thing is the one nobody connects back to the suppression.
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

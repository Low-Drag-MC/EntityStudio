package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.control.PlayerInputSampler;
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
        if (PlayerInputSampler.isDrivingLocalPlayer()) {
            callback.setReturnValue(false);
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
        if (!PlayerInputSampler.isDrivingLocalPlayer()
                || Minecraft.getInstance().getCameraEntity() != self) {
            return;
        }
        self.yBobO = self.yBob;
        self.xBobO = self.xBob;
        self.xBob += (self.getXRot() - self.xBob) * 0.5F;
        self.yBob += (self.getYRot() - self.yBob) * 0.5F;
    }
}

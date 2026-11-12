package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.input.ClientMouse;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>Takes the last line of {@code MouseHandler.turnPlayer}, and only that.</b>
 *
 * <p>That method is where Minecraft keeps everything it knows about a mouse:
 *
 * <pre>
 * d4 = (sensitivity * 0.6 + 0.2)^3 * 8      the sensitivity curve
 * cinematic ? smoothTurnX/Y : ...           cinematic camera smoothing
 * scoping   ? * d3 (no * 8)                 the spyglass
 * invertYMouse ? -1                         inverted Y
 * tutorial.onMouse(d0, d1)                  the tutorial's mouse hints
 * player.turn(d0, d1 * i)                   <-- only this is taken
 * </pre>
 *
 * <p>⚠️ <b>Every previous version of this idea in this project suppressed a whole method and lost
 * something nobody could trace back.</b> Four times: the last one took away every push in the game.
 * The recorded antidote is to narrow the predicate to one thing, and this is that — the five lines
 * above still run, {@code tutorial.onMouse} still fires because it is <i>before</i> the turn, and
 * what changes is which object gets to apply the result.
 *
 * <p>⚠️ <b>And only while something is going to use it.</b> {@link ESInputRuntime#consumesMouse()}
 * is false unless an active context actually binds a mouse axis, so a player with no prefab — or
 * with one that never mentions the mouse — turns exactly as they always did. Cancelling
 * unconditionally would freeze the camera of every driven player whose author had not yet written a
 * look handler, which is a worse failure than the feature being absent.
 *
 * <p>{@code @WrapOperation} rather than {@code @Redirect}: a redirect owns the call site outright
 * and the second mod to want it fails to load. Wrapping composes.
 *
 * <p>⚠️ The target is {@code LocalPlayer.turn}, not {@code Entity.turn}. {@code turn} is declared on
 * {@code Entity}, but the receiver in {@code turnPlayer} is the {@code LocalPlayer} field, so that is
 * the owner the invocation carries — and a target naming the declaring class matches nothing.
 * Mixin's answer to that is {@code Scanned 0 target(s)}, which reads like the method is missing.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @WrapOperation(
            method = "turnPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void entitystudio$theMouseIsAnInputBeforeItIsATurn(
            LocalPlayer player, double yRot, double xRot, Operation<Void> original) {
        // ⚠️ Offered whether or not it is consumed. A script may want to react to the camera moving
        // without taking it over, and an author reading "mouse.x" while somebody else turns the
        // player should get the number, not a zero that looks like a still mouse.
        ClientMouse.offer(yRot, xRot);
        if (ESInputRuntime.get().consumesMouse()) {
            return; // the prefab's own look handling will apply it
        }
        // ⚠️ AFTER the offer, for the reason the offer's own note gives: a held camera is still a
        // moving mouse, and a script reading it should see the number. This is Unreal's check in
        // AddYawInput — the input is discarded at the moment it would have become a rotation, not
        // somewhere downstream — see ControllerComponent.setIgnoreLookInput. ⚠️ And the OTHER place
        // that check lives is ControllerComponent.addYawInput, for the prefab that consumes the
        // mouse itself and therefore never reaches this line at all.
        if (ESClientInput.isLocalLookIgnored()) {
            return;
        }
        original.call(player, yRot, xRot);
    }
}

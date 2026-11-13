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
 * Takes the last line of {@code MouseHandler.turnPlayer}, and only that. That method is where Minecraft keeps
 * everything it knows about a mouse:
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
 * <p>Earlier versions of this idea suppressed a whole method and lost something nobody could trace back (one took
 * away every push in the game). So the predicate is narrowed to one call: the lines above still run,
 * {@code tutorial.onMouse} still fires because it comes before the turn, and only which object applies the result
 * changes.
 *
 * <p>And only while something is going to use it. {@link ESInputRuntime#consumesMouse()} is false unless an active
 * context binds a mouse axis, so a player with no prefab, or one that never mentions the mouse, turns as always.
 * Cancelling unconditionally would freeze the camera of every driven player whose author had not yet written a look
 * handler, a worse failure than the feature being absent.
 *
 * <p>{@code @WrapOperation} rather than {@code @Redirect}: a redirect owns the call site outright and the second mod to
 * want it fails to load. Wrapping composes.
 *
 * <p>The target is {@code LocalPlayer.turn}, not {@code Entity.turn}. {@code turn} is declared on {@code Entity}, but
 * the receiver in {@code turnPlayer} is the {@code LocalPlayer} field, so that is the owner the invocation carries, and
 * a target naming the declaring class matches nothing. Mixin then reports {@code Scanned 0 target(s)}, which reads like
 * the method is missing.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @WrapOperation(
            method = "turnPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void entitystudio$theMouseIsAnInputBeforeItIsATurn(
            LocalPlayer player, double yRot, double xRot, Operation<Void> original) {
        // Offered whether or not it is consumed: a script may react to the camera moving without taking it over,
        // and an author reading "mouse.x" while something else turns the player should get the number, not a zero
        // that looks like a still mouse.
        ClientMouse.offer(yRot, xRot);
        if (ESInputRuntime.get().consumesMouse()) {
            return; // the prefab's own look handling will apply it
        }
        // After the offer, for the same reason: a held camera is still a moving mouse. This is Unreal's check in
        // AddYawInput, discarding the input where it would have become a rotation, not downstream
        // (ControllerComponent.setIgnoreLookInput). The other place that check lives is
        // ControllerComponent.addYawInput, for a prefab that consumes the mouse itself and never reaches this line.
        if (ESClientInput.isLocalLookIgnored()) {
            return;
        }
        original.call(player, yRot, xRot);
    }
}

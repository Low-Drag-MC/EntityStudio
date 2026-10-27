package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.runtime.ability.VanillaDamageBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>The hurt tilt, as the struck body says</b> — {@link VanillaRule#HURT_SHAKE}: Minecraft tilts the camera of
 * whoever is looked through as they are struck, by anything, scaled by the player's own Damage Tilt option; the body's
 * rule scales it once more. Read each frame of the tilt, so a rule an effect moves takes hold as soon as this client
 * hears of it.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    /** The player's Damage Tilt, as {@code bobHurt} reads it, times the camera body's rule. */
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Ljava/lang/Double;doubleValue()D"))
    private double entitystudio$tiltAsTheBodySays(double tilt) {
        return tilt * VanillaDamageBridge.factor(minecraft.getCameraEntity(), VanillaRule.HURT_SHAKE);
    }
}

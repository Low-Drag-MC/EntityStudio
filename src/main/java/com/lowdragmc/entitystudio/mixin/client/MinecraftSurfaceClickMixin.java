package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A left or middle click on a buildable collider (doc 83) is on its face, and the cell behind it is empty to the click
 * whatever is in it ({@code BuildableSurfaces.clicked}): a lever or a chest inside the model, against the inner face of
 * the wall clicked, is not broken or picked through it. Vanilla then does what it does for a click on air — the swing
 * and the cooldown of a miss.
 *
 * @implNote A mixin rather than NeoForge's click event: cancelled, the event cannot tell a press from a button held, so
 *     it either swings and puts out the hidden block's particles every tick while held or never swings at all.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftSurfaceClickMixin {

    @Shadow
    @Nullable
    public HitResult hitResult;

    @Shadow
    @Nullable
    public ClientLevel level;

    @WrapOperation(
            method = {"startAttack", "continueAttack", "pickBlock"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
    private boolean entitystudio$behindASurface(BlockState state, Operation<Boolean> original) {
        return original.call(state)
                || BuildableSurfaces.anywhere()
                        && level != null
                        && hitResult instanceof BlockHitResult hit
                        && BuildableSurfaces.clicked(level, hit.getBlockPos(), hit.getDirection(), hit.getLocation());
    }
}

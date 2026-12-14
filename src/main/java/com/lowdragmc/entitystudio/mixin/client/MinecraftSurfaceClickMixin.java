package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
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

    @Shadow
    @Nullable
    public MultiPlayerGameMode gameMode;

    @WrapOperation(
            method = {"startAttack", "pickBlock"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
    private boolean entitystudio$behindASurface(BlockState state, Operation<Boolean> original) {
        return original.call(state) || onASurface();
    }

    /**
     * The button held from a block onto a surface stops breaking the block, as vanilla stops when the crosshair leaves
     * it for the sky; it would otherwise go on cracking on the server and pick up where it was when looked back at.
     */
    @WrapOperation(
            method = "continueAttack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"))
    private boolean entitystudio$heldOntoASurface(BlockState state, Operation<Boolean> original) {
        boolean surface = onASurface();
        if (surface && gameMode != null && gameMode.isDestroying()) {
            gameMode.stopDestroyBlock();
        }
        return original.call(state) || surface;
    }

    private boolean onASurface() {
        return BuildableSurfaces.anywhere()
                && level != null
                && hitResult instanceof BlockHitResult hit
                && BuildableSurfaces.clicked(level, hit.getBlockPos(), hit.getDirection(), hit.getLocation());
    }
}

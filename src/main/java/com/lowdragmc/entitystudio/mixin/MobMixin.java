package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.JumpControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A host {@link Mob}'s vanilla AI, held back while something else has the say:
 *
 * <ul>
 *   <li>a mounted prefab that asks for
 *       {@link com.lowdragmc.entitystudio.runtime.entity.ESMountFlags#SUPPRESS_HOST_AI}, or a body the standard rules
 *       hold still — neither moving nor attacking ({@link VanillaActions#heldStill}): the whole
 *       {@code Mob.serverAiStep()} is skipped — sensing, both goal selectors, navigation, {@code customServerAiStep()}
 *       (a {@code Brain}'s tick) and the three controls — without writing vanilla's {@code NoAI} flag, so the mob
 *       comes back as it was;</li>
 *   <li>a body that only may not move ({@link VanillaActions#movementStopped}): its goals and brain run — it turns,
 *       and strikes what is in reach — but navigation and the move and jump controls do not, and the movement input
 *       is emptied after them. Skipping the move control and not only emptying the input, because a flying mob's
 *       moves the body itself; and its velocity is put back as the step found it, because a goal or a brain can too
 *       (a spider's leap, a goat's long jump, a blaze rising). A push or a launch from outside lands outside this
 *       step and still moves it;</li>
 *   <li>a body that only may not attack: its AI runs whole, and what its goals set going that the step cannot take
 *       back otherwise is held back after it ({@link VanillaActions#holdBack} — a creeper's fuse).</li>
 * </ul>
 *
 * <p>The movement inputs ({@code zza}/{@code xxa}/{@code yya}/{@code jumping}) are emptied either way: a mob left with
 * last tick's input would coast on it. The path is dropped only for a mount taking the body over. A body the rules hold
 * keeps it, unwalked: a melee goal reads a path gone as its target lost, stops, and starts again with its attack
 * cooldown at nothing — a rooted zombie dropping its path every tick struck every other tick.
 *
 * <p>And keeps the sun off the undead under a model's roof.
 */
@Mixin(Mob.class)
public abstract class MobMixin {

    /** Whether this tick's AI step runs with the body's own movement held: decided once, at the head. */
    @Unique
    private boolean entitystudio$rooted;

    /** The velocity a rooted step started with, given back at its tail. */
    @Unique
    private Vec3 entitystudio$rootedVelocity = Vec3.ZERO;

    /** Whether this tick's AI step runs with the body's attacks blocked and its movement free: held back at its tail. */
    @Unique
    private boolean entitystudio$disarmed;

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void entitystudio$suppressHostAi(CallbackInfo callback) {
        Mob self = (Mob) (Object) this;
        entitystudio$rooted = false;
        entitystudio$disarmed = false;
        ESMounts mounts = self.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts != null && mounts.suppressesHostAi()) {
            entitystudio$emptyInput(self);
            if (!self.getNavigation().isDone()) {
                self.getNavigation().stop();
            }
            callback.cancel();
            return;
        }
        int held = VanillaActions.held(self);
        boolean attackBlocked = (held & VanillaActions.ATTACK_BLOCKED) != 0;
        if ((held & VanillaActions.MOVEMENT_STOPPED) == 0) {
            entitystudio$disarmed = attackBlocked;
            return;
        }
        entitystudio$emptyInput(self);
        if (attackBlocked) {
            VanillaActions.holdBack(self);
            callback.cancel();
            return;
        }
        entitystudio$rooted = true;
        entitystudio$rootedVelocity = self.getDeltaMovement();
    }

    @WrapWithCondition(
            method = "serverAiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;tick()V"))
    private boolean entitystudio$navigateUnlessRooted(PathNavigation navigation) {
        return !entitystudio$rooted;
    }

    @WrapWithCondition(
            method = "serverAiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/control/MoveControl;tick()V"))
    private boolean entitystudio$moveUnlessRooted(MoveControl control) {
        return !entitystudio$rooted;
    }

    @WrapWithCondition(
            method = "serverAiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/control/JumpControl;tick()V"))
    private boolean entitystudio$jumpUnlessRooted(JumpControl control) {
        return !entitystudio$rooted;
    }

    @Inject(method = "serverAiStep", at = @At("TAIL"))
    private void entitystudio$holdAfterStep(CallbackInfo callback) {
        Mob self = (Mob) (Object) this;
        if (entitystudio$rooted) {
            entitystudio$emptyInput(self);
            self.setDeltaMovement(entitystudio$rootedVelocity);
            entitystudio$rooted = false;
        }
        if (entitystudio$disarmed) {
            VanillaActions.holdBack(self);
            entitystudio$disarmed = false;
        }
    }

    @Unique
    private static void entitystudio$emptyInput(Mob self) {
        self.setZza(0.0F);
        self.setXxa(0.0F);
        self.setYya(0.0F);
        self.setJumping(false);
    }

    /** No sun burns the undead under a model's roof ({@link WeatherRoofs}, doc 83 §13), as under a block's. */
    @WrapOperation(
            method = "isSunBurnTick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/Level;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean entitystudio$notUnderARoof(Level level, BlockPos eyes, Operation<Boolean> original) {
        return original.call(level, eyes) && !WeatherRoofs.covers(level, eyes);
    }
}

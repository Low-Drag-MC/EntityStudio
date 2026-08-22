package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Turns off vanilla's velocity integrator for a body an EntityStudio mover is driving.
 *
 * <p>{@code LivingEntity.travel} is the whole of vanilla's movement: gravity, drag, water and lava
 * physics, elytra, the walk speed attribute, and the {@code move(MoverType.SELF, …)} that applies
 * the result. Our solver produces the same kind of answer and applies it through the same
 * {@code move}, so with both running the body is integrated twice.
 *
 * <p><b>Cancelling both sides is required, not symmetric politeness.</b> On the client the local
 * player runs {@code travel} from {@code aiStep}. On the server it is less obvious:
 * {@code ServerPlayer.tick()} does <i>not</i> call {@code super.tick()} — the {@code LivingEntity}
 * chain runs from {@code doTick()}, which the connection tick calls, after the level tick where our
 * mover ran. So the server would simulate the player with our solver, then integrate it again with
 * vanilla's, and the second one would be what {@code ServerEntity} broadcasts as the velocity.
 *
 * <p><b>{@code calculateEntityAnimation} is kept.</b> It sits at the tail of {@code travel},
 * <i>outside</i> the {@code isControlledByLocalInstance()} block, and it is what drives
 * {@code walkAnimation} — the limb swing every vanilla renderer reads. Cancelling the method
 * wholesale froze the arms and legs of a body that was plainly running, and only for mounts that do
 * not replace the vanilla model, so it would have been found late and blamed on the animation
 * system.
 *
 * <h2>What this gives up</h2>
 *
 * <p>Everything else in {@code travel}, for driven bodies only: <b>elytra flight</b>, levitation,
 * slow-falling, dolphin's grace, the water-movement-efficiency attribute, and the block-slipperiness
 * curve. Those are vanilla movement features and this is a movement replacement — a mode that wants
 * them implements them, which is what {@code SwimmingMode} already did for water. Said out loud
 * because "elytra stopped working" is otherwise a bug report with no obvious cause.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow
    public abstract void calculateEntityAnimation(boolean includeHeight);

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void entitystudio$suppressVanillaIntegrator(Vec3 travelVector, CallbackInfo callback) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!DrivenEntities.isDriven(self)) {
            return;
        }
        calculateEntityAnimation(self instanceof FlyingAnimal);
        callback.cancel();
    }
}

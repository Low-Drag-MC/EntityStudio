package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>A tamed animal on a team of ours answers by it</b> (doc 52 §4.19.21): vanilla's tamed animal answers the allies
 * question by its owner and never reaches {@code Entity.isAlliedTo} ({@code TamableAnimal.java:218-230}), so a wolf put on
 * a team, its owner on none, went for its own teammates — every bite refused. Where both are on a team of ours, ours is
 * the answer, as {@code EntityMixin}'s; otherwise the owner's word stands.
 */
@Mixin(TamableAnimal.class)
public abstract class TamableAnimalMixin {

    @Inject(method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void entitystudio$teamFirst(Entity other, CallbackInfoReturnable<Boolean> callback) {
        Boolean ours = Teams.alliedByTeams((Entity) (Object) this, other);
        if (ours != null) {
            callback.setReturnValue(ours);
        }
    }
}

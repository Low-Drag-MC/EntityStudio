package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.AbstractIllager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>An illager on a team of ours answers by it</b> (doc 52 §4.19.21): vanilla makes every illager an ally of every
 * illager-friendly mob when neither is on a scoreboard team ({@code AbstractIllager.java:35-41}), so two put on teams of
 * ours that are enemies would still have left each other alone. Where both are on a team of ours, ours is the answer, as
 * {@code EntityMixin}'s; otherwise vanilla's kinship stands.
 */
@Mixin(AbstractIllager.class)
public abstract class AbstractIllagerMixin {

    @Inject(method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void entitystudio$teamFirst(Entity other, CallbackInfoReturnable<Boolean> callback) {
        Boolean ours = Teams.alliedByTeams((Entity) (Object) this, other);
        if (ours != null) {
            callback.setReturnValue(ours);
        }
    }
}

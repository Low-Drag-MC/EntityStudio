package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Illusioner;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The box an entity carrying prefabs is culled by is round what they draw, for any mod that culls by it
 * ({@link RenderBounds#boxForCulling}): by its own, a dragon whose body is behind a pillar loses the wings beside it.
 * Each class that answers without its super.
 */
@Mixin({Entity.class, LivingEntity.class, Display.class, AbstractMinecart.class, Illusioner.class})
public abstract class CullingBoxMixin {

    @ModifyReturnValue(method = "getBoundingBoxForCulling", at = @At("RETURN"))
    private AABB entitystudio$roundWhatItDraws(AABB own) {
        return RenderBounds.boxForCulling((Entity) (Object) this, own);
    }
}

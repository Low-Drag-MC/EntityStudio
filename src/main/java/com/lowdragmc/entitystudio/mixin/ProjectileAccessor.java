package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Whether a projectile has left its shooter: until then vanilla hits nothing riding with the shooter
 * ({@code Projectile.canHitEntity}), and a buildable surface on that ride is passed through the same way.
 */
@Mixin(Projectile.class)
public interface ProjectileAccessor {

    @Accessor("leftOwner")
    boolean entitystudio$leftOwner();
}

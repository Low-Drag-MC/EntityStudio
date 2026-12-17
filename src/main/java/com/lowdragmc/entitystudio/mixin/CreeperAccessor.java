package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A creeper's fuse, which a crowd control interrupts back to nothing ({@code VanillaActions.cancel}): private, and
 * nothing public sets it — turning the fuse round only lets it burn back down a tick at a time, so a short stagger
 * landed on a creeper about to blow would leave it most of the way there.
 */
@Mixin(Creeper.class)
public interface CreeperAccessor {

    @Accessor("swell")
    int entitystudio$swell();

    @Accessor("swell")
    void entitystudio$setSwell(int swell);

    @Accessor("oldSwell")
    void entitystudio$setOldSwell(int oldSwell);
}

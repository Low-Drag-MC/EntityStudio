package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * <b>A trapdoor's block set, which says whether a hand opens it</b> — {@code TrapDoorBlock.getType()} is
 * protected, and navigation needs to tell an iron trapdoor from a wooden one the way it tells doors apart.
 */
@Mixin(TrapDoorBlock.class)
public interface TrapDoorBlockAccessor {

    @Accessor("type")
    BlockSetType entitystudio$type();
}

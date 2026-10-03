package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.navigation.NavStateInfo;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** <b>Room on every block state for what it means to navigation</b> — see {@link NavStateInfo}. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateNavMixin implements NavStateInfo {

    @Unique
    private long entitystudio$navInfo;

    @Override
    public long entitystudio$navInfo() {
        return entitystudio$navInfo;
    }

    @Override
    public void entitystudio$setNavInfo(long info) {
        this.entitystudio$navInfo = info;
    }
}

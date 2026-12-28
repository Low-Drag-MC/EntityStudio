package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An item's age, which is how far it has turned: counted in its own tick alone, which what stands for one from afar gets not. */
@Mixin(ItemEntity.class)
public interface ItemEntityAccessor {

    @Accessor("age")
    void entitystudio$setAge(int age);
}

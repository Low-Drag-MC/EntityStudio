package com.lowdragmc.entitystudio.mixin;

import java.util.function.Predicate;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Opens {@code EntityType.trackDeltasSupplier} for writing.
 *
 * <p>NeoForge already made it a supplier rather than a constant (the extension point) but left the field
 * {@code final} and set only from {@code EntityType.Builder}, and {@code PLAYER} is built by vanilla. So the only way
 * to change it for a type somebody else registered is to write the field, which is what {@code @Mutable} is for.
 *
 * <p>An accessor rather than an injection into {@code trackDeltas()}, which {@code ChunkMap} asks for every entity it
 * starts tracking: an injection would be a branch there forever in exchange for a decision made once at startup. See
 * {@code ESPlayerVelocity} for what is written and why.
 */
@Mixin(EntityType.class)
public interface EntityTypeAccessor {

    @Mutable
    @Accessor("trackDeltasSupplier")
    void entitystudio$setTrackDeltasSupplier(Predicate<EntityType<?>> supplier);
}

package com.lowdragmc.entitystudio.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The level's table of part entities, so parts can be added after the entity arrived.
 *
 * <p>NeoForge's multipart support is otherwise complete: a {@link PartEntity} base class, the
 * {@code isMultipartEntity()/getParts()} pair on every entity, the level scanning parts inside {@code getEntities},
 * and {@code getEntity(int)} resolving their ids. What it lacks is dynamic membership: the level fills this table once,
 * in {@code onTrackingStart}, from whatever {@code getParts()} answered when the entity entered the world. Right for
 * an ender dragon, which knows its eight parts in its constructor; wrong for a prefab, mounted some ticks after the
 * entity was added and with colliders an author can add and remove while the game runs.
 *
 * <p>So the table is edited directly: the same map the level itself edits, on the same thread, and the entries are
 * removed by the same lifecycle that created them.
 */
@Mixin(ServerLevel.class)
public interface ServerLevelPartsAccessor {

    @Accessor("dragonParts")
    Int2ObjectMap<PartEntity<?>> entitystudio$parts();
}

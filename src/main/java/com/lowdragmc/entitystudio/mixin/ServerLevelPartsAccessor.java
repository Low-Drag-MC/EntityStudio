package com.lowdragmc.entitystudio.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * <b>The level's table of part entities, so parts can be added after the entity arrived.</b>
 *
 * <h2>⚠️ Why an accessor is needed at all</h2>
 *
 * <p>NeoForge's multipart support is real and complete — a {@link PartEntity} base class, the
 * {@code isMultipartEntity()/getParts()} pair on every entity, the level scanning its parts inside
 * {@code getEntities}, and {@code getEntity(int)} resolving their ids. What it does not have is
 * <b>dynamic membership</b>: the level fills this table once, in {@code onTrackingStart}, from
 * whatever {@code getParts()} answered at the moment the entity entered the world
 * ({@code ServerLevel.java:1784}).
 *
 * <p>That is exactly right for the thing it was written for — an ender dragon knows its eight parts
 * in its constructor. It is exactly wrong for a prefab, which is mounted onto an entity some ticks
 * <i>after</i> that entity was added, and whose colliders an author can add and remove while the
 * game is running. By then the table has already been filled with nothing.
 *
 * <p>So the table is edited directly. It is the same map the level itself edits, on the same thread,
 * and the entries are removed by the same lifecycle that created them.
 */
@Mixin(ServerLevel.class)
public interface ServerLevelPartsAccessor {

    @Accessor("dragonParts")
    Int2ObjectMap<PartEntity<?>> entitystudio$parts();
}

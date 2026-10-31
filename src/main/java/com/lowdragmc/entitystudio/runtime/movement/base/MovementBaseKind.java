package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A kind of thing a body can stand on and be carried by</b> — an entity, a MineBox3D rigid body, another mod's ship.
 * Registered by id in {@link MovementBaseKinds}; adding one takes no change to EntityStudio.
 */
public interface MovementBaseKind {

    ResourceLocation id();

    /**
     * Offers whatever of this kind the body is standing on to {@code search} — asked only of a body that is standing
     * on something. Offers by key rather than by handle, so finding the same base tick after tick allocates nothing.
     */
    void find(BaseSearch search);

    /** The base {@code key} and {@code part} name in {@code level}, or null when it is not there or cannot be stood on. */
    @Nullable
    MovementBase resolve(Level level, long key, int part);

    /** What {@code key} and {@code part} name, for a reader — the debugger. */
    default String describe(Level level, long key, int part) {
        return id() + " #" + key + (part < 0 ? "" : " part " + part);
    }

    /** The entity {@code base} is, or is part of — Unreal's base component's owner — or null when it is no entity's. */
    @Nullable
    default Entity entityOf(MovementBase base) {
        return null;
    }
}

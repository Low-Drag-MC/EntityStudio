package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>How far behind its own simulation a drawn body is</b>, for whatever is about to draw it.
 *
 * <p>The reading itself belongs to {@code MovementComponent}; this is only the place the renderer
 * asks from, and the reason it exists is the cache below.
 *
 * <h2>⚠️ Asked three times per entity per frame, answered once</h2>
 *
 * <p>{@code EntityRenderDispatcherMixin} adjusts the three coordinates separately — a
 * {@code @ModifyVariable} handles one at a time — so the same question arrives three times in a row
 * about the same entity. Looking the mover up three times would be three map probes per entity per
 * frame for a value that cannot have changed between them: nothing ticks in the middle of a render
 * call.
 *
 * <p>⚠️ One entry, not a map. The three calls are consecutive by construction, so a single slot
 * catches every repeat, and a map would add its own probe to save one.
 *
 * <p>⚠️⚠️ Keyed on the entity <b>and</b> the partial tick. The same entity really is asked again on
 * the next frame, with a partial tick that has moved, and an answer cached on identity alone would
 * freeze the smoothing at whatever the first frame computed.
 */
public final class MoverVisualOffset {

    private static Entity lastEntity;
    private static float lastPartialTicks = Float.NaN;
    private static Vec3 lastOffset = Vec3.ZERO;

    private MoverVisualOffset() {
    }

    /**
     * The offset to add to a body's drawn position, or {@link Vec3#ZERO}.
     *
     * <p>⚠️ Zero for everything without a mover, which is every entity in the world bar a handful —
     * and the first check is the one that answers for them, so the common case is a single map
     * probe that misses.
     */
    public static Vec3 of(Entity entity, float partialTicks) {
        if (entity == lastEntity && partialTicks == lastPartialTicks) {
            return lastOffset;
        }
        MovementComponent mover = ESEntityRuntime.mover(entity);
        Vec3 offset = mover == null ? Vec3.ZERO : mover.visualOffset(partialTicks);
        lastEntity = entity;
        lastPartialTicks = partialTicks;
        lastOffset = offset;
        return offset;
    }

    /**
     * Drops the cached entry.
     *
     * <p>⚠️ For tests, and for one real reason: the slot holds a strong reference to whatever was
     * drawn last, so a level that unloads would otherwise keep one entity alive until the next
     * frame draws something else. One entity for one frame is not a leak worth machinery, but it is
     * worth a way to say so.
     */
    public static void forget() {
        lastEntity = null;
        lastPartialTicks = Float.NaN;
        lastOffset = Vec3.ZERO;
    }
}

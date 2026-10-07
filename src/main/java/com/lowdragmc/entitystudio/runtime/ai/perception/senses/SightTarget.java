package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A body that says for itself whether it is seen</b> — Unreal's {@code IAISightTargetInterface::CanBeSeenFrom}
 * ({@code AISightTargetInterface.h:19-54}): a component on the body that implements this is asked instead of sight's
 * own look ({@link SightSense#defaultCanBeSeenFrom}) once the body is within the listener's cone. It may look from as
 * many places as it likes — each look counts against sight's budget — and say how strongly it is seen.
 *
 * <p>Unreal's may also answer "pending" and finish on an asynchronous trace; a look here is a few microseconds on the
 * server thread, and there is no pending.
 */
public interface SightTarget {

    /**
     * Where it is looked at from.
     *
     * @param observerLocation the listener's eyes
     * @param observer         the listener's body, which no look should take for a wall
     * @param wasVisible       whether this listener saw it the last time it looked
     */
    record Context(Vec3 observerLocation, @Nullable Entity observer, boolean wasVisible) {
    }

    /**
     * What it says.
     *
     * @param visible      whether it is seen
     * @param seenLocation where it was seen, when it was; null for the last place it was seen
     * @param strength     how strongly — sight's own is 1
     * @param checks       how many looks it made, which sight's budget pays for
     */
    record Result(boolean visible, @Nullable Vec3 seenLocation, float strength, int checks) {

        public static Result notVisible(int checks) {
            return new Result(false, null, 0f, checks);
        }
    }

    Result canBeSeenFrom(Context context);
}

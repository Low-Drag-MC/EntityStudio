package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * An entity moved between its own ticks as if it had moved in the last one: put where its body is once the level's
 * physics has stepped it (doc 61 §3.15).
 *
 * <p>Minecraft takes the old position ({@code xo}, {@code xOld}) as each tick starts: the drawing goes from there to
 * where the entity is, and the tick reads its move as the difference. Moved between ticks, the next tick would take the
 * old position where the move ended and read no move. So the tick's start puts back where the move set out from
 * ({@link #tickStarts}), unless something has put the entity elsewhere since, and the drawing gets its old position back
 * before the next move ({@link #drawnFrom}).
 *
 * <p>Passengers are seated again where it now is. Their old position is not put back: Minecraft seats a passenger after
 * the passenger's own tick ({@code Entity.rideTick}), so that tick reads no move of the seat either way.
 */
public final class MovedBetweenTicks {

    /** On the client, what this tick's starts put back: given the drawing's old position back at the tick's end. */
    private static final List<Entity> PUT_BACK_ON_THE_CLIENT = new ArrayList<>();

    /** Where the last move set out from, and where it ended. */
    private double fromX, fromY, fromZ, toX, toY, toZ;
    /** The moves since its mover last counted them ({@link #takeMoved}), and the level they were in. */
    private double movedX, movedY, movedZ;

    @Nullable
    private Level movedIn;

    private boolean pending;
    /** The old position is {@code from}, the tick's reads', rather than {@code to}, the drawing's. */
    private boolean putBack;

    private MovedBetweenTicks() {}

    /** Before {@code entity} is moved between its ticks. */
    public static void begin(Entity entity) {
        IESEntity studio = IESEntity.of(entity);
        MovedBetweenTicks moved = studio.esMovedBetweenTicks();
        if (moved == null) {
            moved = new MovedBetweenTicks();
            studio.esSetMovedBetweenTicks(moved);
        }
        drawnFrom(entity);
        moved.fromX = entity.getX();
        moved.fromY = entity.getY();
        moved.fromZ = entity.getZ();
    }

    /** After it was moved: kept for its next tick, and its passengers seated where it now is. */
    public static void end(Entity entity) {
        MovedBetweenTicks moved = IESEntity.of(entity).esMovedBetweenTicks();
        if (moved == null) {
            return;
        }
        moved.toX = entity.getX();
        moved.toY = entity.getY();
        moved.toZ = entity.getZ();
        if (moved.movedIn != entity.level()) {
            moved.movedIn = entity.level();
            moved.movedX = moved.movedY = moved.movedZ = 0;
        }
        moved.movedX += moved.toX - moved.fromX;
        moved.movedY += moved.toY - moved.fromY;
        moved.movedZ += moved.toZ - moved.fromZ;
        moved.pending = true;
        seatPassengers(entity);
    }

    /**
     * {@code entity}'s tick starts, right after Minecraft took its old position ({@code EntityTickEvent.Pre}): moved
     * since the last start and still where it was put, it gets back the old position the move set out from. Anywhere
     * else, something has put it there since (a teleport), and Minecraft's own old position stands.
     */
    public static void tickStarts(Entity entity) {
        MovedBetweenTicks moved = IESEntity.of(entity).esMovedBetweenTicks();
        if (moved == null) {
            return;
        }
        moved.putBack = false;
        if (!moved.pending) {
            return;
        }
        moved.pending = false;
        if (entity.getX() == moved.toX && entity.getY() == moved.toY && entity.getZ() == moved.toZ) {
            putBack(entity, moved);
        }
    }

    /**
     * {@code entity}'s body was run again since its tick started, the entity put where that left it inside the tick and
     * the jump measured for the drawing ({@code noteVisualDisplacement}, which may have taken the old position there):
     * the rest of the tick reads {@code dx, dy, dz}, the move it read before, and the drawing keeps the old position it
     * has now.
     */
    public static void readAsBefore(Entity entity, double dx, double dy, double dz) {
        MovedBetweenTicks moved = IESEntity.of(entity).esMovedBetweenTicks();
        if (moved == null) {
            return; // never moved between ticks: its old position is Minecraft's
        }
        moved.toX = entity.xo;
        moved.toY = entity.yo;
        moved.toZ = entity.zo;
        moved.fromX = entity.getX() - dx;
        moved.fromY = entity.getY() - dy;
        moved.fromZ = entity.getZ() - dz;
        putBack(entity, moved);
    }

    /**
     * How far {@code entity} was moved between ticks since this was last asked, for its mover to count as its own move:
     * a server player's walk, fall and chunk. Kept across ticks its mover did not run.
     */
    public static Vec3 takeMoved(Entity entity) {
        MovedBetweenTicks moved = IESEntity.of(entity).esMovedBetweenTicks();
        if (moved == null || (moved.movedX == 0 && moved.movedY == 0 && moved.movedZ == 0)) {
            return Vec3.ZERO;
        }
        // moved in another level: nothing of this one's walk or fall
        Vec3 taken = moved.movedIn == entity.level() ? new Vec3(moved.movedX, moved.movedY, moved.movedZ) : Vec3.ZERO;
        moved.movedX = moved.movedY = moved.movedZ = 0;
        return taken;
    }

    /**
     * The client's tick has ended, its physics stepped: one put back at its start and not moved again since (out of the
     * physics now) is drawn from where it was put.
     */
    public static void afterTheClientsTick() {
        for (Entity entity : PUT_BACK_ON_THE_CLIENT) {
            drawnFrom(entity);
        }
        PUT_BACK_ON_THE_CLIENT.clear();
    }

    /**
     * Its old position as the drawing has it again, where the tick's start found it, unless something has set another
     * since (a teleport). For the next move, and for a jump measured against the drawing.
     */
    public static void drawnFrom(Entity entity) {
        MovedBetweenTicks moved = IESEntity.of(entity).esMovedBetweenTicks();
        if (moved == null || !moved.putBack) {
            return;
        }
        moved.putBack = false;
        // each on its own: Minecraft sets xo without xOld in places (absMoveTo, an item's tick)
        if (entity.xo == moved.fromX && entity.yo == moved.fromY && entity.zo == moved.fromZ) {
            entity.xo = moved.toX;
            entity.yo = moved.toY;
            entity.zo = moved.toZ;
        }
        if (entity.xOld == moved.fromX && entity.yOld == moved.fromY && entity.zOld == moved.fromZ) {
            entity.xOld = moved.toX;
            entity.yOld = moved.toY;
            entity.zOld = moved.toZ;
        }
    }

    private static void putBack(Entity entity, MovedBetweenTicks moved) {
        setOld(entity, moved.fromX, moved.fromY, moved.fromZ);
        if (!moved.putBack && entity.level().isClientSide()) {
            PUT_BACK_ON_THE_CLIENT.add(entity);
        }
        moved.putBack = true;
    }

    private static void seatPassengers(Entity vehicle) {
        for (Entity passenger : vehicle.getPassengers()) {
            try {
                vehicle.positionRider(passenger);
            } catch (RuntimeException e) {
                // anybody's code, run here out of the riders' tick: one that throws keeps its seat from its own
                WarnOnce.warn(
                        "seated-between-ticks:" + vehicle.getType(),
                        e,
                        "seating {} on {} after the physics steps threw",
                        passenger,
                        vehicle);
                continue;
            }
            seatPassengers(passenger);
        }
    }

    private static void setOld(Entity entity, double x, double y, double z) {
        entity.xo = x;
        entity.yo = y;
        entity.zo = z;
        entity.xOld = x;
        entity.yOld = y;
        entity.zOld = z;
    }
}

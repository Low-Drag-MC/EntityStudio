package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * One body asking every kind what it stands on, along its own down: the nearest offer wins. One per mover, reused
 * every tick.
 */
public final class BaseSearch {

    /** How far below the feet something may be and still be stood on. */
    public static final double REACH = 0.08;

    private Entity body;
    private Vector3fc up;

    @Nullable
    private MovementBase current;

    @Nullable
    private MovementBaseKind bestKind;

    private long bestKey;
    private int bestPart;
    private double bestGap;

    /** The world axis nearest the body's up, and which way along it up is: a box body stands along one of them. */
    private int axis;

    private boolean upPositive;
    private boolean movedByMinecraft;
    private AABB box;
    private AABB feet;
    private final List<Entity> entities = new ArrayList<>();

    /**
     * Asks every kind; {@code current}, the base the body is already on, is handed back when it is found again.
     *
     * @param up the body's up — on a wall or a ceiling, what it stands on is that way down
     * @param sweptHere whether its last move was swept by {@code OrientedMover} ({@link #movedByMinecraft})
     */
    @Nullable
    public MovementBase run(Entity body, Vector3fc up, boolean sweptHere, @Nullable MovementBase current) {
        this.body = body;
        this.up = up;
        this.current = current;
        bestKind = null;
        movedByMinecraft = !sweptHere && MovementUtils.isWorldUp(up);
        float ax = Math.abs(up.x()), ay = Math.abs(up.y()), az = Math.abs(up.z());
        axis = ay >= ax && ay >= az ? 1 : ax >= az ? 0 : 2;
        upPositive = (axis == 0 ? up.x() : axis == 1 ? up.y() : up.z()) >= 0;
        box = body.getBoundingBox();
        double sole = sole(box);
        feet = slab(box, upPositive ? sole - REACH : sole, upPositive ? sole : sole + REACH);
        MovementBaseKinds.findAll(this);
        MovementBase found = take();
        this.body = null;
        this.current = null;
        entities.clear();
        return found;
    }

    public Entity body() {
        return body;
    }

    /** The base it stood on until now, or null. */
    @Nullable
    public MovementBase current() {
        return current;
    }

    /** The body's up: what it stands on is that way down. */
    public Vector3fc up() {
        return up;
    }

    /**
     * Whether {@code Entity.move} made the body's last move, so that what it kept about where that ended holds. A body
     * that does not stand exactly the world's way up, or is beside a ship, is moved by its mover's own sweep
     * ({@code OrientedMover}) instead.
     */
    public boolean movedByMinecraft() {
        return movedByMinecraft;
    }

    /** Just under the body's feet along its down, as deep as {@link #REACH}, as wide as the body. */
    public AABB feet() {
        return feet;
    }

    /** Reused for a kind's entity query — cleared when the search ends. */
    public List<Entity> entities() {
        entities.clear();
        return entities;
    }

    /**
     * How far below the feet {@code other}'s top is, along the body's down — 0 when the body has sunk into it — or
     * a negative number when it is not under the feet at all.
     */
    public double gapTo(AABB other) {
        if (!other.intersects(feet)) {
            return -1;
        }
        double sole = sole(box);
        return Math.max(0.0, upPositive ? sole - max(other) : min(other) - sole);
    }

    /**
     * A base {@code gap} blocks below the feet. The nearest wins; a tie keeps the one the body is already on, so a body
     * standing across two does not flicker between them.
     */
    public void offer(MovementBaseKind kind, long key, int part, double gap) {
        if (gap < 0) {
            return;
        }
        if (bestKind == null || gap < bestGap || (gap == bestGap && isCurrent(kind, key, part))) {
            bestKind = kind;
            bestKey = key;
            bestPart = part;
            bestGap = gap;
        }
    }

    /** The winner as a live base: the one the body is already on when it won again, so nothing is allocated. */
    @Nullable
    private MovementBase take() {
        if (bestKind == null) {
            return null;
        }
        if (isCurrent(bestKind, bestKey, bestPart) && current.isValidBase()) {
            return current;
        }
        return bestKind.resolve(body.level(), bestKey, bestPart);
    }

    private boolean isCurrent(MovementBaseKind kind, long key, int part) {
        return current != null
                && current.key() == key
                && current.part() == part
                && current.kind() == MovementBaseKinds.indexOf(kind);
    }

    /** Where the feet are along the axis: the box's face toward down. */
    private double sole(AABB of) {
        return upPositive ? min(of) : max(of);
    }

    private double min(AABB of) {
        return axis == 0 ? of.minX : axis == 1 ? of.minY : of.minZ;
    }

    private double max(AABB of) {
        return axis == 0 ? of.maxX : axis == 1 ? of.maxY : of.maxZ;
    }

    private AABB slab(AABB of, double from, double to) {
        return switch (axis) {
            case 0 -> new AABB(from, of.minY, of.minZ, to, of.maxY, of.maxZ);
            case 1 -> new AABB(of.minX, from, of.minZ, of.maxX, to, of.maxZ);
            default -> new AABB(of.minX, of.minY, from, of.maxX, of.maxY, to);
        };
    }
}

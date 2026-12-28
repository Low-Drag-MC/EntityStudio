package com.lowdragmc.entitystudio.runtime.ship;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.collision.LoadedBlocks;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodies;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A body nothing moves, put on a ship: it stays where it was put among the ship's blocks and goes and turns with them. A
 * body a mover moves stands on the ship instead ({@code ShipBaseKind}), and a rigid body is the physics' own.
 *
 * <p>The server decides which ship ({@link #board}) and says so ({@link Seat}); each end places the body on its own copy
 * of the ship, every tick after the ships have moved, so the two never slide against each other on the screen.
 */
public final class ShipCargo {

    /** Where a body is on a ship, as it is sent. */
    public record Seat(long ship, Vector3f at, Quaternionf turn) {

        /** On none. */
        public static final Seat NONE = new Seat(ChunkPos.INVALID_CHUNK_POS, new Vector3f(), new Quaternionf());

        boolean taken() {
            return ship != ChunkPos.INVALID_CHUNK_POS;
        }
    }

    /** How near a block of a ship a body stands to be on it, in blocks. */
    private static final double TOUCHING = 0.15;
    /** How fast a ship may go for a body it comes to touch to be taken along: at most this, in blocks a tick. */
    private static final double AT_REST = 0.05;
    /** How often a body that is on none looks for one, in ticks. */
    private static final int LOOKS = 10;
    /** How far outside its ship a body may be moved and still be on it, in blocks. */
    private static final double OVERBOARD = 2.0;
    /** How far round itself a body loaded before its ship looks for it. */
    private static final double SEARCH = 16.0;
    /** How far from where it was saved a body may be and still be the one that was, in blocks. */
    private static final double SAME_PLACE = 1.0E-3;

    private static final String TAG = "es_ship";

    private final StudioEntity body;

    /** The ship it is on, or was saved on and which has not loaded yet; null for none. The server's. */
    @Nullable
    private UUID ship;

    /** Where in the world it was when it was saved, while its ship has not loaded. */
    private Vec3 savedAt = Vec3.ZERO;

    /** How it is placed: the ship's number, and where and which way among its blocks. */
    private long key;

    private final Vector3d at = new Vector3d();
    private final Quaterniond turn = new Quaterniond();

    /** Whether its ship has placed it, and the place, the yaw and the turn it was last given. */
    private boolean placed;

    private Vec3 placedAt = Vec3.ZERO;
    private float placedYaw;
    private final Quaternionf world = new Quaternionf();
    private final Quaternionf worldBefore = new Quaternionf();

    /** Where the server last said it is while its ship placed it, on a client: what is true once it is off. */
    @Nullable
    private Vec3 told;

    private float toldYaw;
    private float toldPitch;

    public ShipCargo(StudioEntity body) {
        this.body = body;
    }

    /** Whether a ship places it. */
    public boolean aboard() {
        return placed;
    }

    /** How it is turned in the world, {@code partialTick} of the way through this tick; while {@link #aboard}. */
    public Quaternionf orientation(float partialTick, Quaternionf dest) {
        return worldBefore.slerp(world, partialTick, dest);
    }

    /** Once a tick, both ends: the ships have moved. */
    public void tick() {
        Level level = body.level();
        if (level.isClientSide) {
            follow(level);
            return;
        }
        if (!Ships.any()) {
            return;
        }
        if (body.esMovement() != null || body.isPassenger() || RigidBodies.drivesEntity(body)) {
            leave();
            return;
        }
        Ship on = ship == null || !placed ? null : Ships.of(level, key);
        if (on != null && on.id().equals(ship)) {
            if (!moved(on)) {
                leave();
                return;
            }
            place(on);
            return;
        }
        if (placed) {
            leave(); // its ship is gone: it stays where that left it
        } else if (ship != null && body.position().distanceToSqr(savedAt) > SAME_PLACE * SAME_PLACE) {
            leave(); // a copy put elsewhere, or moved since: what was saved is not about where it is now
        }
        board(level);
    }

    /**
     * Puts it on the ship whose blocks it was put against: on its first tick whatever that ship does; after that, one at
     * rest there only (what stood on the ground when the ground was made a ship of), not one flying by. Never off the
     * ground it stands on as well.
     */
    private void board(Level level) {
        boolean first = body.tickCount <= 1;
        if (!first && ship == null && (body.tickCount + body.getId()) % LOOKS != 0) {
            return;
        }
        Vec3 here = body.position();
        double near = ship == null ? TOUCHING : SEARCH;
        LoadedBlocks blocks = null;
        for (Ship each : Ships.near(level, new AABB(here, here).inflate(near))) {
            if (each.id().equals(ship)) {
                // saved aboard: where it was in it, wherever that is now
                key = each.key();
                at.add(corner(key));
                countedFromAnotherChunk(new LoadedBlocks(level), Ships.toBlocks(each.pose(), here));
                place(each);
                say();
                return;
            }
        }
        for (Ship each : Ships.near(level, new AABB(here, here).inflate(TOUCHING))) {
            Vec3 among = Ships.toBlocks(each.pose(), here);
            if (!first && here.distanceTo(Ships.toWorld(each.lastPose(), among)) > AT_REST) {
                continue;
            }
            if (blocks == null) {
                blocks = new LoadedBlocks(level);
            }
            if (touches(blocks, among) && !touches(blocks, here)) {
                put(each, among, inShip(each.pose(), body.esLocalOrientation(1f, new Quaternionf())));
                return;
            }
        }
    }

    /**
     * The chunk a ship is known by can be another of its chunks than the one the place was saved from: where that leaves
     * the body against no block, and whole chunks over, nearest {@code here}, is against one, that is where it was.
     */
    private void countedFromAnotherChunk(LoadedBlocks blocks, Vec3 here) {
        double x = at.x + Math.rint((here.x - at.x) / 16.0) * 16.0;
        double z = at.z + Math.rint((here.z - at.z) / 16.0) * 16.0;
        if ((x != at.x || z != at.z)
                && !touches(blocks, new Vec3(at.x, at.y, at.z))
                && touches(blocks, new Vec3(x, at.y, z))) {
            at.set(x, at.y, z);
        }
    }

    /** Puts it on {@code on}, at {@code among} its blocks and turned {@code within} it. */
    public void put(Ship on, Vec3 among, Quaterniond within) {
        ship = on.id();
        key = on.key();
        at.set(among.x, among.y, among.z);
        turn.set(within);
        place(on);
        say();
    }

    /**
     * What something other than its ship did to it since it was last placed: it is on the ship from there. Measured by
     * where the ship was then, so one moved a little each tick is still carried.
     *
     * @return whether it is still on the ship
     */
    private boolean moved(Ship on) {
        Vec3 here = body.position();
        boolean elsewhere = !here.equals(placedAt);
        boolean otherwise = body.getYRot() != placedYaw;
        if (!elsewhere && !otherwise) {
            return true;
        }
        if (elsewhere) {
            Vec3 among = Ships.toBlocks(on.lastPose(), here);
            if (!on.bounds().inflate(OVERBOARD).contains(Ships.toWorld(on.pose(), among))) {
                return false;
            }
            at.set(among.x, among.y, among.z);
        }
        if (otherwise) {
            world.set(Orientation.toQuaternion(body.getYRot(), 0f, 0f, new Quaternionf())
                    .mul(tilt(world)));
            turn.set(inShip(on.lastPose(), world));
        }
        say();
        return true;
    }

    /** It was given another tilt while a ship places it. */
    public void tilted(Quaternionf tilt) {
        if (!placed || body.level().isClientSide) {
            return;
        }
        Ship on = Ships.of(body.level(), key);
        if (on != null) {
            world.set(Orientation.toQuaternion(body.getYRot(), 0f, 0f, new Quaternionf())
                    .mul(tilt));
            turn.set(inShip(on.pose(), world));
            say();
        }
    }

    private void place(Ship on) {
        Ship.Pose pose = on.pose();
        Vector3d there = pose.toWorld(new Vector3d(at));
        Quaternionf now = new Quaternionf(pose.rotation(new Quaterniond()).mul(turn));
        worldBefore.set(placed ? world : now);
        world.set(now);
        body.setPos(there.x, there.y, there.z);
        body.setYRot((float) -Math.toDegrees(StudioEntities.heading(now)));
        placedAt = body.position();
        placedYaw = body.getYRot();
        placed = true;
    }

    /** Off its ship, where and as that left it. */
    private void leave() {
        if (placed) {
            placed = false;
            body.setTilt(tilt(world));
        }
        if (ship != null) {
            ship = null;
            say();
        }
    }

    private void say() {
        if (ship == null) {
            body.setSeat(Seat.NONE);
            return;
        }
        Vector3f in = new Vector3f().set(new Vector3d(at).sub(corner(key)));
        body.setSeat(new Seat(key, in, new Quaternionf(turn)));
    }

    // ---- a client's copy: placed where the server says it is among the blocks, not where it says it is in the world

    private void follow(Level level) {
        Seat seat = body.seat();
        Ship on = seat.taken() ? Ships.of(level, seat.ship()) : null;
        if (on != null) {
            key = seat.ship();
            at.set(seat.at()).add(corner(key));
            turn.set(seat.turn());
            place(on);
        } else if (placed) {
            placed = false;
            if (told != null) {
                body.setPos(told.x, told.y, told.z);
                body.setYRot(toldYaw);
                body.setXRot(toldPitch);
            }
        }
    }

    /** The server's word on where it is; true when it is a ship that places it and this only waits until it does not. */
    public boolean heard(double x, double y, double z, float yaw, float pitch) {
        told = new Vec3(x, y, z);
        toldYaw = yaw;
        toldPitch = pitch;
        return placed;
    }

    // ---- saved with its ship, by what the ship is called and not by where its blocks are kept: that may change

    public void save(CompoundTag tag) {
        if (ship == null) {
            return;
        }
        Vector3d in = new Vector3d(at);
        if (placed) {
            Ship on = Ships.of(body.level(), key);
            in.sub(corner(on == null ? key : on.key()));
        }
        Vec3 world = placed ? body.position() : savedAt;
        CompoundTag saved = new CompoundTag();
        saved.putUUID("ship", ship);
        saved.putDouble("x", in.x);
        saved.putDouble("y", in.y);
        saved.putDouble("z", in.z);
        saved.putDouble("world_x", world.x);
        saved.putDouble("world_y", world.y);
        saved.putDouble("world_z", world.z);
        saved.putFloat("turn_x", (float) turn.x);
        saved.putFloat("turn_y", (float) turn.y);
        saved.putFloat("turn_z", (float) turn.z);
        saved.putFloat("turn_w", (float) turn.w);
        tag.put(TAG, saved);
    }

    public void load(CompoundTag tag) {
        CompoundTag saved = tag.getCompound(TAG);
        placed = false;
        ship = saved.hasUUID("ship") ? saved.getUUID("ship") : null;
        if (ship == null) {
            return;
        }
        at.set(saved.getDouble("x"), saved.getDouble("y"), saved.getDouble("z"));
        savedAt = new Vec3(saved.getDouble("world_x"), saved.getDouble("world_y"), saved.getDouble("world_z"));
        turn.set(
                saved.getFloat("turn_x"), saved.getFloat("turn_y"), saved.getFloat("turn_z"), saved.getFloat("turn_w"));
        if (!(turn.lengthSquared() > 1.0E-6)) {
            turn.identity();
        }
        turn.normalize();
    }

    // ----

    private static Quaterniond inShip(Ship.Pose pose, Quaternionf world) {
        return pose.rotation(new Quaterniond()).conjugate().mul(new Quaterniond(world));
    }

    /** What {@code rotation} is beyond its yaw. */
    private static Quaternionf tilt(Quaternionf rotation) {
        return new Quaternionf().rotationY(-StudioEntities.heading(rotation)).mul(rotation);
    }

    private static Vector3d corner(long key) {
        return new Vector3d(ChunkPos.getX(key) * 16.0, 0.0, ChunkPos.getZ(key) * 16.0);
    }

    /** Whether a block has any of its collision shape within {@link #TOUCHING} of {@code point}. */
    private static boolean touches(LoadedBlocks blocks, Vec3 point) {
        AABB around = new AABB(point, point).inflate(TOUCHING);
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(around.minX, around.minY, around.minZ),
                BlockPos.containing(around.maxX, around.maxY, around.maxZ))) {
            for (AABB part : blocks.boxes(pos)) {
                if (part.intersects(around)) {
                    return true;
                }
            }
        }
        return false;
    }
}

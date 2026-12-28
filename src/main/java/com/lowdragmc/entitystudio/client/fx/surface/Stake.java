package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a chain is made fast to the ground: to a block, or to a collider of the level's or a ship, which it then moves
 * along with.
 */
final class Stake {

    /** How far from what is in its way it stands, in blocks. */
    private static final double CLEAR = 0.1;
    /** How far out of the ground its place is: in it, it would be as dark as inside of a block. */
    private static final double OUT = 0.02;
    /** Ground steeper than this holds none, by how much of its normal points up. */
    private static final float STEEPEST = 0.35f;

    /** In the level; in a collider, from its middle and turned and scaled as it is; in a ship, among its blocks. */
    private final Vec3 at;

    private final Vector3f up;

    @Nullable
    private final ColliderComponent in;

    @Nullable
    private final BlockPos block;

    /** The block's as this was put in: one that only looks otherwise since, grass under snow, still holds it. */
    @Nullable
    private final VoxelShape shape;

    /** The ship the block is one of. */
    @Nullable
    private final Ship ship;

    /** What it is drawn as, once it is. */
    @Nullable
    TileParticle particle;

    private Stake(
            Vec3 at,
            Vector3f up,
            @Nullable ColliderComponent in,
            @Nullable BlockPos block,
            @Nullable VoxelShape shape,
            @Nullable Ship ship) {
        this.at = at;
        this.up = up;
        this.in = in;
        this.block = block;
        this.shape = shape;
        this.ship = ship;
    }

    /** One in a floor that is flat and stays there. */
    static Stake onFloor(Vec3 at) {
        return new Stake(at, new Vector3f(0f, 1f, 0f), null, null, null, null);
    }

    /**
     * One in the ground {@code aside} of a body, or before what stands in the way there.
     *
     * @param foot   as low as the body goes, under what of it is held
     * @param top    how far up from there it goes
     * @param height how far over the ground it is shot from
     * @param reach  how far under {@code foot} ground is looked for
     * @return null when there is none
     */
    @Nullable
    static Stake shoot(
            Level level, @Nullable Entity body, Vec3 foot, Vec3 aside, double top, double height, double reach) {
        Vec3 from = foot.add(0, height, 0);
        // a part of the body may be in a slope, and from in there the ground is not met
        HitResult slope = ground(level, body, foot.add(0, Math.max(top, height), 0), foot);
        if (slope != null && !slope.startPenetrating()) {
            from = from.add(0, slope.location().y - foot.y, 0);
        }
        Vec3 toward = from.add(aside);
        HitResult wall = ground(level, body, from, toward);
        if (wall != null && !wall.startPenetrating()) {
            double far = Math.max(0, wall.distance() - CLEAR);
            toward = from.add(toward.subtract(from).normalize().scale(far));
        }
        HitResult floor = ground(level, body, toward, new Vec3(toward.x, foot.y - reach, toward.z));
        if (floor == null || floor.startPenetrating() || !(floor.impactNormal().y >= STEEPEST)) {
            return null;
        }
        ColliderComponent in = floor.volume();
        Vector3f up = new Vector3f(floor.impactNormal());
        Vec3 out = floor.location().add(new Vec3(up).scale(OUT));
        if (in == null) {
            BlockPos block = floor.blockPos();
            VoxelShape shape = block == null ? null : shapeOf(level, block);
            Ship ship = block == null ? null : Ships.holding(level, Vec3.atCenterOf(block));
            if (ship == null) {
                return new Stake(out, up, null, block, shape, null);
            }
            Quaternionf among = new Quaternionf(ship.pose().rotation(new Quaterniond())).conjugate();
            return new Stake(Ships.toBlocks(ship.pose(), out), among.transform(up), null, block, shape, ship);
        }
        Quaternionf back = in.worldRotation().conjugate(new Quaternionf());
        Vector3f at = back.transform(out.subtract(in.worldPositionAbsolute()).toVector3f());
        Vector3f scale = in.worldScale(new Vector3f());
        at.set(unscaled(at.x, scale.x), unscaled(at.y, scale.y), unscaled(at.z, scale.z));
        return new Stake(new Vec3(at), back.transform(up), in, null, null, null);
    }

    private static float unscaled(float far, float scale) {
        return Math.abs(scale) > 1e-6f ? far / scale : 0f;
    }

    @Nullable
    private static HitResult ground(Level level, @Nullable Entity body, Vec3 from, Vec3 to) {
        return Collision.trace(level, from, to)
                .byChannel(CollisionChannels.BODY_ID)
                .onlyObjectTypes(CollisionChannels.WORLD_ID)
                .bodies(false)
                .physicsBodies(false)
                .ignoreTouches()
                .ignore(body)
                .single();
    }

    boolean holds(@Nullable Level level) {
        if (in != null) {
            return in.isInWorld() && !in.isDestroyed();
        }
        if (block == null || shape == null || level == null) {
            return true;
        }
        if (ship != null && !ship.isThere()) {
            return false;
        }
        VoxelShape now = shapeOf(level, block);
        return now == shape || !Shapes.joinIsNotEmpty(now, shape, BooleanOp.NOT_SAME);
    }

    private static VoxelShape shapeOf(Level level, BlockPos block) {
        return level.getBlockState(block).getCollisionShape(level, block);
    }

    Vec3 at() {
        if (ship != null) {
            return Ships.toWorld(ship.drawnPose(FrameTime.partialTicks()), at);
        }
        if (in == null) {
            return at;
        }
        Vector3f off = at.toVector3f().mul(in.worldScale(new Vector3f()));
        return in.worldPositionAbsolute().add(new Vec3(in.worldRotation().transform(off)));
    }

    /** The way out of the ground there, 1 long. */
    Vector3f up(Vector3f dest) {
        if (ship != null) {
            return new Quaternionf(ship.drawnPose(FrameTime.partialTicks()).rotation(new Quaterniond()))
                    .transform(up, dest);
        }
        return in == null ? dest.set(up) : in.worldRotation().transform(up, dest);
    }
}

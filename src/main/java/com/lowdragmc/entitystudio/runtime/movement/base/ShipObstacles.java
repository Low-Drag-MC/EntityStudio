package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.sweep.BoxList;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.SweepHit;
import com.lowdragmc.entitystudio.core.movement.sweep.TurnedBoxes;
import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * The blocks of the ships in a body's way ({@link Ships}): what {@code Level.getBlockCollisions} is to the world's own,
 * each ship's boxes as they lie in it.
 *
 * <p>A ship's own mod has {@code Entity.move} meet its blocks and carries what it moved; neither for a body a mover
 * drives, which is not moved in {@code travel} and, a player on the server, not met at all. So a mover's body is swept
 * against them here and carried by {@link ShipBaseKind}, whichever kind of entity it is.
 */
public final class ShipObstacles {

    private ShipObstacles() {}

    /**
     * Adds every block of a ship that is in {@code region} to {@code into}, measured from {@code (x0, y0, z0)}, where
     * {@code body}'s feet are.
     *
     * @param through the base the body is being carried with, passed through when it is a ship; or null
     */
    public static void collect(
            Entity body, AABB region, double x0, double y0, double z0, @Nullable MovementBase through, BoxList into) {
        if (!Ships.any()) {
            return;
        }
        Ship carrying = ShipBaseKind.shipOf(through);
        for (Ship ship : Ships.near(body.level(), region)) {
            if (!ship.equals(carrying)) {
                TurnedBoxes blocks = blocksOf(ship, body, region, x0, y0, z0);
                if (blocks.boxes().size() > 0) {
                    into.add(blocks);
                }
            }
        }
    }

    /** Whether any block of a ship is in {@code region}, or close to its corners. */
    public static boolean any(Entity body, AABB region) {
        for (Ship ship : Ships.near(body.level(), region)) {
            Ship.Pose pose = ship.pose();
            Vector3d feet = pose.toBlocks(new Vector3d(body.getX(), body.getY(), body.getZ()));
            if (gather(body, amongBlocks(region, pose, pose.rotation(new Quaterniond())), feet, null)) {
                return true;
            }
        }
        return false;
    }

    /** {@code Level.noCollision}, with the ships' blocks as well: whether {@code body} would fit in {@code box}. */
    public static boolean noCollision(Entity body, AABB box) {
        return body.level().noCollision(body, box) && !blocked(body, box);
    }

    /** Whether {@code box} is in any ship's blocks. */
    public static boolean blocked(Entity body, AABB box) {
        if (!Ships.any()) {
            return false;
        }
        double x = (box.minX + box.maxX) * 0.5;
        double z = (box.minZ + box.maxZ) * 0.5;
        OrientedBox standing = null;
        for (Ship ship : Ships.near(body.level(), box)) {
            TurnedBoxes blocks = blocksOf(ship, body, box, x, box.minY, z);
            if (blocks.boxes().size() == 0) {
                continue;
            }
            if (standing == null) {
                standing = new OrientedBox()
                        .standing(0, 0, 0, new Quaternionf(), box.getXsize() * 0.5, box.getYsize() * 0.5);
                standing.e2 = box.getZsize() * 0.5;
            }
            if (blocks.sweep(standing, 0.0, 0.0, 0.0, false, new SweepHit())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The blocks of {@code ship} in {@code region} of the world, about the point of the ship that is at
     * {@code (x0, y0, z0)}.
     */
    static TurnedBoxes blocksOf(Ship ship, Entity body, AABB region, double x0, double y0, double z0) {
        Ship.Pose pose = ship.pose();
        Quaterniond turn = pose.rotation(new Quaterniond());
        TurnedBoxes into = new TurnedBoxes(turn);
        gather(body, amongBlocks(region, pose, turn), pose.toBlocks(new Vector3d(x0, y0, z0)), into.boxes());
        return into;
    }

    /**
     * Adds what {@code body} collides with in {@code among} a ship's blocks to {@code into}, measured from
     * {@code origin}, where its feet are there; with nothing to add to, stops at the first.
     *
     * @return whether there is any
     */
    private static boolean gather(Entity body, AABB among, Vector3d origin, @Nullable BoxList into) {
        boolean[] found = {false};
        Level level = body.level();
        CollisionContext context = new Aboard(body, origin.y);
        // a block round it, as Minecraft's: a fence's shape reaches out of its own
        int minX = Mth.floor(among.minX - 1.0E-7) - 1;
        int minY = Mth.floor(among.minY - 1.0E-7) - 1;
        int minZ = Mth.floor(among.minZ - 1.0E-7) - 1;
        int maxX = Mth.floor(among.maxX + 1.0E-7) + 1;
        int maxY = Mth.floor(among.maxY + 1.0E-7) + 1;
        int maxZ = Mth.floor(among.maxZ + 1.0E-7) + 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockGetter chunk = level.getChunkForCollisions(
                        SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
                if (chunk == null) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    BlockState state = chunk.getBlockState(at.set(x, y, z));
                    boolean outside = x == minX || x == maxX || y == minY || y == maxY || z == minZ || z == maxZ;
                    if (state.isAir() || outside && !state.hasLargeCollisionShape()) {
                        continue;
                    }
                    VoxelShape shape = state.getCollisionShape(level, at, context);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    double cornerX = x;
                    double cornerY = y;
                    double cornerZ = z;
                    shape.forAllBoxes((x1, y1, z1, x2, y2, z2) -> {
                        if (!among.intersects(
                                cornerX + x1, cornerY + y1, cornerZ + z1, cornerX + x2, cornerY + y2, cornerZ + z2)) {
                            return;
                        }
                        found[0] = true;
                        if (into != null) {
                            into.add(
                                    cornerX + x1 - origin.x,
                                    cornerY + y1 - origin.y,
                                    cornerZ + z1 - origin.z,
                                    cornerX + x2 - origin.x,
                                    cornerY + y2 - origin.y,
                                    cornerZ + z2 - origin.z);
                        }
                    });
                    if (into == null && found[0]) {
                        return true;
                    }
                }
            }
        }
        return found[0];
    }

    /** The box round {@code region} of the world among the blocks of a ship at {@code pose}, turned by {@code turn}. */
    static AABB amongBlocks(AABB region, Ship.Pose pose, Quaterniond turn) {
        Vector3d middle = pose.toBlocks(new Vector3d(
                (region.minX + region.maxX) * 0.5,
                (region.minY + region.maxY) * 0.5,
                (region.minZ + region.maxZ) * 0.5));
        double hx = region.getXsize() * 0.5;
        double hy = region.getYsize() * 0.5;
        double hz = region.getZsize() * 0.5;
        // how far the region reaches along each of the ship's axes
        Vector3d axis = new Vector3d();
        turn.transform(axis.set(1, 0, 0));
        double reachX = Math.abs(axis.x) * hx + Math.abs(axis.y) * hy + Math.abs(axis.z) * hz;
        turn.transform(axis.set(0, 1, 0));
        double reachY = Math.abs(axis.x) * hx + Math.abs(axis.y) * hy + Math.abs(axis.z) * hz;
        turn.transform(axis.set(0, 0, 1));
        double reachZ = Math.abs(axis.x) * hx + Math.abs(axis.y) * hy + Math.abs(axis.z) * hz;
        return new AABB(
                middle.x - reachX,
                middle.y - reachY,
                middle.z - reachZ,
                middle.x + reachX,
                middle.y + reachY,
                middle.z + reachZ);
    }

    /**
     * {@code body} as a ship's block asks of it (scaffolding, powder snow): with its feet at their height among the
     * blocks, not in the world.
     */
    private static final class Aboard extends EntityCollisionContext {

        Aboard(Entity body, double feet) {
            super(
                    body.isDescending(),
                    feet,
                    body instanceof LivingEntity living ? living.getMainHandItem() : ItemStack.EMPTY,
                    fluid -> body instanceof LivingEntity living && living.canStandOnFluid(fluid),
                    body);
        }
    }
}

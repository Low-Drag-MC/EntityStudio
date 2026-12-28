package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The part of a query's line that goes through a ship, among the ship's blocks: asked there, a query meets them as it
 * meets the world's own.
 *
 * @param from   where it comes to the ship, among its blocks
 * @param to     where it leaves it
 * @param before how far along the query's own line that part begins, in blocks
 */
record ShipLine(Ship.Pose pose, Vec3 from, Vec3 to, double before) {

    /** One for each ship within {@code reach} of the line, which may have no length. */
    static List<ShipLine> through(Level level, Vec3 from, Vec3 to, double reach) {
        if (!Ships.any()) {
            return List.of();
        }
        List<ShipLine> lines = new ArrayList<>(1);
        for (Ship ship : Ships.near(level, new AABB(from, to).inflate(reach))) {
            // a block more, so the part never begins against a block the line itself does not begin against
            AABB around = ship.bounds().inflate(reach + 1.0);
            Vec3 enters = around.contains(from) ? from : around.clip(from, to).orElse(null);
            Vec3 leaves = around.contains(to) ? to : around.clip(to, from).orElse(null);
            if (enters == null || leaves == null) {
                continue;
            }
            Ship.Pose pose = ship.pose();
            lines.add(new ShipLine(
                    pose, Ships.toBlocks(pose, enters), Ships.toBlocks(pose, leaves), from.distanceTo(enters)));
        }
        return lines;
    }

    /**
     * Where the first block {@code from → to} crosses the collision shape of is met, the ships' among them; null with
     * none in the way. {@link LoadedBlocks#clip}, for a caller that wants no more than the place.
     */
    @Nullable
    static Vec3 firstBlock(Level level, Vec3 from, Vec3 to) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        var own = blocks.clip(from, to);
        Vec3 first = own.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? null : own.getLocation();
        for (ShipLine line : through(level, from, to, 0.0)) {
            var met = blocks.clip(line.from, line.to);
            if (met.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
                continue;
            }
            Vec3 at = Ships.toWorld(line.pose, met.getLocation());
            if (first == null || from.distanceToSqr(at) < from.distanceToSqr(first)) {
                first = at;
            }
        }
        return first;
    }
}

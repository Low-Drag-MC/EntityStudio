package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.SweepHit;
import com.lowdragmc.entitystudio.core.movement.sweep.TurnedBoxes;
import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3fc;

/** Another mod's ship as something to stand on: carried and turned with it. Keyed by {@link Ship#key}. */
public final class ShipBaseKind implements MovementBaseKind {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "ship");
    public static final ShipBaseKind INSTANCE = new ShipBaseKind();

    private ShipBaseKind() {}

    @Override
    public ResourceLocation id() {
        return ID;
    }

    /** What is under the feet of the box the body is swept as, a face it could walk on. */
    @Override
    public void find(BaseSearch search) {
        if (!Ships.any()) {
            return;
        }
        Entity body = search.body();
        Vector3fc up = search.up();
        AABB under = search.feet().inflate(BaseSearch.REACH);
        OrientedBox box = null;
        for (Ship ship : Ships.near(body.level(), under)) {
            TurnedBoxes blocks = ShipObstacles.blocksOf(ship, body, under, body.getX(), body.getY(), body.getZ());
            if (blocks.boxes().size() == 0) {
                continue;
            }
            if (box == null) {
                box = new OrientedBox()
                        .standing(
                                0,
                                0,
                                0,
                                MovementUtils.worldToGravity(up, new Quaternionf()),
                                body.getBbWidth() * 0.5,
                                body.getBbHeight() * 0.5);
            }
            SweepHit hit = new SweepHit();
            if (blocks.floorUnder(box, BaseSearch.REACH, hit)) {
                // the number it is standing on it by already, while that is this ship: it has more than one
                Ship current = shipOf(search.current());
                long key = ship.equals(current) ? search.current().key() : ship.key();
                search.offer(this, key, BaseRef.NO_PART, hit.startPenetrating ? 0.0 : hit.time * BaseSearch.REACH);
            }
        }
    }

    @Nullable
    @Override
    public MovementBase resolve(Level level, long key, int part) {
        Ship ship = part == BaseRef.NO_PART ? Ships.of(level, key) : null;
        return ship == null ? null : new Handle(level, ship, key, MovementBaseKinds.indexOf(this));
    }

    @Override
    public String describe(Level level, long key, int part) {
        return "ship " + ChunkPos.getX(key) + ", " + ChunkPos.getZ(key);
    }

    /** The ship {@code base} is, or null when it is none. */
    @Nullable
    static Ship shipOf(@Nullable MovementBase base) {
        return base instanceof Handle handle ? handle.ship : null;
    }

    private static final class Handle implements MovementBase {

        private final Level level;
        private final Ship ship;
        private final long key;
        private final int kind;

        Handle(Level level, Ship ship, long key, int kind) {
            this.level = level;
            this.ship = ship;
            this.key = key;
            this.kind = kind;
        }

        @Override
        public int kind() {
            return kind;
        }

        @Override
        public long key() {
            return key;
        }

        @Override
        public int part() {
            return BaseRef.NO_PART;
        }

        @Override
        public boolean isValidBase() {
            return ship.isThere();
        }

        /** The same ship, however many handles and numbers name it. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Handle handle && handle.ship.equals(ship);
        }

        @Override
        public int hashCode() {
            return ship.hashCode();
        }

        /**
         * Measured from the corner of the chunk it is known by. Not from its middle, which moves among its blocks as
         * they are placed and broken and would drag everything aboard along.
         */
        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            Ship.Pose pose = ship.pose();
            pose.toWorld(position.set(ChunkPos.getX(key) * 16.0, 0.0, ChunkPos.getZ(key) * 16.0));
            pose.rotation(rotation);
        }

        @Override
        public boolean velocityAt(double x, double y, double z, Vector3d out) {
            ship.lastPose().toWorld(ship.pose().toBlocks(out.set(x, y, z)));
            float perSecond = level.tickRateManager().tickrate();
            out.set((x - out.x) * perSecond, (y - out.y) * perSecond, (z - out.z) * perSecond);
            return true;
        }

        @Override
        public boolean simulatesPhysics() {
            return true;
        }
    }
}

package com.lowdragmc.entitystudio.runtime.ship.sable;

import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Sable's sub-levels as {@link Ships}. The one place that names a type of Sable's; loaded only with it installed
 * ({@link Ships#install}).
 */
public final class SableShips implements Ships.Source {

    private SableShips() {}

    public static void install() {
        // asked once here, so an API that is not the one built against fails before anything goes by it
        SableCompanion.INSTANCE.getClass();
        Ships.setSource(new SableShips());
    }

    @Override
    public void near(Level level, AABB box, Consumer<Ship> out) {
        for (SubLevelAccess found : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(box))) {
            out.accept(new Found(level, found));
        }
    }

    @Nullable
    @Override
    public Ship holding(Level level, int chunkX, int chunkZ) {
        SubLevelAccess found = SableCompanion.INSTANCE.getContaining(level, chunkX, chunkZ);
        return found == null ? null : new Found(level, found);
    }

    private record Found(Level level, SubLevelAccess ship) implements Ship {

        /** The chunk its middle is kept in, always one of its own. */
        @Override
        public long key() {
            Vector3dc middle = ship.logicalPose().rotationPoint();
            return ChunkPos.asLong(SectionPos.posToSectionCoord(middle.x()), SectionPos.posToSectionCoord(middle.z()));
        }

        @Override
        public UUID id() {
            return ship.getUniqueId();
        }

        @Override
        public boolean isThere() {
            Vector3dc middle = ship.logicalPose().rotationPoint();
            return SableCompanion.INSTANCE.getContaining(level, middle) == ship;
        }

        @Override
        public Pose pose() {
            return new At(ship.logicalPose());
        }

        /** Until it has lived a tick, where it is: its last pose is about no point of its own yet. */
        @Override
        public Pose lastPose() {
            Pose3dc last = ship.lastPose();
            return new At(last.rotationPoint().lengthSquared() > 0.0 ? last : ship.logicalPose());
        }

        @Override
        public Pose drawnPose(float partialTick) {
            return ship instanceof ClientSubLevelAccess drawn ? new At(drawn.renderPose(partialTick)) : pose();
        }

        @Override
        public AABB bounds() {
            BoundingBox3dc box = ship.boundingBox();
            return new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Found found && found.ship == ship;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(ship);
        }
    }

    private record At(Pose3dc pose) implements Ship.Pose {

        @Override
        public Vector3d toWorld(Vector3d among) {
            return pose.transformPosition(among);
        }

        @Override
        public Vector3d toBlocks(Vector3d world) {
            return pose.transformPositionInverse(world);
        }

        @Override
        public Quaterniond rotation(Quaterniond dest) {
            return dest.set(pose.orientation());
        }
    }
}

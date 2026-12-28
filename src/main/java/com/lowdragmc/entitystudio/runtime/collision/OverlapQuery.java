package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;

/**
 * A shape standing still — Unreal's {@code Overlap} family (doc 41 §5.1). Made by {@link Collision#overlap} and
 * {@link Collision#overlapVolume}. Unreal's three questions, and no single: {@link #anyTest()},
 * {@link #blockingTest()}, {@link #multi()}.
 */
public final class OverlapQuery extends CollisionQuery<OverlapQuery> {

    private final EsShape shape;
    private final Quaternionf rotation;
    private final Vec3 at;

    @Nullable
    private final ColliderComponent myVolume;

    OverlapQuery(Level level, EsShape shape, Quaternionf rotation, Vec3 at, @Nullable ColliderComponent myVolume) {
        super(level);
        // a copy only when a number is not a size — a pin handed a negative half extent in
        this.shape = shape.isSized() ? shape : shape.scaled(1f, new EsShape());
        this.rotation = new Quaternionf(rotation);
        this.at = at;
        this.myVolume = myVolume;
    }

    @Override
    @Nullable
    protected ColliderComponent asker() {
        return myVolume;
    }

    /** Whether anything is here at all. */
    public boolean anyTest() {
        return !multi().isEmpty();
    }

    /** Whether anything here blocks. */
    public boolean blockingTest() {
        for (OverlapResult found : multi()) {
            if (found.blocking()) {
                return true;
            }
        }
        return false;
    }

    /** Everything here, once each. */
    public List<OverlapResult> multi() {
        return multi(new ArrayList<>(4));
    }

    /** {@link #multi()} into the caller's list, which is cleared first. */
    public List<OverlapResult> multi(List<OverlapResult> out) {
        out.clear();
        if (level == null || findsNothing() || !finite(at)) {
            return out; // an editor preview has no world to ask; nowhere and a name nothing registered meet nothing
        }
        if (volumes || physicsBodies) {
            collectVolumes(out);
        }
        if (bodies) {
            collectBodies(out);
        }
        collectBlocks(out);
        if (drawsDebug()) {
            if (debugType != DrawDebugTrace.NONE) {
                CollisionDebug.drawOverlap(
                        level, shape, rotation, at, out, debugType, drawTime, traceColor, traceHitColor);
            }
            if (CollisionDebug.drawsTag(traceTag)) {
                CollisionDebug.drawTaggedOverlap(level, shape, rotation, at, out);
            }
        }
        return out;
    }

    private void collectVolumes(List<OverlapResult> out) {
        ChannelResponse bodies = physicsBodyResponse();
        long mask = backendMaskAsked(bodies);
        CollisionWorld collisionWorld =
                mask == 0L ? null : CollisionWorld.forQuery(level, bodies != ChannelResponse.IGNORE);
        if (collisionWorld == null) {
            return;
        }
        for (Object owner : collisionWorld.overlap(shape, at.x, at.y, at.z, rotation, backendCategory(), mask)) {
            if (owner instanceof PhysicsBody body) {
                out.add(new OverlapResult(
                        null, null, null, CollisionChannels.PHYSICS_BODY_ID, bodies == ChannelResponse.BLOCK, body));
                continue;
            }
            if (!(owner instanceof ColliderComponent volume) || volume == myVolume || !volumeTakesPart(volume)) {
                continue;
            }
            ChannelResponse response = agree(volume.objectType(), volume.responses());
            if (response != ChannelResponse.IGNORE) {
                out.add(new OverlapResult(
                        volume.host(), volume, null, volume.objectType(), response == ChannelResponse.BLOCK));
            }
        }
    }

    private void collectBodies(List<OverlapResult> out) {
        AABB bounds = Narrowphase.bounds(shape, at.x, at.y, at.z);
        countBodyScan();
        for (Entity entity : level.getEntities((Entity) null, bounds, Entity::isAlive)) {
            CollisionProfile profile = bodyProfile(entity);
            if (profile == null) {
                continue;
            }
            ChannelResponse response = agree(profile.objectType(), profile.responses());
            if (response == ChannelResponse.IGNORE
                    || !Narrowphase.overlaps(shape, rotation, at.x, at.y, at.z, entity.getBoundingBox())) {
                continue;
            }
            out.add(new OverlapResult(entity, null, null, profile.objectType(), response == ChannelResponse.BLOCK));
        }
    }

    /**
     * The blocks the shape overlaps — through {@link LoadedBlocks}, so a query never loads a chunk, and
     * only where blocks can be: a bound past an {@code int}'s range made the loop below never end. The world's own, and
     * the ships', each named where it stands among its ship's.
     */
    private void collectBlocks(List<OverlapResult> out) {
        ChannelResponse response = worldResponse();
        if (response == ChannelResponse.IGNORE) {
            return;
        }
        collectBlocks(out, response);
        for (ShipLine line : ShipLine.through(level, at, at, shape.boundingRadius())) {
            Quaternionf back = new Quaternionf(line.pose().rotation(new Quaterniond())).conjugate();
            new OverlapQuery(level, shape, back.mul(rotation), line.from(), null).collectBlocks(out, response);
        }
    }

    private void collectBlocks(List<OverlapResult> out, ChannelResponse response) {
        AABB bounds = Narrowphase.bounds(shape, at.x, at.y, at.z);
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = LoadedBlocks.column(bounds.minX);
        int minZ = LoadedBlocks.column(bounds.minZ);
        int maxX = LoadedBlocks.column(bounds.maxX);
        int maxZ = LoadedBlocks.column(bounds.maxZ);
        int minY = Mth.floor(Math.max(bounds.minY, level.getMinBuildHeight()));
        int maxY = Mth.floor(Math.min(bounds.maxY, level.getMaxBuildHeight() - 1));
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cursor.set(x, y, z);
                    BlockState state = blocks.getBlockState(cursor);
                    if (state.isAir()) {
                        continue;
                    }
                    VoxelShape collision = state.getCollisionShape(blocks, cursor);
                    if (collision.isEmpty()) {
                        continue;
                    }
                    for (AABB part : collision.toAabbs()) {
                        if (Narrowphase.overlaps(shape, rotation, at.x, at.y, at.z, part.move(cursor))) {
                            out.add(new OverlapResult(
                                    null,
                                    null,
                                    cursor.immutable(),
                                    CollisionChannels.WORLD_ID,
                                    response == ChannelResponse.BLOCK));
                            break;
                        }
                    }
                }
            }
        }
    }
}

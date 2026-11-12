package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * <b>An entity as something to stand on</b>: whatever says {@code canBeCollidedWith} — a boat, a shulker, a minecart.
 * Keyed by entity id, which is per level and the same on both ends.
 *
 * <p>⚠️ Vanilla carries nothing — stand on a boat and it slides out from under you — and almost nothing is standable:
 * every mob says no, and {@code ColliderPartEntity} says no on purpose. So this only ever looks under a body that is
 * standing on something, and the query is one thin box.
 */
public final class EntityBaseKind implements MovementBaseKind {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "entity");
    public static final EntityBaseKind INSTANCE = new EntityBaseKind();

    private EntityBaseKind() {}

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void find(BaseSearch search) {
        Entity body = search.body();
        List<Entity> under = search.entities();
        body.level().getEntities(ANY, search.feet(), Entity::canBeCollidedWith, under);
        for (int i = 0; i < under.size(); i++) {
            Entity candidate = under.get(i);
            if (candidate != body) {
                search.offer(this, candidate.getId(), BaseRef.NO_PART, search.gapTo(candidate.getBoundingBox()));
            }
        }
    }

    private static final EntityTypeTest<Entity, Entity> ANY = EntityTypeTest.forClass(Entity.class);

    @Nullable
    @Override
    public MovementBase resolve(Level level, long key, int part) {
        if (part != BaseRef.NO_PART || key != (int) key) {
            return null;
        }
        Entity entity = level.getEntity((int) key);
        return entity == null || !entity.isAlive() ? null : new Handle(entity, MovementBaseKinds.indexOf(this));
    }

    @Override
    public String describe(Level level, long key, int part) {
        Entity entity = key == (int) key ? level.getEntity((int) key) : null;
        return (entity == null ? "entity" : entity.getName().getString()) + " #" + key;
    }

    @Nullable
    @Override
    public Entity entityOf(MovementBase base) {
        return base instanceof Handle handle ? handle.entity : null;
    }

    private static final class Handle implements MovementBase {

        private final Entity entity;
        private final int kind;

        Handle(Entity entity, int kind) {
            this.entity = entity;
            this.kind = kind;
        }

        @Override
        public int kind() {
            return kind;
        }

        @Override
        public long key() {
            return entity.getId();
        }

        @Override
        public int part() {
            return BaseRef.NO_PART;
        }

        @Override
        public boolean isValidBase() {
            return entity.isAlive();
        }

        /** The same entity, however many handles name it: two riders' Get Movement Base on one boat are equal. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Handle handle && handle.entity == entity && handle.kind == kind;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(entity) * 31 + kind;
        }

        /**
         * ⚠️ Turned by {@code getYRot()}, which on a boat is the way it points and on a living entity is where its
         * <b>head</b> looks. A mob's body angle ({@code yBodyRot}) is not replicated and every client re-derives it
         * from the way it sees the mob travel, so a rider turned by it would face a different way on every screen.
         */
        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            position.set(entity.getX(), entity.getY(), entity.getZ());
            MovementUtils.yawRotation(entity.getYRot(), rotation);
        }

        /**
         * How far the point at {@code (x, y, z)} came over the level's last whole tick — the entity's travel and the swing
         * of its turn, as a chord, the way a carry moves a rider — at the level's tick rate. Measured between the ends of
         * the level's ticks ({@link EntityBaseTracks}), so a move made outside the entity's own tick counts (a boat rowed
         * by another player, one MineBox3D carries), whichever way round it and the rider tick, and however many frames
         * the rider runs in one. Until two ends have been seen, its own last tick ({@code xo}).
         */
        @Override
        public boolean velocityAt(double x, double y, double z, Vector3d out) {
            EntityBaseTracks.Track track = EntityBaseTracks.of(entity.level()).watch(entity);
            if (track.samples >= 2) {
                return chord(
                        x,
                        y,
                        z,
                        track.x1,
                        track.y1,
                        track.z1,
                        track.yaw1,
                        track.x2,
                        track.y2,
                        track.z2,
                        track.yaw2,
                        out);
            }
            return chord(
                    x,
                    y,
                    z,
                    entity.getX(),
                    entity.getY(),
                    entity.getZ(),
                    entity.getYRot(),
                    entity.xo,
                    entity.yo,
                    entity.zo,
                    entity.yRotO,
                    out);
        }

        /** How far the point at {@code (x, y, z)} on the entity at {@code now} came from where it was at {@code was}. */
        private boolean chord(
                double x,
                double y,
                double z,
                double nowX,
                double nowY,
                double nowZ,
                float nowYaw,
                double wasX,
                double wasY,
                double wasZ,
                float wasYaw,
                Vector3d out) {
            double rx = x - nowX;
            double rz = z - nowZ;
            double turned = StrictMath.toRadians(MovementUtils.wrapDegrees(nowYaw - wasYaw));
            double cos = StrictMath.cos(turned);
            double sin = StrictMath.sin(turned);
            // where that point was: the turn undone about the entity's old position (rotateYaw by −turned)
            double fromX = wasX + rx * cos + rz * sin;
            double fromZ = wasZ - rx * sin + rz * cos;
            float perSecond = entity.level().tickRateManager().tickrate();
            out.set((x - fromX) * perSecond, (nowY - wasY) * perSecond, (z - fromZ) * perSecond);
            return true;
        }
    }
}

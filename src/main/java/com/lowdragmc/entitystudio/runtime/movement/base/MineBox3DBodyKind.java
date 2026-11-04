package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementHolds;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityAuthority;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.BoxSweep;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A MineBox3D rigid body as something to stand on</b> — a ship's deck, a lift, a crate.
 *
 * <p>Found by what MineBox3D already knows: the body a move ended on ({@link EntityBases#baseOf}, kept by the
 * {@code Entity.move} that put the body down). Keyed by the body's network number, the same on both ends for a synced
 * body; a body the server keeps to itself is keyed by its own id, negative, and only a body the server moves can stand
 * on it — clients have no such body.
 *
 * <p>A body standing another way up (on a wall, a ceiling) is not swept by {@code Entity.move}: what it stands on is
 * swept for along its down ({@link #findUnderTurned}), and its moves meet the bodies through {@link MineBox3DObstacles}
 * (doc 58 §16).
 */
public final class MineBox3DBodyKind implements MovementBaseKind {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("minebox3d", "body");
    public static final MineBox3DBodyKind INSTANCE = new MineBox3DBodyKind();

    private MineBox3DBodyKind() {
    }

    /**
     * Registers the kind, and tells MineBox3D what an EntityStudio mover does to the bodies it drives: it moves them on
     * the server, its client only predicting ({@link EntityAuthority}), and carries them on their bases itself
     * ({@link EntityBases#registerCarrier}). Both dists, from common setup.
     */
    public static void bootstrap() {
        MovementBaseKinds.register(INSTANCE);
        EntityAuthority.register(new EntityAuthority.Provider() {
            @Override
            public Boolean clientMoves(Entity entity) {
                return DrivenEntities.isDriven(entity) ? Boolean.FALSE : null;
            }

            /**
             * A shove the server gives a body a client steers is put on a frame that client has not run yet
             * ({@code MovementComponent.scheduleForTheDriver}): it shows a round trip on, as a client-moved one's does.
             */
            @Override
            public Boolean pushesShowLate(Entity entity) {
                var mover = DrivenEntities.drivingMover(entity);
                return mover == null || entity.level().isClientSide ? null : mover.isSteeredByRequests();
            }

            /** A frame replayed after a correction: what it pushed was pushed when it first ran. */
            @Override
            public boolean isResimulating(Entity entity) {
                var mover = DrivenEntities.drivingMover(entity);
                return mover != null && mover.isResimulating();
            }
        });
        // the client's own body predicted into the bodies before they arrive falls through them
        MovementHolds.register(entity -> entity.level().isClientSide && SyncedRiders.isHolding());
        EntityBases.registerCarrier(new EntityBases.Carrier() {
            @Override
            public boolean carriesItself(Entity entity) {
                return DrivenEntities.isDriven(entity);
            }

            /** Standing on it: in the air off it the mover only measures against it, and the body is any other body. */
            @Override
            public boolean isCarrying(Entity entity, Body body) {
                var mover = DrivenEntities.drivingMover(entity);
                return mover != null && mover.getMovementBase() instanceof Handle handle && handle.body == body;
            }
        });
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void find(BaseSearch search) {
        Entity body = search.body();
        if (!search.standsWorldUp()) {
            findUnderTurned(search);
            return;
        }
        if (!body.onGround()) {
            return;   // on the ground, not jumped off one MineBox3D still carries in the air
        }
        Body base = EntityBases.baseOf(body);
        LevelPhysics physics = LevelPhysics.existing(body.level());
        if (base == null || physics == null || base.world() != physics.world()) {
            return;   // ⚠️ a body of another level's: network numbers start at 1 in every one
        }
        // what MineBox3D kept is where the body's last move ended, which a teleport since has not cleared for a body it
        // does not carry: measured against where the feet are now
        float[] bounds = base.bounds(new float[6]);
        search.offer(this, keyOf(base), BaseRef.NO_PART,
                search.gapTo(new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5])));
    }

    @Nullable
    @Override
    public MovementBase resolve(Level level, long key, int part) {
        LevelPhysics physics = LevelPhysics.existing(level);
        if (physics == null || part != BaseRef.NO_PART) {
            return null;
        }
        Body body;
        if (key >= 0) {
            if (key > Integer.MAX_VALUE) {
                return null;
            }
            body = level.isClientSide ? physics.sync().replica((int) key) : physics.sync().serverBody((int) key);
        } else {
            body = level.isClientSide ? null : physics.world().body(-1L - key);
        }
        return body == null || !body.isValid() ? null : new Handle(body, keyOf(body), MovementBaseKinds.indexOf(this));
    }

    @Override
    public String describe(Level level, long key, int part) {
        return "rigid body " + (key >= 0 ? "#" + key : "(server's own) " + (-1L - key));
    }

    /**
     * A body standing another way up — on a wall, a ceiling — is swept by EntityStudio, not {@code Entity.move}, so
     * MineBox3D keeps no base for it: its box swept {@link BaseSearch#REACH} along its down, exactly, and the rigid body
     * met there, facing its up enough to stand on, is what it stands on.
     */
    private void findUnderTurned(BaseSearch search) {
        Entity body = search.body();
        Vector3fc up = search.up();
        Turned scratch = TURNED.get();
        OrientedBox box = scratch.box.standing(body.getX(), body.getY(), body.getZ(),
                MovementUtils.worldToGravity(up, scratch.frame), body.getBbWidth() * 0.5, body.getBbHeight() * 0.5);
        float reach = (float) BaseSearch.REACH;
        if (!EntityCollisions.sweepBox(body.level(), box.x, box.y, box.z,
                MineBox3DObstacles.rotationOf(box, scratch.axes, scratch.rotation), MineBox3DObstacles.extent(box.e0),
                MineBox3DObstacles.extent(box.e1), MineBox3DObstacles.extent(box.e2), -up.x() * reach, -up.y() * reach,
                -up.z() * reach, false, null, body, scratch.sweep)) {
            return;
        }
        com.lowdragmc.minebox3d.physics.Shape shape = scratch.sweep.shape();
        if (shape == null || scratch.sweep.normal(scratch.normal).dot(up) < OrientedMover.WALKABLE_COSINE) {
            return;
        }
        double gap = scratch.sweep.startPenetrating() ? 0.0 : scratch.sweep.fraction() * reach;
        search.offer(this, keyOf(shape.body()), BaseRef.NO_PART, gap);
    }

    private static final ThreadLocal<Turned> TURNED = ThreadLocal.withInitial(Turned::new);

    /** What {@link #findUnderTurned} works with, per thread: it is asked every tick of a turned body standing. */
    private static final class Turned {
        final OrientedBox box = new OrientedBox();
        final Quaternionf frame = new Quaternionf();
        final Quaternionf rotation = new Quaternionf();
        final org.joml.Matrix3d axes = new org.joml.Matrix3d();
        final Vector3f normal = new Vector3f();
        final BoxSweep sweep = new BoxSweep();
    }

    /** The rigid body {@code base} is, or null when it is none of this kind's. */
    @Nullable
    static Body bodyOf(@Nullable MovementBase base) {
        return base instanceof Handle handle ? handle.body : null;
    }

    /** A synced body's network number; the server's own id, negated, for one it keeps to itself. */
    private static long keyOf(Body body) {
        int network = SyncedBodies.networkId(body);
        return network >= 0 ? network : -1L - body.id();
    }

    private static final class Handle implements MovementBase {

        private final Body body;
        private final long key;
        private final int kind;
        private final Quaternionf rotation = new Quaternionf();
        private final Vector3f linear = new Vector3f();

        Handle(Body body, long key, int kind) {
            this.body = body;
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
            return body.isValid();
        }

        /** The same body, however many handles name it. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Handle handle && handle.body == body && handle.kind == kind;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(body) * 31 + kind;
        }

        /** A client's replica answers for the server's body, whether it is driven or simulated there for now. */
        @Override
        public boolean simulatesPhysics() {
            if (!body.isValid()) {
                return false;
            }
            return com.lowdragmc.minebox3d.mc.sync.SyncedBodies.isReplica(body)
                    ? com.lowdragmc.minebox3d.mc.sync.SyncedBodies.isDynamicOnServer(body)
                    : body.type() == BodyType.DYNAMIC;
        }

        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            body.position(position);
            body.rotation(this.rotation);
            rotation.set(this.rotation.x, this.rotation.y, this.rotation.z, this.rotation.w);
        }

        /**
         * The body's own speed at the point: on the server the body's; on a client, a replica's own velocity is how it is
         * eased after the server's, a round trip behind — the server's, as the replica last heard it, about the server
         * body's centre of mass, is the one a body leaving it takes on both ends.
         */
        @Override
        public boolean velocityAt(double x, double y, double z, Vector3d out) {
            if (SyncedBodies.isReplica(body)) {
                SyncedBodies.serverPointVelocity(body, x, y, z, linear);
            } else {
                body.pointVelocity(x, y, z, linear);
            }
            out.set(linear.x, linear.y, linear.z);
            return true;
        }
    }
}

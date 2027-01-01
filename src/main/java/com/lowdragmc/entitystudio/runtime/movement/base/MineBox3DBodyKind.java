package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedBox;
import com.lowdragmc.entitystudio.core.movement.sweep.OrientedMover;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.collision.CanBeCharacterBase;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementHolds;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityAuthority;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.BodySyncPayload;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.mc.sync.SyncedRiders;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.BoxSweep;
import com.lowdragmc.minebox3d.physics.Shape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A MineBox3D rigid body as something to stand on: a ship's deck, a lift, a crate.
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

    private MineBox3DBodyKind() {}

    /**
     * Whether {@code owner} may be stepped up onto, for a part set to ask its owner: Unreal's
     * {@code APawn::CanBeBaseForCharacter}. Its body shape's setting, an owner answer there reading as yes (as
     * {@code AActor}'s does); without an active one, no for a living entity (as a character's capsule says) and yes for
     * anything else.
     */
    public static boolean canBeBaseForCharacter(Entity owner) {
        var mover = DrivenEntities.drivingMover(owner);
        BodyShapeComponent shape = mover == null ? null : mover.bodyShape();
        if (shape != null && shape.isActive()) {
            return shape.canCharacterStepUpOn() != CanBeCharacterBase.NO;
        }
        return !(owner instanceof LivingEntity);
    }

    /**
     * Registers the kind, and tells MineBox3D what an EntityStudio mover does to the bodies it drives: it moves them on
     * the server, its client only predicting ({@link EntityAuthority}), pushes no rigid body, and carries them on their
     * bases itself ({@link EntityBases#registerCarrier}). Both dists, from common setup.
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

            /**
             * As the mover's {@link RigidBodyInteraction} says. By default Unreal's Mover, which puts no force into
             * physics bodies (its impact handling is a TODO): a crate pushed on the server goes where a predicting
             * client cannot foresee, and its player is corrected at every push. Set to push, as a vanilla entity does.
             * A physics backend's body pushes in the physics, not by its moves.
             */
            @Override
            public Boolean pushesBodies(Entity entity) {
                var mover = DrivenEntities.drivingMover(entity);
                return mover == null ? null : mover.getRigidBodies() == RigidBodyInteraction.PUSHES;
            }
        });
        // whether a shape may be stepped onto, asked of its owner as Unreal asks the actor: the entity it is part of,
        // the one its body never meets (its ignored tag). Only an entity EntityStudio runs has a say
        EntityCollisions.registerStepUpOwner((body, mover) -> {
            Entity owner = EntityShapes.entityOf(mover.level(), body.ignoredTag());
            return owner == null || ESEntityRuntime.of(owner) == null ? null : canBeBaseForCharacter(owner);
        });
        // a body the physics moves is its own body there: no proxy besides (doc 61 §3.6)
        EntityShapes.exclude(PhysicsBodyTarget::movesInThePhysics);
        // which of the frames of the body a player steers each server tick ran — their character's, or the car they
        // drive — for their client to hold the bodies against (§3.9)
        SyncedBodies.setPrediction(new SyncedBodies.Prediction() {
            @Override
            public int frameOf(ServerPlayer player) {
                var mover = DrivenEntities.steeredMover(player);
                ServerPrediction prediction = mover == null ? null : mover.peekPrediction();
                int frame = prediction == null
                        ? ServerPrediction.NONE_HEARD
                        : prediction.frameRanAt(player.level().getGameTime());
                return frame == ServerPrediction.NONE_HEARD ? BodySyncPayload.NO_FRAME : frame;
            }

            @Override
            public Vec3 centreOf(ServerPlayer player) {
                Entity steered = DrivenEntities.steeredBody(player);
                return steered == null ? player.position() : steered.position();
            }

            @Nullable
            @Override
            public Body ownBodyOf(ServerPlayer player) {
                var mover = DrivenEntities.steeredMover(player);
                return mover != null && mover.target() instanceof PhysicsBodyTarget physical ? physical.body() : null;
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
            return; // on the ground, not jumped off one MineBox3D still carries in the air
        }
        Body base = EntityBases.baseOf(body);
        LevelPhysics physics = LevelPhysics.existing(body.level());
        if (base == null || physics == null || base.world() != physics.world()) {
            return; // a body of another level's: network numbers start at 1 in every one
        }
        // what MineBox3D kept is where the body's last move ended, which a teleport since has not cleared for a body it
        // does not carry: measured against where the feet are now
        float[] bounds = base.bounds(new float[6]);
        double gap = search.gapTo(new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]));
        int which = childBodyIndex(body.level(), base);
        if (which >= 0) {
            search.offer(this, base.userData(), which, gap);
        } else {
            search.offer(this, keyOf(base), BaseRef.NO_PART, gap);
        }
    }

    @Nullable
    @Override
    public MovementBase resolve(Level level, long key, int part) {
        LevelPhysics physics = LevelPhysics.existing(level);
        if (physics == null) {
            return null;
        }
        if (part != BaseRef.NO_PART) {
            Body child = childBody(level, key, part);
            return child == null || child.world() != physics.world()
                    ? null
                    : new Handle(child, key, part, MovementBaseKinds.indexOf(this));
        }
        Body body;
        if (key >= 0) {
            if (key > Integer.MAX_VALUE) {
                return null;
            }
            // on a client, the body standing in for another's (a car run here, doc 61 §3.16) as well as a replica
            body = level.isClientSide
                    ? physics.sync().bodyFor((int) key)
                    : physics.sync().serverBody((int) key);
        } else {
            body = level.isClientSide ? null : physics.world().body(-1L - key);
        }
        return body == null || !body.isValid()
                ? null
                : new Handle(body, keyOf(body), BaseRef.NO_PART, MovementBaseKinds.indexOf(this));
    }

    @Override
    public String describe(Level level, long key, int part) {
        if (part != BaseRef.NO_PART) {
            return "rigid body " + (part & IN_TREE) + " of mount " + (part >>> TREE_SHIFT) + " of entity #" + key;
        }
        return "rigid body " + (key >= 0 ? "#" + key : "(server's own) " + (-1L - key));
    }

    /**
     * Which of its entity's rigid bodies {@code body} is, or -1 for any other: a prefab's body that is not synced,
     * simulated by each end on its own (doc 56: only the root's is synced, as Unreal replicates only the root
     * component's). Named so, it is the same base on both ends, as Unreal names a base by its component: each end holds
     * its own body, and positions on it are compared on it ({@code ServerPrediction.Claim}) however far apart the two
     * have drifted.
     *
     * <p>Named by its mount's place among the entity's declared mounts and its place in that tree, depth first. Not by
     * the order the trees were built in, which differs between the ends ({@code ESEntityRuntime.shapeEpoch}); this way a
     * tree one end has not built yet leaves the others' names as they are.
     */
    private static int childBodyIndex(Level level, Body body) {
        if (!RigidBodyComponent.BODY_NAME.equals(body.name())
                || SyncedBodies.networkId(body) >= 0
                || SyncedBodies.isReplica(body)
                || body.userData() < 0
                || body.userData() > Integer.MAX_VALUE) {
            return -1;
        }
        Entity owner = level.getEntity((int) body.userData());
        ESEntityRuntime runtime = owner == null ? null : ESEntityRuntime.of(owner);
        ESMounts mounts = owner == null ? null : owner.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (runtime == null || mounts == null) {
            return -1;
        }
        List<RigidBodyComponent> bodies = new ArrayList<>();
        for (int m = 0; m < mounts.mounts().size() && m <= MAX_TREE; m++) {
            PrefabInstance tree = runtime.instance(mounts.mounts().get(m).id());
            if (tree == null) {
                continue;
            }
            bodies.clear();
            tree.root().getComponentsInChildren(RigidBodyComponent.class, bodies);
            for (int i = 0; i < bodies.size() && i <= IN_TREE; i++) {
                if (bodies.get(i).currentBody() == body) {
                    return m << TREE_SHIFT | i;
                }
            }
        }
        return -1;
    }

    /** The rigid body {@code part} names of entity {@code entityId}, as this end holds it; null where there is none. */
    @Nullable
    private static Body childBody(Level level, long entityId, int part) {
        if (entityId < 0 || entityId > Integer.MAX_VALUE || part < 0) {
            return null;
        }
        Entity owner = level.getEntity((int) entityId);
        ESEntityRuntime runtime = owner == null ? null : ESEntityRuntime.of(owner);
        ESMounts mounts = owner == null ? null : owner.getExistingDataOrNull(ESAttachments.MOUNTS);
        int m = part >>> TREE_SHIFT;
        if (runtime == null || mounts == null || m >= mounts.mounts().size()) {
            return null;
        }
        PrefabInstance tree = runtime.instance(mounts.mounts().get(m).id());
        List<RigidBodyComponent> bodies = tree == null
                ? List.of()
                : tree.root().getComponentsInChildren(RigidBodyComponent.class, new ArrayList<>());
        int i = part & IN_TREE;
        Body body = i < bodies.size() ? bodies.get(i).currentBody() : null;
        return body != null && body.isValid() ? body : null;
    }

    /** A child body's name: its mount's place in the bits above, its place in the tree in these. */
    private static final int TREE_SHIFT = 16, IN_TREE = (1 << TREE_SHIFT) - 1, MAX_TREE = Short.MAX_VALUE;

    /**
     * A body standing another way up — on a wall, a ceiling — is swept by EntityStudio, not {@code Entity.move}, so
     * MineBox3D keeps no base for it: its box swept {@link BaseSearch#REACH} along its down, exactly, and the rigid body
     * met there, facing its up enough to stand on, is what it stands on.
     */
    private void findUnderTurned(BaseSearch search) {
        Entity body = search.body();
        Vector3fc up = search.up();
        Turned scratch = TURNED.get();
        OrientedBox box = scratch.box.standing(
                body.getX(),
                body.getY(),
                body.getZ(),
                MovementUtils.worldToGravity(up, scratch.frame),
                body.getBbWidth() * 0.5,
                body.getBbHeight() * 0.5);
        float reach = (float) BaseSearch.REACH;
        if (!EntityCollisions.sweepBox(
                body.level(),
                box.x,
                box.y,
                box.z,
                MineBox3DObstacles.rotationOf(box, scratch.axes, scratch.rotation),
                MineBox3DObstacles.extent(box.e0),
                MineBox3DObstacles.extent(box.e1),
                MineBox3DObstacles.extent(box.e2),
                -up.x() * reach,
                -up.y() * reach,
                -up.z() * reach,
                false,
                null,
                body,
                scratch.sweep)) {
            return;
        }
        Shape shape = scratch.sweep.shape();
        if (shape == null || scratch.sweep.normal(scratch.normal).dot(up) < OrientedMover.WALKABLE_COSINE) {
            return;
        }
        double gap = scratch.sweep.startPenetrating() ? 0.0 : scratch.sweep.fraction() * reach;
        int which = childBodyIndex(body.level(), shape.body());
        if (which >= 0) {
            search.offer(this, shape.body().userData(), which, gap);
        } else {
            search.offer(this, keyOf(shape.body()), BaseRef.NO_PART, gap);
        }
    }

    private static final ThreadLocal<Turned> TURNED = ThreadLocal.withInitial(Turned::new);

    /** What {@link #findUnderTurned} works with, per thread: it is asked every tick of a turned body standing. */
    private static final class Turned {
        final OrientedBox box = new OrientedBox();
        final Quaternionf frame = new Quaternionf();
        final Quaternionf rotation = new Quaternionf();
        final Matrix3d axes = new Matrix3d();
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
        private final int part;
        private final int kind;
        private final Quaternionf rotation = new Quaternionf();
        private final Vector3f linear = new Vector3f();

        Handle(Body body, long key, int part, int kind) {
            this.body = body;
            this.key = key;
            this.part = part;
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
            return part;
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

        /** A client's replica, driven after the server's body, answers for it. */
        @Override
        public boolean simulatesPhysics() {
            if (!body.isValid()) {
                return false;
            }
            return SyncedBodies.isReplica(body)
                    ? SyncedBodies.isDynamicOnServer(body)
                    : body.type() == BodyType.DYNAMIC;
        }

        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            body.position(position);
            body.rotation(this.rotation);
            rotation.set(this.rotation.x, this.rotation.y, this.rotation.z, this.rotation.w);
        }

        /**
         * The body's speed at the point. On the server, the body's own. On a client, not the replica's own velocity
         * (that is how it is eased after the server's, a round trip behind) but the server's as the replica last heard
         * it, about the server body's centre of mass: what a body leaving it takes, the same on both ends.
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

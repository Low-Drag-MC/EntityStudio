package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnd;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodies;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a mover another mod writes can change of ES's prediction without touching it (doc 80 §4.9): what the two ends
 * compare before a correction, and the body it moves on the physics backend.
 */
@GameTestHolder(EntityStudio.MODID)
public class MoverExtensionGameTest {

    private MoverExtensionGameTest() {}

    /** Compares its heading too, as a car's mover does: a car can face wrong in the right place. */
    private static final class HeadingMover extends CharacterMovementComponent {
        static final String TYPE = "es_test_heading_mover";
        static final float HEADING_TOLERANCE = 4f;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected boolean endedAlike(MoveEnd client, MoveEnd server) {
            return super.endedAlike(client, server)
                    && Math.abs(Mth.wrapDegrees(client.yaw() - server.yaw())) <= HEADING_TOLERANCE;
        }
    }

    /** Moves a box of its own on the physics backend, as a car's mover moves its car's body. */
    private static final class BoxMover extends CharacterMovementComponent {
        static final String TYPE = "es_test_box_mover";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected PhysicsBodyTarget createPhysicsTarget(Entity entity) {
            LevelPhysics physics = LevelPhysics.of(entity.level());
            return physics == null ? null : new BoxTarget(entity, physics);
        }

        @Override
        public String physicsBodyName() {
            return BoxTarget.NAME;
        }
    }

    /**
     * A box the physics moves: the frame's velocity handed to it at the frame's end, the entity put where it is at the
     * next start. The frame's own moves are the entity's (vanilla's collision), as the default target's are.
     */
    private static class BoxTarget extends PhysicsBodyTarget {
        static final String NAME = "estest:box";
        static final float HALF = 0.4f;
        private static final Memo NOTHING = new Memo() {};

        protected final Entity entity;
        protected final LevelPhysics physics;
        /** Where the entity stands under the body's origin. */
        private final float below;

        protected Body body;
        private final EntityMovementTarget moves;
        int pulls, drives, lettingGo;
        protected boolean destroyed;

        /** With no body of its own yet: one taken from elsewhere, its origin where the entity stands. */
        protected BoxTarget(Entity entity, LevelPhysics physics, float below) {
            this.entity = entity;
            this.physics = physics;
            this.below = below;
            this.moves = new EntityMovementTarget(entity);
        }

        BoxTarget(Entity entity, LevelPhysics physics) {
            this(entity, physics, HALF);
            body = physics.createBody(new BodyDef()
                    .type(BodyType.DYNAMIC)
                    .position(entity.getX(), entity.getY() + HALF, entity.getZ())
                    .enableSleep(false)
                    .fixedRotation(true)
                    .name(NAME));
            body.createShape(new ShapeDef().density(1), Geometry.Box.of(HALF, HALF, HALF));
            body.setTag(EntityShapes.tagOf(entity));
            LevelBodies.setIgnoredEntity(body, entity);
        }

        @Override
        public Body body() {
            return body;
        }

        @Override
        public Entity entity() {
            return entity;
        }

        @Override
        public LevelPhysics physics() {
            return physics;
        }

        @Override
        public boolean isFor(Entity entity) {
            return !destroyed
                    && entity == this.entity
                    && body.isValid()
                    && LevelPhysics.existing(entity.level()) == physics;
        }

        @Override
        public void destroy() {
            if (!destroyed) {
                destroyed = true;
                body.destroy();
            }
        }

        @Override
        protected void pull(MoveState state, boolean turnsWithGround) {
            pulls++;
            Vector3d at = body.position(new Vector3d());
            entity.setPos(at.x, at.y - below, at.z);
            Vector3f velocity = body.linearVelocity(new Vector3f());
            state.velocity.set(velocity.x, 0, velocity.z);
        }

        @Override
        protected void followBody(MoveState state) {
            Vector3d at = body.position(new Vector3d());
            entity.setPos(at.x, at.y - below, at.z);
        }

        @Override
        protected void drive(MoveState state, boolean groundMode) {
            drives++;
            Vector3f now = body.linearVelocity(new Vector3f());
            body.setLinearVelocity(state.velocity.x, now.y, state.velocity.z);
        }

        @Override
        protected void push(float vx, float vy, float vz) {
            Vector3f now = body.linearVelocity(new Vector3f());
            body.setLinearVelocity(now.x + vx, now.y + vy, now.z + vz);
        }

        @Override
        protected void holdStill() {
            body.setLinearVelocity(0, 0, 0);
        }

        @Override
        protected void letGo() {
            lettingGo++;
        }

        @Override
        protected Memo remember(@Nullable Memo into) {
            return NOTHING;
        }

        @Override
        protected void rewind(Memo memo) {}

        @Override
        protected void keepTheBody() {}

        @Override
        public double x() {
            return moves.x();
        }

        @Override
        public double y() {
            return moves.y();
        }

        @Override
        public double z() {
            return moves.z();
        }

        @Override
        public float yaw() {
            return moves.yaw();
        }

        @Override
        public float pitch() {
            return moves.pitch();
        }

        @Override
        public void setLookRotation(float yaw, float pitch) {
            moves.setLookRotation(yaw, pitch);
        }

        @Override
        public void teleportTo(double x, double y, double z) {
            moves.teleportTo(x, y, z);
            body.setTransform(x, y + below, z, body.rotation(new Quaternionf()), true);
        }

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            moves.sweep(delta, out);
        }

        @Override
        public void sweep(Vector3f delta, Vector3fc up, SweepResult out) {
            moves.sweep(delta, up, out);
        }

        @Override
        public float floorBelow(float maxDistance, Vector3fc up) {
            return moves.floorBelow(maxDistance, up);
        }

        @Override
        public float floorBelow(float maxDistance) {
            return moves.floorBelow(maxDistance);
        }

        @Override
        public boolean isFree(Vector3f offset) {
            return moves.isFree(offset);
        }

        @Override
        public void putDown(float distance, Vector3fc up, SweepResult out) {
            moves.putDown(distance, up, out);
        }

        @Override
        public void putDown(float distance, SweepResult out) {
            moves.putDown(distance, out);
        }
    }

    /** Moves its entity by its prefab's root rigid body on the physics backend, as a car's mover moves its car. */
    private static final class PrefabBodyMover extends CharacterMovementComponent {
        static final String TYPE = "es_test_prefab_body_mover";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected PhysicsBodyTarget createPhysicsTarget(Entity entity) {
            RigidBodyComponent root = RigidBodyComponent.rootOf(this);
            LevelPhysics physics = LevelPhysics.of(entity.level());
            return root == null || physics == null ? null : PrefabBodyTarget.take(entity, physics, root);
        }

        @Override
        public String physicsBodyName() {
            return RigidBodyComponent.BODY_NAME;
        }
    }

    /** The prefab's root rigid body, taken rather than made, and weighed at a mass of its own as a car weighs its. */
    private static final class PrefabBodyTarget extends BoxTarget implements RigidBodyComponent.MoverHold {
        static final float MASS = 123f;

        private final RigidBodyComponent root;
        int weighings;

        private PrefabBodyTarget(Entity entity, LevelPhysics physics, RigidBodyComponent root) {
            super(entity, physics, 0f);
            this.root = root;
        }

        @Nullable
        static PrefabBodyTarget take(Entity entity, LevelPhysics physics, RigidBodyComponent root) {
            PrefabBodyTarget target = new PrefabBodyTarget(entity, physics, root);
            target.body = root.takeForMover(target);
            return target.body == null ? null : target;
        }

        @Override
        public void onWeighed(MassData data) {
            weighings++;
            data.inertia.scale(MASS / data.mass);
            data.mass = MASS;
        }

        @Override
        public boolean isFor(Entity entity) {
            return !destroyed
                    && entity == this.entity
                    && root.isHeldBy(this)
                    && root.currentBody() == body
                    && LevelPhysics.existing(entity.level()) == physics;
        }

        @Override
        public void destroy() {
            if (!destroyed) {
                destroyed = true;
                root.giveBack(this);
            }
        }
    }

    /**
     * A mover whose body is its prefab's colliders (a car's): its target takes the root rigid body rather than make one
     * — on the physics backend, simulating, named and tagged as the mover's, weighed as the target says — and the mover,
     * not the body, puts the entity where the body is. Riding, and off the backend, the body follows the entity: the
     * mover moves it, never the body.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aMoverTakesItsPrefabsRigidBody(GameTestHelper helper) {
        if (LevelPhysics.of(helper.getLevel()) == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        ESComponents.register(PrefabBodyMover.TYPE, PrefabBodyMover::new);
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity car = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(car, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new PrefabBodyMover());
            // standing on its origin, as the target puts the entity there
            root.addComponent(collider(EsShape.Kind.BOX, 0.9f, 0.3f, 1.8f, 0f, 0.3f, 0f, 0f));
            root.addComponent(collider(EsShape.Kind.BOX, 0.7f, 0.25f, 0.8f, 0f, 0.85f, -0.2f, 0f));
            root.addComponent(collider(EsShape.Kind.CAPSULE, 0.2f, 0.5f, 0f, 0.3f, 0.2f, 1.2f, 90f));
            root.addComponent(new RigidBodyComponent());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(car);
        RigidBodyComponent rigid = tree == null ? null : tree.root().getComponent(RigidBodyComponent.class);
        assertTrue(helper, "the tree built", mover instanceof PrefabBodyMover && rigid != null);
        PrefabBodyTarget[] taken = new PrefabBodyTarget[1];
        boolean[] driving = new boolean[1];
        double[] from = new double[1];
        Pig[] pig = new Pig[1];
        helper.onEachTick(() -> {
            if (driving[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(rigid.currentBody() != null, "its body made"))
                .thenExecute(() -> {
                    Body body = rigid.currentBody();
                    assertTrue(
                            helper,
                            "⭐ off the physics backend, a body its mover names follows the entity, not drives it",
                            !rigid.isMoversBody() && !rigid.drivesEntity() && body.type() == BodyType.KINEMATIC);
                    mover.setRigidBodies(RigidBodyInteraction.PHYSICS);
                })
                .thenWaitUntil(() -> helper.assertTrue(mover.target() instanceof PrefabBodyTarget, "taken"))
                .thenExecute(() -> {
                    taken[0] = (PrefabBodyTarget) mover.target();
                    Body body = taken[0].body();
                    // the target weighs it at its own mass: the inertia scaled with it
                    MassData box3d = body.massData(new MassData());
                    MassData worked = rigid.massProperties(new MassData());
                    float ratio = PrefabBodyTarget.MASS / worked.mass;
                    assertTrue(
                            helper,
                            "⭐ weighed without a body as Box3D weighs its body: " + worked.inertia + " x " + ratio
                                    + " / " + box3d.inertia,
                            Math.abs(worked.centerY - box3d.centerY) < 1.0E-4f
                                    && Math.abs(worked.centerZ - box3d.centerZ) < 1.0E-4f
                                    && near(
                                            new Matrix3f(worked.inertia).scale(ratio),
                                            box3d.inertia,
                                            1.0E-3f * box3d.inertia.m00));
                    Matrix3f before = new Matrix3f(box3d.inertia);
                    rigid.setInertiaTensorScale(new Vector3f(2f, 1f, 1f));
                    Matrix3f after = body.massData(new MassData()).inertia;
                    float half = 0.5f * (before.m00 + before.m11 + before.m22);
                    assertTrue(
                            helper,
                            "⭐ stretched twice along X, as Chaos scales it: harder about Y and Z, about X as it was",
                            Math.abs(after.m00 - before.m00) < 1.0E-3f * before.m00
                                    && Math.abs(after.m11 - (before.m11 + 3f * (half - before.m00)))
                                            < 1.0E-3f * after.m11
                                    && after.m22 > before.m22);
                    rigid.setInertiaTensorScale(new Vector3f(1f, 1f, 1f));
                    assertTrue(
                            helper,
                            "⭐ the prefab's body, taken rather than made",
                            body == rigid.currentBody() && rigid.isHeldBy(taken[0]) && rigid.isMoversBody());
                    assertTrue(
                            helper,
                            "named and tagged as the mover's, simulating",
                            RigidBodyComponent.BODY_NAME.equals(body.name())
                                    && body.tag() == EntityShapes.tagOf(car)
                                    && body.type() == BodyType.DYNAMIC);
                    assertTrue(
                            helper,
                            "⭐ weighed as the mover says: " + body.mass() + " kg",
                            taken[0].weighings > 0
                                    && Math.abs(body.mass() - PrefabBodyTarget.MASS) < 1.0E-3f
                                    && Math.abs(rigid.getMass() - PrefabBodyTarget.MASS) < 1.0E-3f);
                    assertTrue(helper, "it no longer drives the entity", !rigid.drivesEntity());
                    assertTrue(
                            helper,
                            "⭐ but the entity is where it is: a radial push on it is not given the mover again",
                            rigid.movesEntityNow() && RigidBodies.drivesEntity(car));
                    from[0] = car.getZ();
                    driving[0] = true;
                })
                .thenExecuteAfter(20, () -> {
                    driving[0] = false;
                    Vector3d at = taken[0].body().position(new Vector3d());
                    double went = at.z - from[0];
                    assertTrue(
                            helper,
                            "⭐ the body went where it was driven: " + went + " in " + taken[0].drives + " drives",
                            went > 1.0);
                    assertTrue(
                            helper,
                            "the mover put the entity where it is",
                            Math.abs(car.getZ() - at.z) < 0.5 && taken[0].pulls >= 20);
                    assertTrue(
                            helper,
                            "⭐ and the body did not move its object",
                            tree.root().transform().localPosition().lengthSquared() < 1.0E-8f);
                    pig[0] = helper.spawn(EntityType.PIG, new BlockPos(5, 2, 5));
                    assertTrue(helper, "it got on the pig", car.startRiding(pig[0], true));
                })
                .thenExecuteAfter(3, () -> {
                    Body body = rigid.currentBody();
                    assertTrue(
                            helper,
                            "⭐ riding, the mover lets go of it and it follows the entity",
                            !(mover.target() instanceof PrefabBodyTarget)
                                    && body != null
                                    && body.type() == BodyType.KINEMATIC
                                    && !rigid.drivesEntity());
                })
                .thenWaitUntil(() -> {
                    Vector3d at = rigid.currentBody().position(new Vector3d());
                    helper.assertTrue(
                            at.distance(car.getX(), car.getY(), car.getZ()) < 0.5,
                            "the body follows the entity: " + at + " / " + car.position() + ", the pig at "
                                    + pig[0].position());
                })
                .thenExecute(() -> {
                    car.stopRiding();
                    pig[0].discard();
                })
                .thenWaitUntil(() -> helper.assertTrue(mover.target() instanceof PrefabBodyTarget, "taken again"))
                .thenExecute(() -> mover.setRigidBodies(RigidBodyInteraction.WALLS))
                .thenExecuteAfter(2, () -> {
                    Body body = rigid.currentBody();
                    assertTrue(
                            helper,
                            "⭐ off the backend: given back, untagged, following the entity again",
                            !(mover.target() instanceof PrefabBodyTarget)
                                    && body != null
                                    && body.type() == BodyType.KINEMATIC
                                    && body.tag() == 0
                                    && !rigid.drivesEntity()
                                    && !rigid.isHeldBy(taken[0]));
                    mover.setEnabled(false);
                })
                .thenExecuteAfter(2, () -> {
                    Body body = rigid.currentBody();
                    assertTrue(
                            helper,
                            "⭐ its mover switched off: the body is the entity's driver, simulating",
                            body.type() == BodyType.DYNAMIC && rigid.drivesEntity());
                    mover.setEnabled(true);
                })
                .thenExecuteAfter(2, () -> {
                    Body body = rigid.currentBody();
                    assertTrue(
                            helper,
                            "⭐ and on again: following the entity once more",
                            body.type() == BodyType.KINEMATIC && !rigid.drivesEntity());
                })
                .thenSucceed();
    }

    /**
     * Worn by a living entity — a car played as the player — the body its mover has taken simulates and moves it, as on
     * an entity of its own: a living host's root body follows it only while no mover holds the body. Held and following
     * both, the car was put back where the entity stood each tick and never went anywhere.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aMoverTakesItsPrefabsRigidBodyOnALivingHost(GameTestHelper helper) {
        if (LevelPhysics.of(helper.getLevel()) == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        ESComponents.register(PrefabBodyMover.TYPE, PrefabBodyMover::new);
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.REPLACE, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new PrefabBodyMover());
            root.addComponent(collider(EsShape.Kind.BOX, 0.9f, 0.3f, 1.8f, 0f, 0.3f, 0f, 0f));
            root.addComponent(new RigidBodyComponent());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(pig);
        RigidBodyComponent rigid = tree == null ? null : tree.root().getComponent(RigidBodyComponent.class);
        assertTrue(helper, "the tree built", mover instanceof PrefabBodyMover && rigid != null);
        boolean[] driving = new boolean[1];
        double[] from = new double[1];
        helper.onEachTick(() -> {
            if (driving[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(rigid.currentBody() != null, "its body made"))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "before its mover takes it, it follows the pig",
                            rigid.currentBody().type() == BodyType.KINEMATIC && !RigidBodies.drivesEntity(pig));
                    mover.setRigidBodies(RigidBodyInteraction.PHYSICS);
                })
                .thenWaitUntil(() -> helper.assertTrue(mover.target() instanceof PrefabBodyTarget, "taken"))
                .thenExecute(() -> {
                    Body body = ((PrefabBodyTarget) mover.target()).body();
                    assertTrue(
                            helper,
                            "⭐ taken on a living host, it simulates: " + body.type(),
                            body == rigid.currentBody() && body.type() == BodyType.DYNAMIC);
                    // a radial push reaches the body and leaves the mover alone: pushed once, not twice
                    assertTrue(
                            helper,
                            "⭐ and the entity goes where it goes",
                            rigid.movesEntityNow() && RigidBodies.drivesEntity(pig));
                    from[0] = pig.getZ();
                    driving[0] = true;
                })
                .thenExecuteAfter(20, () -> {
                    driving[0] = false;
                    double went = pig.getZ() - from[0];
                    assertTrue(helper, "⭐ and the pig went where it was driven: " + went, went > 1.0);
                    mover.setRigidBodies(RigidBodyInteraction.WALLS);
                })
                .thenExecuteAfter(
                        2,
                        () -> assertTrue(
                                helper,
                                "given back, it follows the pig again",
                                rigid.currentBody() != null
                                        && rigid.currentBody().type() == BodyType.KINEMATIC
                                        && !RigidBodies.drivesEntity(pig)))
                .thenSucceed();
    }

    private static boolean near(Matrix3f a, Matrix3f b, float within) {
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                if (Math.abs(a.get(column, row) - b.get(column, row)) > within) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A collider of physics, {@code kind} of those sizes, at {@code (x, y, z)}, turned {@code roll} about Z. */
    private static ColliderComponent collider(
            EsShape.Kind kind, float a, float b, float c, float x, float y, float z, float roll) {
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = kind;
        if (kind == EsShape.Kind.BOX) {
            collider.shape().halfExtents.set(a, b, c);
        } else {
            collider.shape().radius = a;
            collider.shape().halfHeight = b;
        }
        collider.offset().set(x, y, z);
        collider.rotationDegrees().set(0f, 0f, roll);
        collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        return collider;
    }

    /**
     * A mover gives the body it moves on the physics backend (a car's, here a box): made through it, named as it says,
     * run by the mover each tick and moving the entity, no proxy for it — nor for whoever rides it — and let go of and
     * gone when the backend is switched off.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aMoverGivesTheBodyItMovesInThePhysics(GameTestHelper helper) {
        if (LevelPhysics.of(helper.getLevel()) == null) {
            helper.fail("Box3D is not available: physics could not start");
            return;
        }
        ESComponents.register(BoxMover.TYPE, BoxMover::new);
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity car = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        MoverPrefabs.giveBody(car, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new BoxMover());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(car);
        assertTrue(helper, "the tree built", mover instanceof BoxMover);
        mover.setRigidBodies(RigidBodyInteraction.PHYSICS);
        boolean[] driving = new boolean[1];
        double[] from = new double[1];
        BoxTarget[] box = new BoxTarget[1];
        helper.onEachTick(() -> {
            if (driving[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(mover.target() instanceof BoxTarget, "its own body made"))
                .thenExecute(() -> {
                    box[0] = (BoxTarget) mover.target();
                    assertTrue(
                            helper,
                            "named as its mover says, tagged as its entity",
                            BoxTarget.NAME.equals(box[0].body().name())
                                    && box[0].body().tag() == EntityShapes.tagOf(car));
                    assertTrue(
                            helper,
                            "⭐ a body of the physics, with no proxy besides",
                            PhysicsBodyTarget.movesInThePhysics(car) && EntityShapes.isExcluded(car));
                    Pig rider = helper.spawn(EntityType.PIG, new BlockPos(2, 4, 2));
                    assertTrue(helper, "the pig got on", rider.startRiding(car, true));
                    assertTrue(
                            helper,
                            "⭐ whoever rides it has no proxy to push it with",
                            PhysicsBodyTarget.movesInThePhysics(rider) && EntityShapes.isExcluded(rider));
                    rider.discard();
                    from[0] = car.getZ();
                    driving[0] = true;
                })
                .thenExecuteAfter(20, () -> {
                    driving[0] = false;
                    assertTrue(helper, "run by the mover every tick", box[0].pulls >= 20 && box[0].drives >= 20);
                    double went = box[0].body().position(new Vector3d()).z - (from[0]);
                    assertTrue(helper, "⭐ the box went where it was driven: " + went, went > 1.0);
                    assertTrue(
                            helper,
                            "and the entity with it",
                            Math.abs(car.getZ() - (box[0].body().position(new Vector3d()).z)) < 0.5);
                    mover.setRigidBodies(RigidBodyInteraction.WALLS);
                })
                .thenExecuteAfter(2, () -> {
                    assertTrue(helper, "off: the entity's own again", !(mover.target() instanceof BoxTarget));
                    assertTrue(
                            helper,
                            "⭐ its body let go of and gone",
                            box[0].lettingGo == 1 && !box[0].body().isValid());
                    assertTrue(helper, "and its proxy back", !EntityShapes.isExcluded(car));
                })
                .thenSucceed();
    }

    private static StudioEntity body(GameTestHelper helper, BlockPos at, Supplier<MovementComponent> mover) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(mover.get());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new ControllerComponent());
            return root;
        });
        return entity;
    }

    /** "Nothing asked", numbered, claiming the body is where it is, turned {@code yawOff} from how it faces. */
    private static MoveBatch claim(StudioEntity entity, int seq, float yawOff) {
        MoveState state = entity.movement().state();
        return new MoveBatch(
                1,
                List.of(MoveIntent.NONE.withSeq(seq)),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                state.yaw + yawOff,
                state.modeId,
                MoveBatch.trackOf(state),
                MoveBatch.modifiersOf(state),
                entity.movement().baseClaim());
    }

    /**
     * The server asks the mover whether the client's claim agrees: a mover comparing its heading corrects a client
     * facing ten degrees off in the right place, ES's own does not, and neither corrects two degrees.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aMoverDecidesWhatACorrectionCompares(GameTestHelper helper) {
        ESComponents.register(HeadingMover.TYPE, HeadingMover::new);
        StudioEntity car = body(helper, new BlockPos(2, 2, 2), HeadingMover::new);
        StudioEntity walker = body(helper, new BlockPos(5, 2, 4), CharacterMovementComponent::new);
        MovementComponent carMover = ESEntityRuntime.mover(car);
        MovementComponent walkerMover = ESEntityRuntime.mover(walker);
        assertTrue(helper, "the trees built", carMover instanceof HeadingMover && walkerMover != null);
        for (int seq = 0; seq < 6; seq++) {
            carMover.prediction().receive(claim(car, seq, 0f));
            walkerMover.prediction().receive(claim(walker, seq, 0f));
            ESGameTestHelpers.tick(car);
            ESGameTestHelpers.tick(walker);
        }
        // whatever the settling left, out of the way of the cooldown
        carMover.prediction().correctionFor(carMover, car);
        walkerMover.prediction().correctionFor(walkerMover, walker);
        for (int seq = 6; seq < 20; seq++) {
            carMover.prediction().receive(claim(car, seq, 0f));
            walkerMover.prediction().receive(claim(walker, seq, 0f));
            ESGameTestHelpers.tick(car);
            ESGameTestHelpers.tick(walker);
            carMover.prediction().correctionFor(carMover, car);
            walkerMover.prediction().correctionFor(walkerMover, walker);
        }

        carMover.prediction().receive(claim(car, 20, 2f));
        walkerMover.prediction().receive(claim(walker, 20, 10f));
        ESGameTestHelpers.tick(car);
        ESGameTestHelpers.tick(walker);
        assertTrue(
                helper,
                "two degrees off is within a heading mover's tolerance",
                carMover.prediction().correctionFor(carMover, car) == null);
        assertTrue(
                helper,
                "⭐ ES's own mover does not compare the heading",
                walkerMover.prediction().correctionFor(walkerMover, walker) == null);

        carMover.prediction().receive(claim(car, 21, 10f));
        ESGameTestHelpers.tick(car);
        assertTrue(
                helper,
                "⭐ a mover comparing its heading corrects ten degrees off in the right place",
                carMover.prediction().correctionFor(carMover, car) != null);
        helper.succeed();
    }
}

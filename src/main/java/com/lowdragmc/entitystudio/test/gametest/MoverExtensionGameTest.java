package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnd;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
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
    private static final class BoxTarget extends PhysicsBodyTarget {
        static final String NAME = "estest:box";
        static final float HALF = 0.4f;
        private static final Memo NOTHING = new Memo() {};

        private final Entity entity;
        private final LevelPhysics physics;
        private final Body body;
        private final EntityMovementTarget moves;
        int pulls, drives, lettingGo;
        private boolean destroyed;

        BoxTarget(Entity entity, LevelPhysics physics) {
            this.entity = entity;
            this.physics = physics;
            this.moves = new EntityMovementTarget(entity);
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
            entity.setPos(at.x, at.y - HALF, at.z);
            Vector3f velocity = body.linearVelocity(new Vector3f());
            state.velocity.set(velocity.x, 0, velocity.z);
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
            body.setTransform(x, y + HALF, z, new Quaternionf(), true);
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

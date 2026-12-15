package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.movement.base.BasedMovementLibrary;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DBodyKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityAuthority;
import com.lowdragmc.minebox3d.mc.entity.EntityBases;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * An EntityStudio body standing on a MineBox3D rigid body (doc 58-3a): found through what MineBox3D knows of the
 * move that put it down, carried by EntityStudio's own carry — after MineBox3D has stepped, so drawn on the deck the
 * same tick — and MineBox3D told the body is the server's and carries itself.
 *
 * <p>Run on the level's own ticks, not driven by hand: the deck moves when MineBox3D steps, at the end of the level's
 * tick, and the carry after it is the thing under test. Each in a batch of its own, as MineBox3D's are: a deck sailing
 * a few blocks would otherwise sail into the next test's area.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RigidBaseGameTest {

    private RigidBaseGameTest() {}

    /**
     * A body rides a moving deck, drawn on it every tick: where it stands on the deck does not change by a
     * hair while the deck goes four blocks — the deck moves after the body's own tick, and the carry after the level's
     * tick takes the body along before anything draws it; without that carry it would stand a tick's travel behind, and
     * twice that if carried twice.
     */
    @GameTest(template = "empty", batch = "es_rigid_along", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyRidesAMovingDeckTheSameTick(GameTestHelper helper) {
        area(helper, 12, 5);
        Body deck = deck(helper, 3.5, 3.0, 2.5, 1.5f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 3.4, 2.5);
        CharacterMovementComponent mover = rider.movement();
        Vec3[] start = new Vec3[1];
        double[] worst = new double[1];
        boolean[] sailing = new boolean[1];
        helper.onEachTick(() -> {
            if (sailing[0]) {
                worst[0] = Math.max(worst[0], offset(rider, deck).distanceTo(start[0]));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> {
                    start[0] = offset(rider, deck);
                    deck.setLinearVelocity(3, 0, 0);
                    sailing[0] = true;
                })
                .thenExecuteAfter(30, () -> {
                    sailing[0] = false;
                    double went = deck.position(new Vector3d()).x - helper.absoluteVec(new Vec3(3.5, 0, 0)).x;
                    helper.assertTrue(went > 4, "the deck went along: " + went);
                    helper.assertTrue(worst[0] < 0.02, "and the body with it, every tick: off by at most " + worst[0]);
                    helper.assertTrue(onDeck(helper, rider, mover), "on it all along");
                    deck.setLinearVelocity(0, 0, 0);
                    finish(helper, deck, rider, 12, 5);
                });
    }

    /**
     * A rising deck lifts the body once: MineBox3D pushes an entity out of a body that moved into it before
     * the entity moves — and the carry is that same lift, so out of its own base a body EntityStudio carries is not
     * pushed, or it would be lifted twice and stand hovering above the deck.
     */
    @GameTest(template = "empty", batch = "es_rigid_lift", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aRisingDeckLiftsTheBodyOnce(GameTestHelper helper) {
        area(helper, 7, 5);
        Body deck = deck(helper, 3.5, 2.5, 2.5, 1.5f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 2.9, 2.5);
        CharacterMovementComponent mover = rider.movement();
        Vec3[] start = new Vec3[1];
        double[] worst = new double[1];
        boolean[] rising = new boolean[1];
        helper.onEachTick(() -> {
            if (rising[0]) {
                worst[0] = Math.max(worst[0], Math.abs(offset(rider, deck).y - start[0].y));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> {
                    start[0] = offset(rider, deck);
                    deck.setLinearVelocity(0, 2, 0);
                    rising[0] = true;
                })
                .thenExecuteAfter(20, () -> {
                    rising[0] = false;
                    deck.setLinearVelocity(0, 0, 0);
                    helper.assertTrue(
                            worst[0] < 0.02, "standing on the deck all the way up, off by at most " + worst[0]);
                    helper.assertTrue(onDeck(helper, rider, mover), "on it all along");
                    finish(helper, deck, rider, 7, 5);
                });
    }

    /**
     * A body whose up is tipped is not swept by {@code Entity.move}, so what MineBox3D kept of the deck it stood on goes
     * stale: it finds the deck along its own down instead (doc 58 §16) — on it while it stands on it, and on nothing once
     * it has walked off it onto the floor, whatever MineBox3D still keeps.
     */
    @GameTest(template = "empty", batch = "es_rigid_tipped", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aTippedBodyFindsItsDeckAlongItsOwnDown(GameTestHelper helper) {
        area(helper, 9, 5);
        Body deck = deck(helper, 3.5, 2.5, 2.5, 1.5f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 2.9, 2.5);
        CharacterMovementComponent mover = rider.movement();
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(1f, 0f, 0f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> mover.setUpDirectionOverride(true, new Vector3f(0.17f, 0.985f, 0f)))
                .thenExecuteAfter(
                        3,
                        () -> helper.assertTrue(
                                onDeck(helper, rider, mover),
                                "tipped, still on the deck it stands on: "
                                        + mover.state().movementBase()))
                .thenExecute(() -> walking[0] = true)
                .thenWaitUntil(() -> helper.assertTrue(
                        rider.getX() > deck.position(new Vector3d()).x + 2.5, "walked off the deck's edge"))
                .thenExecute(() -> walking[0] = false)
                .thenWaitUntil(() -> helper.assertTrue(
                        mover.isGrounded() && !mover.state().hasMovementBase(),
                        "down on the floor and on nothing: " + mover.state().movementBase()))
                .thenExecute(() -> {
                    mover.setUpDirectionOverride(false, new Vector3f(0f, 1f, 0f));
                    finish(helper, deck, rider, 9, 5);
                });
    }

    /** A turning deck swings the body round and turns it — about up, a quarter turn a quarter turn. */
    @GameTest(template = "empty", batch = "es_rigid_turn", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aTurningDeckSwingsAndTurnsTheBody(GameTestHelper helper) {
        area(helper, 7, 7);
        Body deck = deck(helper, 3.5, 3.0, 3.5, 1.5f, 0.25f, 1.5f, new Quaternionf());
        StudioEntity rider = rider(helper, 4.5, 3.4, 3.5); // a block east of the middle
        CharacterMovementComponent mover = rider.movement();
        float[] yaw = new float[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> {
                    yaw[0] = mover.state().yaw;
                    deck.setAngularVelocity(
                            0, (float) (Math.PI / 2), 0); // counter-clockwise from above, a quarter a second
                })
                .thenExecuteAfter(20, () -> {
                    deck.setAngularVelocity(0, 0, 0);
                    // a quarter turn about +Y takes east (+X) to north (−Z)
                    Vec3 now = offset(rider, deck);
                    helper.assertTrue(
                            Math.abs(now.x) < 0.1 && Math.abs(now.z + 1) < 0.1, "swung round a quarter: " + now);
                    float turned = Mth.wrapDegrees(mover.state().yaw - yaw[0]);
                    helper.assertTrue(
                            Math.abs(turned + 90) < 5, "and turned with it (yaw turns the other way): " + turned);
                    finish(helper, deck, rider, 7, 7);
                });
    }

    /** A deck that goes along tilted carries the body standing on its slope — the rotation a yaw could not hold. */
    @GameTest(template = "empty", batch = "es_rigid_tilted", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aTiltedDeckCarriesTheBody(GameTestHelper helper) {
        area(helper, 12, 5);
        Quaternionf tilt = new Quaternionf().rotationAxis((float) Math.toRadians(10), 1, 0, 0);
        Body deck = deck(helper, 3.5, 3.0, 2.5, 1.5f, 0.25f, 1.5f, tilt);
        StudioEntity rider = rider(helper, 3.5, 3.6, 2.5);
        CharacterMovementComponent mover = rider.movement();
        Vec3[] start = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the tilted deck"))
                .thenIdle(10)
                .thenExecute(() -> {
                    Quaternionf told = BasedMovementLibrary.getMovementBaseTransform(mover.getMovementBase())
                            .rotation();
                    helper.assertTrue(
                            Math.abs(told.dot(tilt)) > 0.99999f,
                            "a rigid body is told as it is turned, without an entity's half turn: " + told);
                    start[0] = offset(rider, deck);
                    deck.setLinearVelocity(2, 0, 0);
                })
                .thenExecuteAfter(30, () -> {
                    deck.setLinearVelocity(0, 0, 0);
                    Vec3 now = offset(rider, deck);
                    helper.assertTrue(
                            now.distanceTo(start[0]) < 0.05,
                            "where it stood on the slope: " + start[0] + " then, " + now + " now");
                    helper.assertTrue(onDeck(helper, rider, mover), "on it all along");
                    finish(helper, deck, rider, 12, 5);
                });
    }

    /** A jump off a moving deck takes the deck's speed under the feet — MineBox3D's own point velocity. */
    @GameTest(template = "empty", batch = "es_rigid_jump", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aJumpOffAMovingDeckTakesItsSpeed(GameTestHelper helper) {
        area(helper, 12, 5);
        Body deck = deck(helper, 3.5, 3.0, 2.5, 2.5f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 3.4, 2.5);
        CharacterMovementComponent mover = rider.movement();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> deck.setLinearVelocity(3, 0, 0))
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(mover.jump(), "it can jump"))
                .thenExecuteAfter(1, () -> {
                    float kept = mover.state().velocity.x;
                    helper.assertTrue(!mover.isGrounded(), "in the air");
                    // the deck's 3, less a tick or two of the air's braking (0.4 a tick)
                    helper.assertTrue(kept > 2.1f && kept <= 3.001f, "with the deck's speed: " + kept);
                    deck.setLinearVelocity(0, 0, 0);
                    finish(helper, deck, rider, 12, 5);
                });
    }

    /**
     * A body carried into a wall is stopped by it and slides on the deck, rather than being put through it — and
     * the deck goes on under it.
     */
    @GameTest(template = "empty", batch = "es_rigid_wall", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyCarriedIntoAWallSlidesOnTheDeck(GameTestHelper helper) {
        area(helper, 12, 5);
        Body deck = deck(helper, 3.5, 3.0, 2.5, 2.0f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 3.4, 2.5);
        CharacterMovementComponent mover = rider.movement();
        double wall = helper.absoluteVec(new Vec3(6, 0, 0)).x; // the west face of a wall at x = 6
        double[] furthest = new double[] {Double.NEGATIVE_INFINITY};
        helper.onEachTick(() -> furthest[0] = Math.max(furthest[0], rider.getBoundingBox().maxX));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> {
                    for (int y = 3; y <= 5; y++) {
                        for (int z = 1; z <= 3; z++) {
                            helper.setBlock(new BlockPos(6, y, z), Blocks.STONE);
                        }
                    }
                    deck.setLinearVelocity(2, 0, 0);
                })
                .thenExecuteAfter(25, () -> {
                    deck.setLinearVelocity(0, 0, 0);
                    helper.assertTrue(
                            furthest[0] <= wall + 1e-3,
                            "never through the wall: its east side reached " + furthest[0] + " against the wall at "
                                    + wall);
                    // the deck's middle went from under its feet to the wall: it stands against the wall, the deck's
                    // middle 0.4 beyond it
                    Vec3 now = offset(rider, deck);
                    helper.assertTrue(now.x < -0.3, "slid back along the deck as it went on: " + now);
                    finish(helper, deck, rider, 12, 5);
                });
    }

    /**
     * A body put elsewhere is not swung about the turning deck it was put off: what MineBox3D kept of the
     * deck it stood on is not cleared for a body it does not carry, and taken for what it still stood on, the next tick
     * swung it about the deck with the teleport's distance for a lever. Checked against where the feet are now, it is
     * left where it was put.
     */
    @GameTest(template = "empty", batch = "es_rigid_put", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyPutElsewhereIsNotSwungAboutItsDeck(GameTestHelper helper) {
        area(helper, 12, 7);
        Body deck = deck(helper, 3.5, 3.0, 3.5, 1.5f, 0.25f, 1.5f, new Quaternionf());
        StudioEntity rider = rider(helper, 4.5, 3.4, 3.5);
        CharacterMovementComponent mover = rider.movement();
        Vec3[] put = new Vec3[1];
        double[] worst = new double[1];
        helper.onEachTick(() -> {
            if (put[0] != null) {
                worst[0] = Math.max(worst[0], Math.hypot(rider.getX() - put[0].x, rider.getZ() - put[0].z));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> deck.setAngularVelocity(0, (float) (Math.PI / 2), 0))
                .thenIdle(5)
                .thenExecute(() -> {
                    put[0] = helper.absoluteVec(new Vec3(10.5, 2.0, 3.5));
                    rider.teleportTo(put[0].x, put[0].y, put[0].z);
                })
                .thenExecuteAfter(6, () -> {
                    deck.setAngularVelocity(0, 0, 0);
                    helper.assertTrue(worst[0] < 0.05, "left where it was put: off by at most " + worst[0]);
                    helper.assertTrue(
                            !mover.state().hasMovementBase(),
                            "and on nothing: " + mover.state().movementBase());
                    finish(helper, deck, rider, 12, 7);
                });
    }

    /**
     * MineBox3D lets a deck be the body's own only while EntityStudio carries it there: in the air off it the
     * body is not carried, and a lift rising into it must push it out as any body does — let be as its base, it sank
     * into the lift. MineBox3D still keeps the deck as where it jumped from.
     */
    @GameTest(template = "empty", batch = "es_rigid_carrying", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aDeckIsTheBodysOwnOnlyWhileItCarriesIt(GameTestHelper helper) {
        area(helper, 7, 5);
        Body deck = deck(helper, 3.5, 2.5, 2.5, 1.5f, 0.25f, 1.0f, new Quaternionf());
        StudioEntity rider = rider(helper, 3.5, 2.9, 2.5);
        CharacterMovementComponent mover = rider.movement();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck"))
                .thenExecute(() -> {
                    helper.assertTrue(EntityBases.carryingBase(rider) == deck, "carried by the deck: its own");
                    helper.assertTrue(mover.jump(), "it can jump");
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(!mover.isGrounded() && !mover.state().isCarriedByBase(), "in the air off it");
                    helper.assertTrue(EntityBases.baseOf(rider) == deck, "MineBox3D keeps where it jumped from");
                    helper.assertTrue(EntityBases.carryingBase(rider) == null, "but the deck is no longer its own");
                    finish(helper, deck, rider, 7, 5);
                });
    }

    /**
     * A body standing on a wall stands on a rigid deck's side, and rides it (doc 58 §16): swept exactly against
     * the deck — touching it, not a few millimetres off, not in it — found as its base along its own down, and carried
     * along the wall with it every tick, its carry swept through the deck it rides.
     */
    @GameTest(template = "empty", batch = "es_rigid_wall_walker", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallStandsOnADecksSideAndRidesIt(GameTestHelper helper) {
        area(helper, 9, 12);
        // a deck stood on end: its east face, at x = 2.75, is the wall the body stands on
        Body deck = deck(helper, 2.5, 4.0, 3.5, 0.25f, 1.5f, 1.5f, new Quaternionf());
        StudioEntity rider = rider(helper, 4.2, 3.7, 3.5);
        CharacterMovementComponent mover = rider.movement();
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        double face = helper.absoluteVec(new Vec3(2.75, 0, 0)).x;
        Vec3[] start = new Vec3[1];
        double[] worst = new double[1];
        double[] deepest = new double[1];
        boolean[] sailing = new boolean[1];
        helper.onEachTick(() -> {
            if (start[0] != null) {
                deepest[0] = Math.max(deepest[0], face - rider.getBoundingBox().minX);
            }
            if (sailing[0]) {
                worst[0] = Math.max(worst[0], offset(rider, deck).distanceTo(start[0]));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        rider.tickCount > 2
                                && mover.isGrounded()
                                && mover.state().isCarriedByBase()
                                && mover.state().movementBaseKind()
                                        == MovementBaseKinds.indexOf(MineBox3DBodyKind.INSTANCE),
                        "the body stands on the deck's side: " + mover.state().movementBase()))
                .thenExecute(() -> {
                    start[0] = offset(rider, deck);
                    helper.assertTrue(
                            Math.abs(rider.getBoundingBox().minX - face) < 1e-3,
                            "its feet on the deck's face, not off it or in it: "
                                    + (rider.getBoundingBox().minX - face));
                    deck.setLinearVelocity(0, 0, 2);
                    sailing[0] = true;
                })
                .thenExecuteAfter(30, () -> {
                    sailing[0] = false;
                    deck.setLinearVelocity(0, 0, 0);
                    helper.assertTrue(
                            worst[0] < 0.02, "carried along the wall with it every tick: off by at most " + worst[0]);
                    helper.assertTrue(deepest[0] < 1e-3, "and never into it: " + deepest[0]);
                    helper.assertTrue(mover.state().isCarriedByBase(), "on it all along");
                    mover.setGravityOverride(false, new Vector3f());
                    finish(helper, deck, rider, 9, 12);
                });
    }

    /**
     * A deck coming at a body standing on its side lifts it along its up, once a tick: the carry passes through the
     * deck that moved first (Unreal's MOVECOMP_IgnoreBases) rather than being stopped by it, and is not made twice.
     */
    @GameTest(template = "empty", batch = "es_rigid_wall_lift", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aDeckComingAtABodyOnItsSideLiftsItOnce(GameTestHelper helper) {
        liftedAlongItsUp(helper, true);
    }

    /** The same with nothing carried after the base's tick: the body's own tick's carry, before its modes, does it alone. */
    @GameTest(template = "empty", batch = "es_rigid_wall_lift_own", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aDeckComingAtABodyOnItsSideLiftsItInItsOwnTick(GameTestHelper helper) {
        liftedAlongItsUp(helper, false);
    }

    private static void liftedAlongItsUp(GameTestHelper helper, boolean basedMovement) {
        area(helper, 9, 9);
        Body deck = deck(helper, 2.5, 4.0, 3.5, 0.25f, 1.5f, 1.5f, new Quaternionf());
        StudioEntity rider = rider(helper, 4.2, 3.7, 3.5);
        CharacterMovementComponent mover = rider.movement();
        mover.setSupportsBasedMovement(basedMovement);
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        double[] above = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}; // the feet's least and most off the face
        boolean[] lifting = new boolean[1];
        helper.onEachTick(() -> {
            if (lifting[0]) {
                double face = deck.position(new Vector3d()).x + 0.25;
                double off = rider.getBoundingBox().minX - face;
                above[0] = Math.min(above[0], off);
                above[1] = Math.max(above[1], off);
            }
        });
        // a tick behind it with only its own tick's carry: the deck moves after the body's tick and is read here after
        // its step, a twentieth of a block into the body that its next tick carries it out of
        double lag = basedMovement ? 0.0 : 0.05;
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(onDeck(helper, rider, mover), "the body stands on the deck's side"))
                .thenExecute(() -> {
                    deck.setLinearVelocity(1, 0, 0);
                    lifting[0] = true;
                })
                .thenExecuteAfter(30, () -> {
                    lifting[0] = false;
                    deck.setLinearVelocity(0, 0, 0);
                    EntityStudio.LOGGER.info(
                            "[es] lifted along its up (based movement {}): feet {}..{} off the face",
                            basedMovement,
                            above[0],
                            above[1]);
                    helper.assertTrue(above[0] > -lag - 1e-3, "never further into the deck than its lag: " + above[0]);
                    helper.assertTrue(
                            above[1] < -lag + 1e-3, "and not lifted off it, as a carry made twice would: " + above[1]);
                    helper.assertTrue(mover.state().isCarriedByBase(), "on it all along");
                })
                .thenExecuteAfter(5, () -> {
                    double face = deck.position(new Vector3d()).x + 0.25;
                    helper.assertTrue(
                            Math.abs(rider.getBoundingBox().minX - face) < 1e-3,
                            "back on its face once it stops: " + (rider.getBoundingBox().minX - face));
                    mover.setGravityOverride(false, new Vector3f());
                    finish(helper, deck, rider, 9, 9);
                });
    }

    /**
     * A body walking along a wall is stopped by a rigid body in its way, rather than walking through it as it did
     * when only blocks were in a turned body's way.
     */
    @GameTest(template = "empty", batch = "es_rigid_wall_block", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyWalkingAlongAWallIsStoppedByABody(GameTestHelper helper) {
        area(helper, 7, 12);
        for (int y = 2; y <= 6; y++) {
            for (int z = 0; z <= 11; z++) {
                helper.setBlock(new BlockPos(0, y, z), Blocks.STONE);
            }
        }
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        // a still box on the wall, across the way: its near face at z = 7
        Vec3 at = helper.absoluteVec(new Vec3(1.6, 4.0, 7.5));
        Body block = physics.createBody(new BodyDef().position(at.x, at.y, at.z));
        block.createShape(new ShapeDef(), Geometry.Box.of(0.5f, 1.0f, 0.5f));
        StudioEntity walker = rider(helper, 2.0, 3.7, 3.0);
        CharacterMovementComponent mover = walker.movement();
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        double near = helper.absoluteVec(new Vec3(0, 0, 7.0)).z;
        double[] furthest = {Double.NEGATIVE_INFINITY};
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            furthest[0] = Math.max(furthest[0], walker.getBoundingBox().maxZ);
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(walker.tickCount > 2 && mover.isGrounded(), "standing on the wall"))
                .thenExecute(() -> walking[0] = true)
                .thenExecuteAfter(40, () -> {
                    walking[0] = false;
                    EntityStudio.LOGGER.info(
                            "[es] walked along the wall up to z {} against a body at {}", furthest[0], near);
                    helper.assertTrue(
                            furthest[0] <= near + 1e-3,
                            "stopped at the body: its front reached " + furthest[0] + " against the body's face at "
                                    + near);
                    helper.assertTrue(furthest[0] > near - 0.05, "and walked right up to it: " + furthest[0]);
                    mover.setGravityOverride(false, new Vector3f());
                    block.destroy();
                    walker.discard();
                    forceChunks(helper, 7, 12, false);
                    helper.succeed();
                });
    }

    /**
     * A driven body walking into a crate stops at it and leaves it be: the mover pushes no rigid body — Unreal's
     * Mover, which puts no force into physics bodies — so the crate is a wall to it, as a block is.
     */
    @GameTest(template = "empty", batch = "es_rigid_crate", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyWalkingIntoACrateStopsAtIt(GameTestHelper helper) {
        area(helper, 7, 12);
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2.4, 4.5));
        Body crate = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
        crate.createShape(new ShapeDef().density(20f), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        StudioEntity walker = rider(helper, 3.5, 2.0, 2.0);
        CharacterMovementComponent mover = walker.movement();
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(walker.tickCount > 2 && mover.isGrounded(), "standing"))
                .thenExecute(() -> walking[0] = true)
                .thenExecuteAfter(40, () -> {
                    walking[0] = false;
                    double went = crate.position(new Vector3d()).distance(at.x, at.y, at.z);
                    double gap = (at.z - 0.4) - (walker.getZ() + walker.getBbWidth() / 2);
                    EntityStudio.LOGGER.info(
                            "[es] a driven body walked to {} short of the crate, which went {}", gap, went);
                    helper.assertTrue(went < 0.01, "the crate stayed: it went " + went);
                    helper.assertTrue(
                            gap > -0.01 && gap < 0.05, "the body walked up to it and stopped: " + gap + " short");
                    crate.destroy();
                    walker.discard();
                    forceChunks(helper, 7, 12, false);
                    helper.succeed();
                });
    }

    /**
     * A body standing on a prefab's child rigid body names it by its entity and its place among the entity's bodies
     * (doc 61 §3.10): the lid is not synced — each end simulates its own — so its body's id names nothing on
     * the other end; named so, it is the same base on both, as Unreal names a base by its component, and is found again
     * from the name. The barrel under it, synced, is still named by its network number.
     */
    @GameTest(template = "empty", batch = "es_rigid_child", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAChildRigidBodyNamesItByItsEntity(GameTestHelper helper) {
        area(helper, 7, 7);
        StudioEntity crate = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        helper.assertTrue(
                MoverPrefabs.giveBody(crate, () -> PhysicsAssetExample.lidCrate("ChildBase")) != null,
                "the barrel with its lid built");
        StudioEntity rider = rider(helper, 3.5, 3.4, 3.5);
        CharacterMovementComponent mover = rider.movement();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        onDeck(helper, rider, mover),
                        "the body stands on the lid: " + mover.state().movementBase()))
                .thenExecute(() -> {
                    List<RigidBodyComponent> bodies = ESEntityRuntime.instance(crate, MoverPrefabs.MOUNT)
                            .root()
                            .getComponentsInChildren(RigidBodyComponent.class, new ArrayList<>());
                    RigidBodyComponent lid = bodies.stream()
                            .filter(b -> "Lid".equals(b.owner().name()))
                            .findFirst()
                            .orElseThrow();
                    MoveState state = mover.state();
                    helper.assertTrue(
                            state.movementBaseKey() == crate.getId() && state.movementBasePart() == bodies.indexOf(lid),
                            "named by the barrel's entity and the lid's place among its bodies: " + state.movementBase()
                                    + ", the entity #" + crate.getId());
                    MovementBase found = MovementBaseKinds.resolve(
                            helper.getLevel(),
                            state.movementBaseKind(),
                            state.movementBaseKey(),
                            state.movementBasePart());
                    helper.assertTrue(
                            found != null && found.equals(mover.getMovementBase()),
                            "and found again from the name: " + found);
                    Vector3d at = new Vector3d();
                    found.pose(at, new Quaterniond());
                    helper.assertTrue(at.distance(lid.currentBody().position(new Vector3d())) < 1e-9, "the lid itself");
                    RigidBodyComponent barrel = bodies.getFirst();
                    helper.assertTrue(
                            SyncedBodies.networkId(barrel.currentBody()) >= 0,
                            "while the barrel's body is synced, named by its network number");
                    crate.discard();
                    rider.discard();
                    forceChunks(helper, 7, 7, false);
                    helper.succeed();
                });
    }

    /**
     * A driven body set to push pushes the crate it walks into, as a vanilla entity does (doc 61 §3.12.2): the
     * mover's {@link RigidBodyInteraction#PUSHES} is MineBox3D's own push, nothing of ours — and the crate goes on ahead of
     * it rather than stopping it.
     */
    @GameTest(template = "empty", batch = "es_rigid_crate_push", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodySetToPushPushesACrate(GameTestHelper helper) {
        area(helper, 7, 12);
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2.4, 4.5));
        Body crate = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
        crate.createShape(new ShapeDef().density(20f), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        StudioEntity walker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 3, 2));
        walker.setPos(helper.absoluteVec(new Vec3(3.5, 2.0, 2.0)));
        CharacterMovementComponent mover =
                MoverPrefabs.give(walker, m -> m.setRigidBodies(RigidBodyInteraction.PUSHES));
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(walker.tickCount > 2 && mover.isGrounded(), "standing"))
                .thenExecute(() -> {
                    helper.assertTrue(EntityAuthority.pushesBodies(walker), "its moves push the bodies they meet");
                    walking[0] = true;
                })
                .thenExecuteAfter(40, () -> {
                    walking[0] = false;
                    double went = crate.position(new Vector3d()).z - at.z;
                    double front = walker.getZ() + walker.getBbWidth() / 2;
                    EntityStudio.LOGGER.info(
                            "[es] a driven body set to push took the crate {}, its front at {}",
                            went,
                            front - (at.z - 0.4));
                    helper.assertTrue(went > 0.5, "the crate pushed along: " + went);
                    helper.assertTrue(
                            front > at.z - 0.4 + 0.5, "and the body went on behind it: " + (front - (at.z - 0.4)));
                    crate.destroy();
                    walker.discard();
                    forceChunks(helper, 7, 12, false);
                    helper.succeed();
                });
    }

    /**
     * MineBox3D leaves a driven body's carrying to EntityStudio, and carries one nothing drives as it always has.
     * (That a driven player is the server's, not its client's — {@code EntityAuthority} — is a two-ends fact, and the
     * multi-client scenario's: a GameTest's mock player cannot be given a prefab, whose mount it would send its client.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void mineBox3DLeavesADrivenBodysCarryingToEntityStudio(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity loose = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        StudioEntity driven = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        helper.assertTrue(MoverPrefabs.give(driven) != null, "one is given a mover");
        helper.assertTrue(!EntityBases.carriesItself(loose), "MineBox3D carries what nothing drives");
        helper.assertTrue(EntityBases.carriesItself(driven), "and leaves a driven body to EntityStudio");
        helper.assertTrue(!EntityAuthority.clientMoves(driven), "a driven body is the server's");
        helper.assertTrue(!EntityCollisions.isClientMoved(driven), "swept among the bodies on the server");
        helper.assertTrue(
                !EntityAuthority.pushesShowLate(driven), "and a push shows on its next move: no client steers it");
        helper.assertTrue(!EntityAuthority.pushesBodies(driven), "its moves push no rigid body: Unreal's Mover");
        helper.assertTrue(EntityAuthority.pushesBodies(loose), "while what nothing drives pushes them, as a mob does");
        helper.succeed();
    }

    // ---- the stage ----

    /**
     * Clears the area of the barriers GameTest walls a structure in (MineBox3D streams them into its terrain like any
     * block), lays a floor, and keeps its chunks ticking: an entity beyond the structure's own chunk may not tick at all.
     */
    static void area(GameTestHelper helper, int x1, int z1) {
        for (int x = -1; x <= x1; x++) {
            for (int y = 0; y <= 7; y++) {
                for (int z = -1; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                }
            }
        }
        forceChunks(helper, x1, z1, true);
    }

    private static void finish(GameTestHelper helper, Body deck, StudioEntity rider, int x1, int z1) {
        deck.destroy();
        rider.discard();
        forceChunks(helper, x1, z1, false);
        helper.succeed();
    }

    static void forceChunks(GameTestHelper helper, int x1, int z1, boolean forced) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, 0, -1));
        BlockPos to = helper.absolutePos(new BlockPos(x1, 0, z1));
        for (int cx = Math.min(from.getX(), to.getX()) >> 4; cx <= Math.max(from.getX(), to.getX()) >> 4; cx++) {
            for (int cz = Math.min(from.getZ(), to.getZ()) >> 4; cz <= Math.max(from.getZ(), to.getZ()) >> 4; cz++) {
                helper.getLevel().setChunkForced(cx, cz, forced);
            }
        }
    }

    /** A kinematic deck, still until it is given a velocity. */
    private static Body deck(
            GameTestHelper helper, double x, double y, double z, float hx, float hy, float hz, Quaternionf rotation) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
        Body body = physics.createBody(new BodyDef()
                .type(BodyType.KINEMATIC)
                .position(at.x, at.y, at.z)
                .rotation(rotation));
        body.createShape(new ShapeDef(), Geometry.Box.of(hx, hy, hz));
        return body;
    }

    private static StudioEntity rider(GameTestHelper helper, double x, double y, double z) {
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos((int) x, (int) y + 1, (int) z));
        rider.setPos(helper.absoluteVec(new Vec3(x, y, z)));
        MoverPrefabs.give(rider);
        return rider;
    }

    /** Standing, carried by a rigid body, and the level's chunks ticking it. */
    private static boolean onDeck(GameTestHelper helper, StudioEntity rider, CharacterMovementComponent mover) {
        MoveState state = mover.state();
        return rider.tickCount > 2
                && mover.isGrounded()
                && state.isCarriedByBase()
                && state.movementBaseKind() == MovementBaseKinds.indexOf(MineBox3DBodyKind.INSTANCE);
    }

    /** The body's feet less the deck's middle. */
    private static Vec3 offset(StudioEntity rider, Body deck) {
        Vector3d p = deck.position(new Vector3d());
        return new Vec3(rider.getX() - p.x, rider.getY() - p.y, rider.getZ() - p.z);
    }
}

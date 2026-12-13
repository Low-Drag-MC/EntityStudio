package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * <b>Ignore Actor When Moving on an entity</b> (doc 80 §11.20): its own moves go through the physics bodies that are
 * part of the actor — a car's — which neither stop it nor are pushed by it; every other body, and every other entity's
 * moves, as before. Bodies the actor gets later are told at the next level tick; taken back, or the entity gone, they
 * stop it again.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoveIgnoresGameTest {

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        return physics;
    }

    /** A body of one box at a point relative to the test, its shapes asking MineBox3D's filter. */
    private static Body box(GameTestHelper helper, BodyType type, Vec3 at, float hx, float hy, float hz) {
        Vec3 world = helper.absoluteVec(at);
        Body body = physics(helper)
                .createBody(new BodyDef()
                        .type(type)
                        .gravityScale(0)
                        .enableSleep(false)
                        .position(world.x, world.y, world.z));
        ShapeDef def = new ShapeDef().density(500);
        def.enableCustomFiltering = true;
        body.createShape(def, Geometry.Box.of(hx, hy, hz));
        return body;
    }

    private static double x(GameTestHelper helper, ArmorStand stand) {
        return stand.getX() - helper.absolutePos(BlockPos.ZERO).getX();
    }

    @GameTest(template = "empty", batch = "es_move_ignores", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsMovesGoThroughTheActorsBodiesUntilTakenBack(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 9);
        // the actor whose bodies they are: a car's entity, out of the lanes
        ArmorStand car = helper.spawn(EntityType.ARMOR_STAND, new Vec3(1.5, 2, 8.5));
        // two lanes, z = 2.5 and 5.5; the car's wall across both, its face at x = 5
        ArmorStand walker = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3, 2, 2.5));
        ArmorStand other = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3, 2, 5.5));
        Body wall = box(helper, BodyType.STATIC, new Vec3(5.25, 3, 4), 0.25f, 1, 2.5f);
        LevelBodies.setIgnoredEntity(wall, car);
        // and a crate of the car's floating in the walker's way, which nothing should push
        Body crate = box(helper, BodyType.DYNAMIC, new Vec3(4.2, 2.6, 2.5), 0.2f, 0.2f, 0.2f);
        LevelBodies.setIgnoredEntity(crate, car);
        // a body of nobody's, which the walker keeps meeting
        Body stray = box(helper, BodyType.STATIC, new Vec3(8, 5, 8), 0.25f, 0.25f, 0.25f);
        Vector3d crateFrom = new Vector3d();
        Body[] later = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        car.tickCount > 2 && walker.tickCount > 2 && other.tickCount > 2, "the stands tick"))
                .thenExecute(() -> {
                    var body = com.lowdragmc.entitystudio.runtime.collision.Body.of(walker);
                    body.ignoreWhenMoving(car, true);
                    body.ignoreWhenMoving(car, true); // twice is once
                    helper.assertTrue(body.ignoredWhenMoving().equals(List.of(car)), "the car, once");
                    helper.assertTrue(wall.moreIgnoredTags().length == 1, "and once on the wall's list");
                    helper.assertTrue(
                            LevelBodies.ignores(wall, walker) && LevelBodies.ignores(crate, walker),
                            "the car's bodies let the walker through at once");
                    helper.assertTrue(LevelBodies.ignores(wall, car), "and keep their own entity");
                    helper.assertFalse(LevelBodies.ignores(wall, other), "not the other");
                    helper.assertFalse(LevelBodies.ignores(stray, walker), "nor does a body of nobody's");
                    crate.position(crateFrom);
                    walker.setDeltaMovement(1.5, 0, 0);
                    other.setDeltaMovement(1.5, 0, 0);
                })
                .thenExecuteAfter(30, () -> {
                    double through = x(helper, walker);
                    helper.assertTrue(through > 5.75, "the walker went through the car's wall: x = " + through);
                    double front = x(helper, other) + 0.25;
                    helper.assertTrue(front <= 5.0 && front > 4.9, "the other stopped at its face: " + front);
                    double moved = crate.position(new Vector3d()).distance(crateFrom);
                    helper.assertTrue(moved < 0.05, "the crate it went through stayed: moved " + moved);
                    // a body the car gets now: told at the level tick
                    later[0] = box(helper, BodyType.STATIC, new Vec3(1.5, 5, 6.5), 0.25f, 0.25f, 0.25f);
                    LevelBodies.setIgnoredEntity(later[0], car);
                    helper.assertFalse(LevelBodies.ignores(later[0], walker), "not yet");
                })
                .thenExecuteAfter(1, () -> {
                    helper.assertTrue(LevelBodies.ignores(later[0], walker), "a body made since is told");
                    // taken back: every one of the car's stops it again, behind the wall now
                    com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).ignoreWhenMoving(car, false);
                    helper.assertFalse(
                            LevelBodies.ignores(wall, walker)
                                    || LevelBodies.ignores(crate, walker)
                                    || LevelBodies.ignores(later[0], walker),
                            "taken back from all of them");
                    helper.assertTrue(
                            com.lowdragmc.entitystudio.runtime.collision.Body.of(walker)
                                    .ignoredWhenMoving()
                                    .isEmpty(),
                            "nothing left");
                    helper.assertTrue(LevelBodies.ignores(wall, car), "the wall's own entity stays");
                    walker.setDeltaMovement(-1.5, 0, 0);
                })
                .thenExecuteAfter(30, () -> {
                    double back = x(helper, walker) - 0.25;
                    helper.assertTrue(back >= 5.5 && back < 5.6, "it stopped at the wall's back face: " + back);
                    // ignoring again, then gone: the car's bodies forget it at the next tick
                    com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).ignoreWhenMoving(car, true);
                    helper.assertTrue(LevelBodies.ignores(wall, walker), "ignoring again");
                    walker.discard();
                })
                .thenExecuteAfter(1, () -> {
                    long tag = EntityShapes.tagOf(walker);
                    helper.assertFalse(wall.ignores(tag) || later[0].ignores(tag), "gone, it is taken back");
                    helper.assertTrue(wall.moreIgnoredTags().length == 0, "nothing else on the wall's list");
                    for (Body body : new Body[] {wall, crate, stray, later[0]}) {
                        body.destroy();
                    }
                    car.discard();
                    other.discard();
                    RigidBaseGameTest.forceChunks(helper, 9, 9, false);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = "es_move_ignores_shared", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void twoMoversKeepTheirOwnUntilTheActorGoes(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 9);
        ArmorStand car = helper.spawn(EntityType.ARMOR_STAND, new Vec3(1.5, 2, 8.5));
        ArmorStand van = helper.spawn(EntityType.ARMOR_STAND, new Vec3(7.5, 2, 8.5));
        ArmorStand walker = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3, 2, 2.5));
        ArmorStand other = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3, 2, 5.5));
        Body wall = box(helper, BodyType.STATIC, new Vec3(5.25, 3, 4), 0.25f, 1, 2.5f);
        LevelBodies.setIgnoredEntity(wall, car);
        Body vanWall = box(helper, BodyType.STATIC, new Vec3(7.5, 5, 6.5), 0.25f, 0.25f, 0.25f);
        LevelBodies.setIgnoredEntity(vanWall, van);
        var walking = com.lowdragmc.entitystudio.runtime.collision.Body.of(walker);
        var others = com.lowdragmc.entitystudio.runtime.collision.Body.of(other);
        long walkerTag = EntityShapes.tagOf(walker);
        long otherTag = EntityShapes.tagOf(other);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        car.tickCount > 2 && walker.tickCount > 2 && other.tickCount > 2, "the stands tick"))
                .thenExecute(() -> {
                    walking.ignoreWhenMoving(car, true);
                    others.ignoreWhenMoving(car, true);
                    helper.assertTrue(
                            wall.ignores(walkerTag) && wall.ignores(otherTag) && wall.moreIgnoredTags().length == 2,
                            "the wall lets both through");
                    walking.ignoreWhenMoving(car, false);
                    helper.assertTrue(
                            !wall.ignores(walkerTag) && wall.ignores(otherTag),
                            "one taken back, the other still goes through");
                    others.clearIgnoredWhenMoving();
                    helper.assertTrue(
                            wall.moreIgnoredTags().length == 0
                                    && others.ignoredWhenMoving().isEmpty(),
                            "cleared, the other meets the wall again");
                    walking.ignoreWhenMoving(car, true);
                    walking.ignoreWhenMoving(van, true);
                    others.ignoreWhenMoving(car, true);
                    helper.assertTrue(walking.ignoredWhenMoving().equals(List.of(car, van)), "two actors, in order");
                    helper.assertTrue(vanWall.ignores(walkerTag), "each actor's bodies told");
                    car.discard();
                })
                .thenExecuteAfter(1, () -> {
                    helper.assertTrue(
                            wall.moreIgnoredTags().length == 0, "the car gone, its bodies let nobody through");
                    helper.assertTrue(walking.ignoredWhenMoving().equals(List.of(van)), "the walker keeps the van");
                    helper.assertTrue(others.ignoredWhenMoving().isEmpty(), "and the other has nothing left");
                    helper.assertTrue(vanWall.ignores(walkerTag), "the van's body still lets the walker through");
                    walking.clearIgnoredWhenMoving();
                    helper.assertFalse(vanWall.ignores(walkerTag), "cleared from the van's too");
                    wall.destroy();
                    vanWall.destroy();
                    for (ArmorStand stand : new ArmorStand[] {van, walker, other}) {
                        stand.discard();
                    }
                    RigidBaseGameTest.forceChunks(helper, 9, 9, false);
                    helper.succeed();
                });
    }
}

package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Unreal's actor distance and dot product functions ({@link ActorLibrary}, {@code AActor::GetDistanceTo} and the rest)
 * ten million blocks out, where a position a graph holds, a float, is a whole block, and these are worked out in
 * doubles.
 *
 * <p>The entities are made and never added to the level: a position is all these read, and one put that far out in the
 * level has its chunk generated for it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ActorLibraryGameTest {

    private ActorLibraryGameTest() {}

    /** Out where a float has no fraction left: the spacing of floats at twelve million is one. */
    private static final double FAR = 12_345_678.25;
    /** A's body's facing, Minecraft's degrees: south-west-ish, so that no axis lines anything up. */
    private static final float BODY = 37f;

    /**
     * Three blocks off along the ground at 5° from where A's body faces, two blocks higher: the distances Unreal's
     * give, and the dot products — the cosine of 5°, to a millionth, measured from the body and not from where A looks
     * (turned 90° away). Straight behind is -1, straight above is 0 along the ground, and nobody on the other end is
     * Unreal's 0 for a distance and -2 for a dot product.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void distancesAndDotProductsAreUnrealsInDoubles(GameTestHelper helper) {
        Pig a = EntityType.PIG.create(helper.getLevel());
        Pig b = EntityType.PIG.create(helper.getLevel());
        if (a == null || b == null) {
            helper.fail("no pigs");
            return;
        }
        a.moveTo(FAR, 100.0, -FAR, BODY + 90f, 0f);
        a.setYBodyRot(BODY);
        a.yBodyRotO = BODY;
        place(b, a, 3.0, BODY + 5f, 2.0);

        assertNear(helper, "distance", Math.sqrt(13.0), ActorLibrary.getDistanceTo(a, b), 1e-5);
        assertNear(helper, "squared distance", 13.0, ActorLibrary.getSquaredDistanceTo(a, b), 1e-4);
        assertNear(helper, "horizontal distance", 3.0, ActorLibrary.getHorizontalDistanceTo(a, b), 1e-5);
        assertNear(helper, "squared horizontal distance", 9.0, ActorLibrary.getSquaredHorizontalDistanceTo(a, b), 1e-4);
        assertNear(helper, "vertical distance", 2.0, ActorLibrary.getVerticalDistanceTo(a, b), 1e-5);
        double cos5 = Math.cos(Math.toRadians(5.0));
        assertNear(
                helper,
                "⭐ horizontal dot product: cos 5°, from the body, not the look",
                cos5,
                ActorLibrary.getHorizontalDotProductTo(a, b),
                1e-6);
        assertNear(
                helper,
                "dot product: the way up counts",
                3.0 * cos5 / Math.sqrt(13.0),
                ActorLibrary.getDotProductTo(a, b),
                1e-6);

        place(b, a, 3.0, BODY + 180f, 0.0);
        assertNear(helper, "straight behind", -1.0, ActorLibrary.getHorizontalDotProductTo(a, b), 1e-6);
        place(b, a, 0.0, BODY, 2.0);
        assertNear(helper, "straight above, along the ground", 0.0, ActorLibrary.getHorizontalDotProductTo(a, b), 1e-6);
        assertNear(helper, "straight above", 0.0, ActorLibrary.getDotProductTo(a, b), 1e-6);

        place(b, a, 3.0, BODY + 40f, -2.0);
        assertNear(
                helper,
                "the other below: still how far apart, up and down",
                2.0,
                ActorLibrary.getVerticalDistanceTo(a, b),
                1e-5);
        place(b, a, 0.0, BODY, 0.0);
        assertNear(helper, "in one place: no way to it", 0.0, ActorLibrary.getDotProductTo(a, b), 0.0);
        assertNear(helper, "nor along the ground", 0.0, ActorLibrary.getHorizontalDotProductTo(a, b), 0.0);

        assertNear(helper, "no other actor: distance", 0.0, ActorLibrary.getDistanceTo(a, null), 0.0);
        assertNear(
                helper,
                "no other actor: dot product, Unreal's failure",
                -2.0,
                ActorLibrary.getDotProductTo(a, null),
                0.0);
        assertNear(
                helper,
                "⭐ no actor: Unreal's call on None, left at zero",
                0.0,
                ActorLibrary.getHorizontalDotProductTo(null, b),
                0.0);
        helper.succeed();
    }

    /**
     * What is neither living nor a projectile faces as vanilla turns it: a boat by its {@code yRot}, as a body does; an
     * eye of ender as an arrow does, nose first; a minecart a quarter turn on from its {@code yRot}, the way it rolls.
     * Each with something straight ahead of it the way it points.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsNeitherLivingNorAProjectileFacesAsVanillaTurnsIt(GameTestHelper helper) {
        Pig target = EntityType.PIG.create(helper.getLevel());
        var boat = EntityType.BOAT.create(helper.getLevel());
        var eye = EntityType.EYE_OF_ENDER.create(helper.getLevel());
        var cart = EntityType.MINECART.create(helper.getLevel());
        if (target == null || boat == null || eye == null || cart == null) {
            helper.fail("no pig, boat, eye or minecart");
            return;
        }
        boat.moveTo(FAR, 100.0, -FAR, BODY, 0f);
        place(target, boat, 3.0, BODY, 0.0);
        assertNear(helper, "⭐ a boat, by its yRot", 1.0, ActorLibrary.getDotProductTo(boat, target), 1e-5);

        // as EyeOfEnder.tick turns it: yaw atan2(x, z), pitch atan2(y, across)
        Vec3 up = new Vec3(1.0, 1.0, 2.0);
        eye.setPos(FAR, 100.0, -FAR);
        eye.setYRot((float) Math.toDegrees(Math.atan2(up.x, up.z)));
        eye.setXRot((float) Math.toDegrees(Math.atan2(up.y, Math.sqrt(up.x * up.x + up.z * up.z))));
        eye.yRotO = eye.getYRot();
        eye.xRotO = eye.getXRot();
        Vec3 ahead = eye.position().add(up.normalize().scale(3.0));
        target.setPos(ahead.x, ahead.y, ahead.z);
        assertNear(
                helper,
                "⭐ an eye of ender, nose first as an arrow",
                1.0,
                ActorLibrary.getDotProductTo(eye, target),
                1e-5);

        // as AbstractMinecart.tick turns it on a rail: yRot = atan2(zo - z, xo - x), back to where it was
        Vec3 rolls = new Vec3(Math.cos(Math.toRadians(30)), 0.0, Math.sin(Math.toRadians(30)));
        cart.moveTo(FAR, 100.0, -FAR, (float) Math.toDegrees(Math.atan2(-rolls.z, -rolls.x)), 0f);
        Vec3 further = cart.position().add(rolls.scale(3.0));
        target.setPos(further.x, further.y, further.z);
        assertNear(
                helper,
                "⭐ a minecart, a quarter turn round",
                1.0,
                ActorLibrary.getHorizontalDotProductTo(cart, target),
                1e-5);
        helper.succeed();
    }

    /**
     * A projectile faces the way it flies. Vanilla turns its projectiles its own two ways, neither a living entity's: an
     * arrow shot up and off every axis faces what is that way of it (east once read as west), and so does a fireball
     * flying down and off every axis. Off the axes and out of the level, so that the two ways swapped, a yaw read mirrored
     * or a pitch read upside down each answer differently.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProjectileFacesTheWayItFlies(GameTestHelper helper) {
        Pig target = EntityType.PIG.create(helper.getLevel());
        Arrow arrow = EntityType.ARROW.create(helper.getLevel());
        SmallFireball fireball = EntityType.SMALL_FIREBALL.create(helper.getLevel());
        if (target == null || arrow == null || fireball == null) {
            helper.fail("no pig, arrow or fireball");
            return;
        }

        Vec3 up = new Vec3(1.0, 1.0, 2.0);
        arrow.setPos(FAR, 100.0, -FAR);
        arrow.shoot(up.x, up.y, up.z, 1f, 0f);
        Vec3 ahead = arrow.position().add(up.normalize().scale(3.0));
        target.setPos(ahead.x, ahead.y, ahead.z);
        assertNear(
                helper,
                "⭐ an arrow shot up and off the axes, at what is that way of it",
                1.0,
                ActorLibrary.getDotProductTo(arrow, target),
                1e-5);
        double level = Math.sqrt(up.x * up.x + up.z * up.z) / up.length();
        assertNear(
                helper,
                "and along the ground, its nose up: the cosine of its climb",
                level,
                ActorLibrary.getHorizontalDotProductTo(arrow, target),
                1e-5);

        Vec3 down = new Vec3(2.0, -1.0, -1.0);
        fireball.setPos(FAR, 100.0, -FAR);
        fireball.setDeltaMovement(down);
        ProjectileUtil.rotateTowardsMovement(fireball, 1f);
        ahead = fireball.position().add(down.normalize().scale(3.0));
        target.setPos(ahead.x, ahead.y, ahead.z);
        assertNear(
                helper,
                "⭐ a fireball flying down and off the axes, at what is that way of it",
                1.0,
                ActorLibrary.getDotProductTo(fireball, target),
                1e-5);
        helper.succeed();
    }

    /** {@code other} put {@code along} blocks along the ground from {@code from}, Minecraft's yaw {@code way}, {@code up} higher. */
    private static void place(Entity other, Entity from, double along, float way, double up) {
        double radians = Math.toRadians(way);
        other.moveTo(
                from.getX() - Math.sin(radians) * along,
                from.getY() + up,
                from.getZ() + Math.cos(radians) * along,
                0f,
                0f);
    }

    private static void assertNear(GameTestHelper helper, String what, double expected, float actual, double within) {
        helper.assertTrue(Math.abs(actual - expected) <= within, what + ": " + actual + ", not " + expected);
    }
}

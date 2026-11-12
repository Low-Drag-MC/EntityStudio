package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A real thrown projectile, against a collider, on a body that is moving</b>.
 *
 * <h2>Why a snowball and not another {@code ProjectileUtil} call</h2>
 *
 * <p>{@code VanillaHitGameTest} calls the helper directly, which proves the mixin is attached to it.
 * What it cannot prove is that the helper is reached the way a <i>projectile</i> reaches it — a
 * throwable asks {@code getHitResultOnMoveVector}, which clips the movement against blocks first,
 * builds its own search box from the swept path, and passes a filter of its own. This goes in at
 * that door, with a real {@link Snowball}, so the whole entry is exercised rather than the one
 * method the mixin names.
 *
 * <h2>⚠️ And the body moves</h2>
 *
 * <p>A stationary target cannot tell a working collider from one placed once and never updated —
 * every earlier test of this could have passed against a volume welded to where it was created.
 * Moving the body between the two casts is what makes the answer depend on the per-tick rewrite in
 * {@code ColliderComponent.updateTick}.
 *
 * <p>⚠️ <b>Nothing on this path pulls a fresh placement</b>, and that is worth saying because the
 * script nodes do ({@code ColliderComponent.syncNow}). A projectile is ticked by the level like any
 * other entity, so which of the two moved first this tick is whatever order the level holds them
 * in — a volume can be one tick behind its body when an arrow asks. That is exactly the property
 * vanilla's own bounding boxes have, so it is left alone rather than papered over; a pull here would
 * make our volumes <i>more</i> current than the boxes they sit beside.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ProjectileColliderGameTest {

    private ProjectileColliderGameTest() {}

    private static final String BATCH = "collider";

    /** What a throwable's own tick passes: anything pickable that is not a spectator. */
    private static final Predicate<Entity> THROWABLE = e -> !e.isSpectator() && e.isPickable();

    /**
     * A body with a hurt volume four blocks above its feet — high enough that the body's own box is
     * nowhere near the flight path, so nothing but the collider can produce a hit.
     */
    private static ColliderComponent target(GameTestHelper helper, Pig pig) {
        CollisionChannels.bootstrap();
        ColliderComponent collider = ColliderGameTest.mounted(helper, pig, c -> {
            c.shape().radius = 0.5f;
            c.offset().set(0f, 4f, 0f);
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        return collider;
    }

    /** A snowball placed just short of the volume, moving towards it, asked what it will hit. */
    private static HitResult throwAt(GameTestHelper helper, Pig pig, double fromZ) {
        Snowball ball = new Snowball(EntityType.SNOWBALL, helper.getLevel());
        double y = pig.getY() + 4.0;
        ball.setPos(pig.getX(), y, pig.getZ() + fromZ);
        // a whole tick of movement, straight at the volume
        ball.setDeltaMovement(new Vec3(0.0, 0.0, -fromZ * 1.2));
        return net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);
    }

    /**
     * ⭐⭐⭐ <b>A snowball hits a collider on a body that is moving.</b>
     *
     * <p>Thrown twice at the same place: once while the body is there, and once after it has moved
     * out of the way. The second half is what stops the first from passing against a volume that
     * never moves, and together they are the shape a player would actually notice.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSnowballHitsAColliderOnAMovingBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        target(helper, pig);

        HitResult first = throwAt(helper, pig, 2.0);
        assertTrue(helper, "the snowball met something", first.getType() == HitResult.Type.ENTITY);
        assertEq(helper, "and it is the body the volume belongs to", pig, ((EntityHitResult) first).getEntity());

        // ⚠️ The body steps aside; the snowball is thrown at where it WAS. A volume that did not
        // follow would still be sitting there and this would still report a hit.
        double wasX = pig.getX();
        double wasZ = pig.getZ();
        pig.setPos(pig.getX() + 6.0, pig.getY(), pig.getZ());
        ESGameTestHelpers.tick(pig);

        Snowball ball = new Snowball(EntityType.SNOWBALL, helper.getLevel());
        ball.setPos(wasX, pig.getY() + 4.0, wasZ + 2.0);
        ball.setDeltaMovement(new Vec3(0.0, 0.0, -2.4));
        HitResult atTheOldPlace =
                net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);
        assertTrue(
                helper, "nothing is left where the body used to be", atTheOldPlace.getType() != HitResult.Type.ENTITY);

        // ...and it is hittable at the new place, which says the volume moved rather than vanished
        HitResult atTheNewPlace = throwAt(helper, pig, 2.0);
        assertTrue(
                helper, "and it is hittable where the body now is", atTheNewPlace.getType() == HitResult.Type.ENTITY);
        assertEq(helper, "still the same body", pig, ((EntityHitResult) atTheNewPlace).getEntity());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A collider does not steal a hit vanilla met sooner</b> — the thrown overload's
     * measure.
     *
     * <h2>⚠️ The two overloads answer "where" differently</h2>
     *
     * <p>The crosshair one ends with {@code new EntityHitResult(entity, vec3)} and keeps the clip
     * point. The thrown one ends with {@code new EntityHitResult(entity)}, whose one-argument
     * constructor fills the location in as {@code entity.position()} — <b>the target's feet</b>. So
     * asking a returned hit result how far away it was gives an answer that means two different
     * things, and the mixin used to compare a collider against whichever one it happened to get.
     *
     * <h2>What this arranges</h2>
     *
     * <p>A plain pig with no prefab at all, and a collider belonging to a <i>different</i> body
     * hovering inside that pig's box, with a snowball dropped from straight above. Three distances
     * come out of that, and their order is the whole point:
     *
     * <pre>
     *   8.8   where the line really meets the pig's box   ← vanilla's answer, correctly measured
     *   9.4   where it meets the collider                 ← ours
     *  10.0   the pig's feet                              ← what getLocation() says instead
     * </pre>
     *
     * <p>Measured against the feet, our collider looks nearer than a body vanilla met first and takes
     * the hit off it; measured properly, vanilla keeps it. Because the two belong to different
     * entities, the wrong answer is visible as the snowball naming the wrong one — which in a game is
     * an arrow passing through the thing in front to strike the thing behind.
     *
     * <p>The arrangement is <b>asserted rather than assumed</b>: the numbers above depend on a pig's
     * height and vanilla's 0.3 inflation, and a test whose premise quietly stopped holding would go
     * green without ever putting the mixin in the position this is about.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aColliderDoesNotStealAHitVanillaMetSooner(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);

        // ⚠️ Three blocks of offset, and the body in the middle of the floor: which way the offset
        // comes out depends on the model half-turn every body carries, and either answer has to land
        // on ground the bystander can stand on.
        Pig carrier = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 3));
        ColliderComponent collider = ColliderGameTest.mounted(helper, carrier, c -> {
            c.shape().radius = 0.25f;
            c.offset().set(3f, 0.6f, 0f);
        });
        ESGameTestHelpers.tick(carrier);
        ESGameTestHelpers.tick(carrier);
        Vec3 volumeAt = collider.worldPositionAbsolute();

        // ...and a plain pig standing under it, which is the thing vanilla will meet first
        Pig bystander = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 3));
        bystander.setPos(volumeAt.x, volumeAt.y - 0.6, volumeAt.z);
        bystander.setDeltaMovement(Vec3.ZERO);
        assertTrue(
                helper,
                "the two bodies are far enough apart to be told apart",
                carrier.position().distanceTo(bystander.position()) > 2.0);

        Vec3 from = new Vec3(volumeAt.x, volumeAt.y + 9.4, volumeAt.z);
        double toBoxTop = from.y - (bystander.getBoundingBox().maxY + 0.3);
        double toVolume = from.y - volumeAt.y;
        double toFeet = from.y - bystander.getY();
        assertTrue(
                helper,
                "vanilla's true clip (" + toBoxTop + ") is nearer than our volume (" + toVolume
                        + "), which is nearer than its feet (" + toFeet + ")",
                toBoxTop < toVolume && toVolume < toFeet);

        Snowball ball = new Snowball(EntityType.SNOWBALL, helper.getLevel());
        ball.setPos(from.x, from.y, from.z);
        ball.setDeltaMovement(new Vec3(0.0, -12.0, 0.0)); // past all three in one tick
        HitResult hit = net.minecraft.world.entity.projectile.ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);

        assertTrue(helper, "the snowball met something", hit.getType() == HitResult.Type.ENTITY);
        assertEq(
                helper,
                "and it is the body vanilla clipped first, not the collider behind it",
                bystander,
                ((EntityHitResult) hit).getEntity());
        helper.succeed();
    }

    /**
     * <b>A snowball is not stopped by a volume that ignores it</b> — the response table, reached
     * through a real projectile rather than through a direct call.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeThatOptsOutIsNotHitByAProjectile(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = target(helper, pig);
        assertTrue(helper, "it starts hittable", throwAt(helper, pig, 2.0).getType() == HitResult.Type.ENTITY);

        collider.setResponse(
                CollisionChannels.VANILLA_AIM_ID, com.lowdragmc.entitystudio.core.collision.ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(pig);

        assertTrue(
                helper,
                "and stops being so when it opts out",
                throwAt(helper, pig, 2.0).getType() != HitResult.Type.ENTITY);
        helper.succeed();
    }
}

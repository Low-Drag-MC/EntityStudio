package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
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
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A real thrown projectile, against a collider, on a body that is moving.
 *
 * <p>A snowball rather than another {@code ProjectileUtil} call: {@code VanillaHitGameTest} calls the helper directly,
 * proving the mixin is attached, but a throwable reaches it through {@code getHitResultOnMoveVector}, which clips the
 * movement against blocks first, builds its own search box from the swept path and passes its own filter. This goes
 * in at that door, so the whole entry is exercised.
 *
 * <p>The body moves: a stationary target cannot tell a working collider from one placed once and never updated.
 * Moving it between the two casts makes the answer depend on the per-tick rewrite in
 * {@code ColliderComponent.updateTick}.
 *
 * <p>Nothing on this path pulls a fresh placement, unlike the script nodes ({@code ColliderComponent.syncNow}). A
 * projectile is ticked by the level like any entity, so a volume can be one tick behind its body when an arrow asks —
 * as vanilla's own bounding boxes can. Left alone on purpose: a pull here would make our volumes more current than the
 * boxes beside them.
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
        return ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);
    }

    /**
     * A snowball hits a collider on a body that is moving. Thrown twice at the same place, once while the body is there
     * and once after it moved away; the second stops the first passing against a volume that never moves.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSnowballHitsAColliderOnAMovingBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        target(helper, pig);

        HitResult first = throwAt(helper, pig, 2.0);
        assertTrue(helper, "the snowball met something", first.getType() == HitResult.Type.ENTITY);
        assertEq(helper, "and it is the body the volume belongs to", pig, ((EntityHitResult) first).getEntity());

        // the body steps aside and the snowball is thrown at where it was: a volume that did not follow would still be
        // there and report a hit
        double wasX = pig.getX();
        double wasZ = pig.getZ();
        pig.setPos(pig.getX() + 6.0, pig.getY(), pig.getZ());
        ESGameTestHelpers.tick(pig);

        Snowball ball = new Snowball(EntityType.SNOWBALL, helper.getLevel());
        ball.setPos(wasX, pig.getY() + 4.0, wasZ + 2.0);
        ball.setDeltaMovement(new Vec3(0.0, 0.0, -2.4));
        HitResult atTheOldPlace = ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);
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
     * A collider does not steal a hit vanilla met sooner — the thrown overload's measure.
     *
     * <p>The two overloads answer "where" differently: the crosshair one ends with
     * {@code new EntityHitResult(entity, vec3)} and keeps the clip point; the thrown one ends with
     * {@code new EntityHitResult(entity)}, whose location is {@code entity.position()}, the target's feet. The mixin
     * once compared a collider against whichever it got.
     *
     * <p>Arranged: a plain pig with no prefab, a collider of a different body hovering inside the pig's box, a snowball
     * dropped from straight above. The order of the three distances is the point:
     *
     * <pre>
     *   8.8   where the line really meets the pig's box   ← vanilla's answer, correctly measured
     *   9.4   where it meets the collider                 ← ours
     *  10.0   the pig's feet                              ← what getLocation() says instead
     * </pre>
     *
     * <p>Measured against the feet, our collider looks nearer than a body vanilla met first and takes the hit; measured
     * properly, vanilla keeps it. Two different entities make the wrong answer visible — in a game, an arrow passing
     * through the thing in front to strike the thing behind.
     *
     * <p>The arrangement is asserted, not assumed: the numbers depend on a pig's height and vanilla's 0.3 inflation, and
     * a premise that quietly stopped holding would go green without putting the mixin in this position.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aColliderDoesNotStealAHitVanillaMetSooner(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);

        // three blocks of offset, the body mid-floor: which way the offset comes out depends on the model half-turn
        // every body carries, and either way has to land on ground the bystander can stand on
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
        HitResult hit = ProjectileUtil.getHitResultOnMoveVector(ball, THROWABLE);

        assertTrue(helper, "the snowball met something", hit.getType() == HitResult.Type.ENTITY);
        assertEq(
                helper,
                "and it is the body vanilla clipped first, not the collider behind it",
                bystander,
                ((EntityHitResult) hit).getEntity());
        helper.succeed();
    }

    /**
     * A snowball is not stopped by a volume that ignores it — the response table, reached
     * through a real projectile rather than through a direct call.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeThatOptsOutIsNotHitByAProjectile(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = target(helper, pig);
        assertTrue(helper, "it starts hittable", throwAt(helper, pig, 2.0).getType() == HitResult.Type.ENTITY);

        collider.setResponse(CollisionChannels.VANILLA_AIM_ID, ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(pig);

        assertTrue(
                helper,
                "and stops being so when it opts out",
                throwAt(helper, pig, 2.0).getType() != HitResult.Type.ENTITY);
        helper.succeed();
    }
}

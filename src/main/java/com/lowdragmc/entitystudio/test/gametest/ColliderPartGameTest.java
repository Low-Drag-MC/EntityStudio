package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderPartEntity;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>{@code exposePartEntity}</b> — the escape hatch, and the edges around it.
 *
 * <p>What it is for: code that finds its targets by scanning for entities and will never call us —
 * an explosion, another mod's area attack. What it is <b>not</b> for is being hittable at all; a
 * collider already is, at its true shape, through {@code ProjectileUtilMixin}
 * ({@code VanillaHitGameTest}).
 *
 * <p>⚠️ Every assertion here goes through {@code level.getEntities(box)} — the call an explosion
 * makes — rather than through the component's own field. A part that existed but never reached the
 * level's table would satisfy the field and nothing else, and the table is the entire point.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ColliderPartGameTest {

    private ColliderPartGameTest() {}

    private static final String BATCH = "collider";

    /** A body with one volume a block above its feet; {@code expose} says whether it gets a part. */
    private static ColliderComponent subject(GameTestHelper helper, Pig pig, boolean expose) {
        CollisionChannels.bootstrap();
        ColliderComponent collider = ColliderGameTest.mounted(helper, pig, c -> c.setExposePartEntity(expose));
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        return collider;
    }

    /** Everything an area effect would find in a box around the volume. */
    private static List<Entity> scan(GameTestHelper helper, Pig pig) {
        AABB around = new AABB(
                pig.getX() - 1, pig.getY() + 0.5, pig.getZ() - 1, pig.getX() + 1, pig.getY() + 1.5, pig.getZ() + 1);
        return helper.getLevel().getEntities((Entity) null, around, e -> e instanceof ColliderPartEntity);
    }

    /**
     * ⭐⭐ <b>An exposed volume turns up in the level's entity scan; an ordinary one does not.</b>
     *
     * <p>Both directions, because "there is a part" would pass just as well against a component that
     * made one whatever the flag said — which is the whole risk of a default-off switch.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anExposedColliderIsFoundByAnEntityScan(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        subject(helper, plain, false);
        assertTrue(
                helper,
                "an ordinary collider adds nothing to the scan",
                scan(helper, plain).isEmpty());

        Pig exposed = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 6));
        ColliderComponent collider = subject(helper, exposed, true);
        List<Entity> found = scan(helper, exposed);

        assertEq(helper, "the exposed one puts exactly one part there", 1, found.size());
        assertEq(helper, "and it stands for that collider", collider, ((ColliderPartEntity) found.get(0)).collider());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Damage to the part is damage to the body</b>, which is the only reason to want one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void hurtingThePartHurtsTheBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        subject(helper, pig, true);
        List<Entity> found = scan(helper, pig);
        assertEq(helper, "the part is there to hit", 1, found.size());

        float before = pig.getHealth();
        found.get(0).hurt(helper.getLevel().damageSources().generic(), 3f);

        assertTrue(helper, "the body took it (" + before + " -> " + pig.getHealth() + ")", pig.getHealth() < before);
        helper.succeed();
    }

    /**
     * <b>The part is as big as the volume is in the world</b> — scaled with the object it is on, where it
     * used to keep the numbers typed on the shape and leave a scaled-up wing half outside its own box.
     *
     * <p>⚠️ The unscaled half caught a second bug: a sphere of radius 0.5 wants the 1 × 1 the part was
     * first given, so its size was never refreshed and it wore its host's type's box — a pig's 0.9.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void thePartIsSizedAtTheVolumesScale(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = subject(helper, pig, true);
        float asPlaced = 2f
                * collider.worldShape(new com.lowdragmc.entitystudio.core.collision.EsShape())
                        .boundingRadius();
        float plain = (float) scan(helper, pig).get(0).getBoundingBox().getXsize();

        collider.owner().transform().localScale(2f, 2f, 2f);
        ESGameTestHelpers.tick(pig);
        float scaled = (float) scan(helper, pig).get(0).getBoundingBox().getXsize();

        assertEq(helper, "the part holds the sphere as the world has it", asPlaced, plain, 1e-3f);
        assertEq(helper, "and twice the volume is twice the part", 2f * plain, scaled, 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The part is not pickable</b>, and that is load-bearing rather than an oversight.
     *
     * <p>A part is never sent over the network, so the two sides number theirs differently; a
     * pickable one would have the client sending an id the server has never seen. Aiming answers
     * with the host instead ({@code VanillaHitGameTest}), and this is the assertion that keeps the
     * two designs from being quietly reconciled by somebody making this true.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void thePartIsNotSomethingAnyoneCanAimAt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        subject(helper, pig, true);
        Entity part = scan(helper, pig).get(0);

        assertTrue(helper, "not pickable", !part.isPickable());
        // ...and the two that would let a collider shove a player around
        assertTrue(helper, "not pushable", !part.isPushable());
        assertTrue(helper, "and nothing collides with it", !part.canBeCollidedWith());
        helper.succeed();
    }

    /**
     * <b>Switching the flag off takes the part away</b>, and so does the volume leaving the world.
     *
     * <p>The second half is the one worth having: a part left behind while its bone has no pose is a
     * box an explosion damages the body through, sitting wherever the volume last was — the same lie
     * the volume itself is pulled out of the world to avoid.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void thePartGoesWhenTheVolumeDoes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = subject(helper, pig, true);
        assertEq(helper, "it starts there", 1, scan(helper, pig).size());

        collider.setExposePartEntity(false);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "switching it off takes it away", scan(helper, pig).isEmpty());

        collider.setExposePartEntity(true);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "and back on brings it back", 1, scan(helper, pig).size());

        // the volume leaves the world: a joint of a rig nothing is posing
        collider.owner().transform().bindToJoint(new EmptyPoseSource(), 0);
        ESGameTestHelpers.tick(pig);
        assertTrue(
                helper,
                "a volume out of the world leaves no part behind",
                scan(helper, pig).isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>The part is never met as a body of its own</b> — it stands for a volume, which is met as itself.
     * It carries its host's type, so a data map naming that type met it as a second body — one the host's
     * ignore did not leave out.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void thePartIsNeverABodyOfItsOwn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        subject(helper, pig, true);
        Entity part = scan(helper, pig).get(0);
        com.lowdragmc.entitystudio.runtime.collision.Body.of(part)
                .setProfile(com.lowdragmc.entitystudio.core.collision.CollisionProfiles.BODY);
        assertEq(
                helper,
                "whatever it is told, it answers nothing",
                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.NO_COLLISION,
                com.lowdragmc.entitystudio.runtime.collision.Body.profileOf(part)
                        .id());
        assertTrue(
                helper,
                "and a query around it never meets it",
                com.lowdragmc.entitystudio.runtime.collision.Collision.overlap(
                                pig.level(),
                                com.lowdragmc.entitystudio.core.collision.EsShape.sphere(1.5f),
                                new org.joml.Quaternionf(),
                                part.getBoundingBox().getCenter())
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .multi()
                        .stream()
                        .noneMatch(found -> found.entity() == part));
        helper.succeed();
    }

    /**
     * ⭐ <b>An untracked host takes its part out too</b> — alive, out of every loaded section, not ticking:
     * left in the level's part table, an explosion where it had been hurt the host through it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUntrackedHostTakesItsPartOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        subject(helper, pig, true);
        AABB where = new AABB(
                pig.getX() - 1, pig.getY() + 0.5, pig.getZ() - 1, pig.getX() + 1, pig.getY() + 1.5, pig.getZ() + 1);
        assertEq(helper, "it starts there", 1, scan(helper, pig).size());
        try {
            pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
            assertTrue(helper, "alive, only untracked", !pig.isRemoved());
            assertTrue(
                    helper,
                    "and nothing stands where it was",
                    helper.getLevel()
                            .getEntities((Entity) null, where, e -> e instanceof ColliderPartEntity)
                            .isEmpty());
        } finally {
            pig.discard();
        }
        helper.succeed();
    }

    /** A rig that never poses anything — a server with {@code ServerPoseEvaluation.NEVER}. */
    private static final class EmptyPoseSource implements com.lowdragmc.entitystudio.runtime.prefab.IPoseSource {

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton poseSkeleton() {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.ModelPose modelPose() {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject poseRoot() {
            return null;
        }

        @Override
        public int poseVersion() {
            return 0;
        }
    }
}

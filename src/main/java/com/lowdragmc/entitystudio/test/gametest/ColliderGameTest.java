package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.CollisionBackend;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.function.Consumer;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>A collider on a real body, in a real level</b> — doc 28 §2 layer two, end to end.
 *
 * <p>A GameTest and not a unit test on purpose: what is being proved is the wiring between four
 * things that only exist together — the component's tick order (after the pose), the composition
 * from object space to level space, the per-level world's lifetime, and the channel bits arriving
 * at the native filter. Every one of those is a seam a unit test would have to stub, and a stub is
 * what would be tested.
 *
 * <p>⚠️ The ones that need a query <b>skip rather than fail</b> when the natives are absent — there
 * is no linux-arm64 build upstream, so "no backend" is a supported state of this project (see
 * {@link CollisionBackendGameTest}). The mask arithmetic below needs no natives and always runs.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ColliderGameTest {

    private ColliderGameTest() {
    }

    private static final String BATCH = "collider";

    private static long hurt() {
        CollisionChannels.bootstrap();
        return CollisionChannels.bit(CollisionChannels.HURT_ID);
    }

    /**
     * A pig carrying one collider, a block above its feet.
     *
     * <p>⚠️ Through {@code MoverPrefabs.giveBody}, which is the mount path the game uses, rather
     * than a hand-built {@code PrefabInstance}. A tree nothing mounted is never ticked, and a test
     * of a component that follows its object every tick would then be testing an object that never
     * moves — the twentieth entry in this project's list of ways to be green without testing.
     */
    static ColliderComponent mounted(GameTestHelper helper, Pig pig,
                                     Consumer<ColliderComponent> setup) {
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            ESObject carrier = new ESObject("HurtBox");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.SPHERE;
            collider.shape().radius = 0.5f;
            collider.offset().set(0f, 1f, 0f);
            setup.accept(collider);
            carrier.addComponent(collider);
            root.addChild(carrier);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        // ⚠️ From the INSTANCE. `instantiate` deep-copies, so the component built above is on an
        // object nothing owns and never ticks.
        ColliderComponent live = tree.root().getComponentInChildren(ColliderComponent.class);
        assertTrue(helper, "the instantiated tree carries the collider", live != null);
        return live;
    }

    /** A query that is nothing in particular, so a volume's response table cannot filter it out. */
    private static final long ANY = ~0L;

    /**
     * A short ray along +X at a height, through wherever the pig currently is.
     *
     * <p>⚠️ <b>Short — 2.4 blocks, not 8.</b> Game test scenes share one level and the collision
     * world is per level, so a long horizontal ray runs straight into the neighbouring test's
     * bodies. {@code CollisionQueryGameTest} was written with an eight-block ray first and reported
     * somebody else's pig three times before that was noticed; this one kept the long ray a while
     * longer, and would go the same way the moment a scene landed close enough.
     */
    private static CollisionBackend.Hit rayAt(Pig pig, double height, long queryChannel, long target) {
        CollisionWorld world = CollisionWorld.existing(pig.level());
        if (world == null) {
            return null;
        }
        return world.castRay(
                new Vector3f((float) pig.getX() - 1.2f, (float) (pig.getY() + height), (float) pig.getZ()),
                new Vector3f(2.4f, 0f, 0f), queryChannel, target);
    }

    /**
     * ⭐ <b>The whole chain</b>: a collider mounted on a body is in that level's world, where it is,
     * and answers with itself.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMountedColliderIsFoundWhereItsObjectIs(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {
        });
        // twice: the first settles the pig onto the floor, the second writes the volume where it
        // ended up. Asserting after one leaves the answer depending on a fall of one tick.
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        CollisionBackend.Hit hit = rayAt(pig, 1.0, ANY, hurt());
        assertTrue(helper, "a ray through the volume finds it", hit != null);
        assertEq(helper, "and it is the collider component, not a native handle", collider, hit.owner());

        assertTrue(helper, "a ray well below the volume finds nothing", rayAt(pig, -1.0, ANY, hurt()) == null);
        assertTrue(helper, "and one well above it finds nothing", rayAt(pig, 4.0, ANY, hurt()) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>It follows.</b> The body moves and the volume is where the body now is, not where it
     * was placed.
     *
     * <p>The assertion that a cached transform written once would fail — and the reason the
     * component writes every tick rather than on a change it would have to detect.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theVolumeFollowsTheBody(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        mounted(helper, pig, c -> {
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "found where it started", rayAt(pig, 1.0, ANY, hurt()) != null);

        // ⚠️ A ray fixed in space, so that "it moved" cannot be satisfied by a ray that moved with
        // it — rayAt follows the pig, and on its own would pass against a volume welded to the world
        Vector3f from = new Vector3f((float) pig.getX() - 1.2f, (float) (pig.getY() + 1.0), (float) pig.getZ());
        Vector3f along = new Vector3f(2.4f, 0f, 0f);
        CollisionWorld world = CollisionWorld.existing(pig.level());
        assertTrue(helper, "the fixed ray finds it too", world.castRay(from, along, ANY, hurt()) != null);

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 3);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "the volume went with the body", rayAt(pig, 1.0, ANY, hurt()) != null);
        assertTrue(helper, "and is no longer where it was",
                world.castRay(from, along, ANY, hurt()) == null);
        helper.succeed();
    }

    /**
     * <b>A collider is invisible to a channel it ignores</b>, and the table is what decides.
     *
     * <p>Both ways round, because a mask that admitted everything and one that admitted nothing are
     * equally green against one direction.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theResponseTableDecidesWhoFindsIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionChannels.bootstrap();
        long attack = CollisionChannels.bit(CollisionChannels.ATTACK_ID);
        long trigger = CollisionChannels.bit(CollisionChannels.TRIGGER_ID);

        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        mounted(helper, pig, c -> c.setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.IGNORE));
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        // ⚠️ Both of these look for the same kind of volume (this collider's own channel, es:hurt).
        // What differs is what is DOING the asking — which is the half of the filter the response
        // table writes, and the half that was missing until this assertion asked for it.
        long hurt = hurt();
        assertTrue(helper, "an attack-flavoured query finds it",
                rayAt(pig, 1.0, attack, hurt) != null);
        assertTrue(helper, "a trigger-flavoured one does not, because the table ignores triggers",
                rayAt(pig, 1.0, trigger, hurt) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Rule one: a bone with no pose is not in the world.</b>
     *
     * <p>The collider is mounted on an object bound to a joint of a rig nothing is posing — which is
     * a dedicated server outside a montage window, all the time ({@code ServerPoseEvaluation}
     * defaults to {@code NEVER}). Its object still has a matrix, the reference pose, and being found
     * there is exactly the bug: an arrow hits a sword where the sword is not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBoneWithNoPoseIsNotInTheWorld(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "an object-mounted collider is in the world", rayAt(pig, 1.0, ANY, hurt()) != null);

        // the same object, now a joint of a rig with no pose: a source that answers null to
        // everything is exactly what a server outside a montage window has
        collider.owner().transform().bindToJoint(new EmptyPoseSource(), 0);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "bound to an unposed joint, it is out of the world",
                rayAt(pig, 1.0, ANY, hurt()) == null);

        collider.owner().transform().bindToJoint(null, -1);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "and unbinding puts it back", rayAt(pig, 1.0, ANY, hurt()) != null);
        helper.succeed();
    }

    /** A rig that never poses anything — a server with {@code ServerPoseEvaluation.NEVER}. */
    private static final class EmptyPoseSource
            implements com.lowdragmc.entitystudio.runtime.prefab.IPoseSource {

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton poseSkeleton() {
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.ModelPose modelPose() {
            return null;
        }

        @Override
        public ESObject poseRoot() {
            return null;
        }

        @Override
        public int poseVersion() {
            return 0;
        }
    }

    /**
     * ⭐⭐ <b>A query that arrives before the collider's own tick still gets this tick's place.</b>
     *
     * <p>The ordering this fixes is real and invisible: a collider ticks at {@code COLLISION} = 200,
     * <i>after</i> the animation that moves it — and everything that asks it questions runs earlier.
     * A script component ticks at {@code DEFAULT} = 0; an attack notify fires from inside the
     * animation update. Both are before 200, so a query that trusted the tick order would be
     * answered against last tick's blade, every time, for ever.
     *
     * <p>Asserted in both directions on purpose: stale first, fresh after the pull. Only the second
     * half would pass against a component that simply re-placed on every call for no reason.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aQueryBeforeTheColliderTicksStillSeesThisTicksPlace(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        ColliderComponent collider = mounted(helper, pig, c -> {
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "placed where it started", rayAt(pig, 1.0, ANY, hurt()) != null);

        // the body has moved this tick; the collider's own tick has not run yet
        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 3);

        assertTrue(helper, "and until something asks, the volume is still where it was",
                rayAt(pig, 1.0, ANY, hurt()) == null);

        collider.syncNow();   // what a script node does before querying

        assertTrue(helper, "the pull brings it to where the body is now",
                rayAt(pig, 1.0, ANY, hurt()) != null);
        helper.succeed();
    }

    /**
     * <b>Destroying the tree takes its volumes out of the world</b>, and the world survives it.
     *
     * <p>The lifetime half of rule two. A volume left behind is a hit box belonging to an entity
     * that no longer exists — and, because these hold native memory, one nothing in a heap dump
     * would ever name.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void despawningTakesTheVolumeWithIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        mounted(helper, pig, c -> {
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        CollisionWorld world = CollisionWorld.existing(pig.level());
        assertTrue(helper, "one volume is in the world", world.volumeCount() >= 1);
        int before = world.volumeCount();

        pig.discard();

        assertEq(helper, "and the removal took it out", before - 1, world.volumeCount());
        assertTrue(helper, "nothing is found where it was", rayAt(pig, 1.0, ANY, hurt()) == null);
        helper.succeed();
    }

    /**
     * <b>The masks are the response table, read out.</b> No natives and no level — this is the
     * arithmetic every query filter is built from, and it is worth asserting where a failure names
     * itself rather than as "the ray missed".
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theMasksComeFromTheTable(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        long attack = CollisionChannels.bit(CollisionChannels.ATTACK_ID);
        long trigger = CollisionChannels.bit(CollisionChannels.TRIGGER_ID);
        long hurt = CollisionChannels.bit(CollisionChannels.HURT_ID);

        ColliderComponent collider = new ColliderComponent();
        assertEq(helper, "its own channel is what it IS", hurt, collider.channelBit());
        assertTrue(helper, "by default everything can find it",
                (collider.queryMask() & attack) != 0 && (collider.queryMask() & trigger) != 0);
        assertEq(helper, "and nothing is blocked by default", 0L, collider.blockMask());

        collider.setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.IGNORE);
        assertEq(helper, "an ignored channel leaves the query mask",
                0L, collider.queryMask() & trigger);
        assertTrue(helper, "and the others stay", (collider.queryMask() & attack) != 0);

        collider.setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        assertEq(helper, "a blocking channel is in both masks", attack, collider.blockMask());
        assertTrue(helper, "including the query mask, which is what the broad phase filters on",
                (collider.queryMask() & attack) != 0);

        collider.setDefaultResponse(ChannelResponse.IGNORE);
        assertEq(helper, "with an ignoring default only the named rows remain",
                attack, collider.queryMask());
        helper.succeed();
    }

    /** A shape whose rotation the collider owns — the field exists to be composed, so it is. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theShapesOwnRotationIsComposed(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {
            // a long thin capsule standing on end, one block above the feet
            c.shape().kind = EsShape.Kind.CAPSULE;
            c.shape().radius = 0.12f;
            c.shape().halfHeight = 1f;
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        // upright it reaches up: a ray 0.8 above the offset is inside its straight section
        assertTrue(helper, "upright, a ray 0.8 higher still hits it", rayAt(pig, 1.8, ANY, hurt()) != null);
        // ...and nothing is 0.8 to the side of a capsule 0.12 thick
        CollisionWorld world = CollisionWorld.existing(pig.level());
        Vector3f side = new Vector3f((float) pig.getX() + 0.8f, (float) (pig.getY() + 1.0), (float) pig.getZ() - 4f);
        assertTrue(helper, "upright, a ray 0.8 to the side misses",
                world.castRay(side, new Vector3f(0f, 0f, 8f), ANY, hurt()) == null);

        collider.rotationDegrees().set(0f, 0f, 90f);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "laid on its side, the ray to the side now hits",
                world.castRay(side, new Vector3f(0f, 0f, 8f), ANY, hurt()) != null);
        assertTrue(helper, "and the one above no longer does", rayAt(pig, 1.8, ANY, hurt()) == null);
        helper.succeed();
    }
}

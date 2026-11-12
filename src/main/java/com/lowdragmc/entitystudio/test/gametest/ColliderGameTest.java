package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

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

    private ColliderGameTest() {}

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
    static ColliderComponent mounted(GameTestHelper helper, Pig pig, Consumer<ColliderComponent> setup) {
        return mounted(helper, pig, setup, false);
    }

    /**
     * The same collider, in a prefab of its own nested in the body — a dragon whose wing is a
     * prefab — placed the way reading a prefab places one (doc 42 §4), so anything that gathers the
     * body's colliders by walking its tree has to go into the nested one to find it.
     */
    static ColliderComponent mountedInANestedPrefab(GameTestHelper helper, Pig pig, Consumer<ColliderComponent> setup) {
        return mounted(helper, pig, setup, true);
    }

    private static ColliderComponent mounted(
            GameTestHelper helper, Pig pig, Consumer<ColliderComponent> setup, boolean nested) {
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            ESObject carrier = new ESObject("HurtBox");
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.SPHERE;
            collider.shape().radius = 0.5f;
            collider.offset().set(0f, 1f, 0f);
            setup.accept(collider);
            carrier.addComponent(collider);
            if (nested) {
                ESObject part = new ESObject("part");
                part.addChild(carrier);
                PrefabUtility.instantiatePrefab(
                        root, ResourceLocation.fromNamespaceAndPath("estest", "collider_part"), ref -> part);
            } else {
                root.addChild(carrier);
            }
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
    @Nullable
    private static Object rayAt(Pig pig, double height, long queryChannel, long target) {
        CollisionWorld world = CollisionWorld.existing(pig.level());
        if (world == null) {
            return null;
        }
        // ⚠️ Doubles all the way. Building these as floats is what made these tests intermittent:
        // a game test's structures sit eleven million blocks out, where a float cannot express half
        // a block and the ray and the volume it is aimed at round apart by more than the volume's
        // own radius.
        return nearest(
                world,
                new Vec3(pig.getX() - 1.2, pig.getY() + height, pig.getZ()),
                new Vec3(pig.getX() + 1.2, pig.getY() + height, pig.getZ()),
                queryChannel,
                target);
    }

    /** Whose volume a ray meets first in {@code world}, or null — the world itself, below the query layer. */
    @Nullable
    private static Object nearest(CollisionWorld world, Vec3 from, Vec3 to, long queryChannel, long target) {
        Object[] met = {null};
        // nearest first, and the first stops the cast
        world.castAll(null, from, Collision.NO_TURN, to, queryChannel, target, (owner, point, normal, fraction) -> {
            met[0] = owner;
            return true;
        });
        return met[0];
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
        ColliderComponent collider = mounted(helper, pig, c -> {});
        // twice: the first settles the pig onto the floor, the second writes the volume where it
        // ended up. Asserting after one leaves the answer depending on a fall of one tick.
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        Object met = rayAt(pig, 1.0, ANY, hurt());
        assertTrue(helper, "a ray through the volume finds it", met != null);
        assertEq(helper, "and it is the collider component, not a native handle", collider, met);

        assertTrue(helper, "a ray well below the volume finds nothing", rayAt(pig, -1.0, ANY, hurt()) == null);
        assertTrue(helper, "and one well above it finds nothing", rayAt(pig, 4.0, ANY, hurt()) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A collider that is switched off is not there</b> — Unreal's {@code SetCollisionEnabled},
     * and the difference between "this volume is gone" and "this volume answers nothing".
     *
     * <p>(The overlap-pair tests are further down, under {@code OverlapLog}.)
     *
     * <p>⚠️⚠️ <b>The reading is a QUERY, not the flag.</b> Asserting {@code isCollisionEnabled()}
     * after setting it would pass with the whole mechanism deleted — the field would still hold what
     * it was handed. Only a ray that used to find the volume and now does not says the switch
     * reaches the world.
     *
     * <p>⚠️ And it comes back. A switch that could only turn things off would be indistinguishable
     * from one that destroys the volume, which is a different feature with the same first symptom.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aColliderThatIsSwitchedOffIsNotFound(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "it is found to begin with", rayAt(pig, 1.0, ANY, hurt()) != null);

        collider.setCollisionEnabled(false);
        // ⚠️ No tick between the call and the reading, on purpose: turning one off has to be
        // immediate or an attack already sweeping this tick still finds a volume the graph just
        // took away. Turning it ON is the other way round — it needs a transform, so it waits.
        assertTrue(helper, "off at once, without waiting for a tick", rayAt(pig, 1.0, ANY, hurt()) == null);

        collider.setCollisionEnabled(true);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "and on again after the tick that places it", rayAt(pig, 1.0, ANY, hurt()) != null);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Off survives the thing that would put it back.</b> A collider is re-placed every tick,
     * and the enabled bit is written in the same call as the transform — so the obvious way to build
     * this is also the way that quietly switches every off volume back on at the next sync.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffColliderStaysOffAcrossTicks(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        collider.setCollisionEnabled(false);

        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(pig);
            collider.syncNow();
        }

        assertTrue(helper, "still nothing there five ticks later", rayAt(pig, 1.0, ANY, hurt()) == null);
        assertTrue(helper, "and it says so", !collider.isCollisionEnabled());
        assertTrue(helper, "and it knows it is out of the world", !collider.isInWorld());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The volume is where the body is to within a millimetre</b>, eleven million blocks from
     * spawn.
     *
     * <p>⚠️ This is the assertion that pins the collision world's origin, and it is worth having
     * because the bug it guards looked for three rounds like a flaky test. A {@code float}'s
     * resolution is relative to its magnitude: near spawn the gap between two representable numbers
     * is a ten-thousandth of a block, at a million it is 6 cm, and <b>here — where every game test's
     * structures are placed — it is a whole block</b>. A collider is smaller than a block, so a
     * position narrowed to a float out here is not slightly wrong, it is further out than the volume
     * is wide, and a ray aimed at the body misses it about one time in five.
     *
     * <p>The tolerance is a millimetre rather than a block on purpose: it passes only while the
     * whole chain keeps its doubles until the numbers are small, and fails the moment anything casts
     * a world coordinate to a float again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theVolumeIsPlacedPreciselyFarFromSpawn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        // The test is only worth anything where a float cannot do the job — so that is what is
        // asserted, rather than a coordinate being past a round number.
        //
        // ⚠️⚠️ It used to read `|x| > 1_000_000`, and that is a proxy for the real requirement
        // rather than the requirement. Where the harness puts a scene depends on <b>how many tests
        // are in the suite</b>, so adding seven elsewhere moved this one to −995 406 — just inside
        // the round number, and the test failed on its own premise while the thing it guards was
        // perfectly fine. A float's gap out there is still 12 cm against a tolerance of one
        // millimetre, so the test was as meaningful as ever.
        double ulpX = Math.ulp((float) pig.getX());
        double ulpZ = Math.ulp((float) pig.getZ());
        assertTrue(
                helper,
                "a float cannot hold this position to the tolerance, which is the premise" + " (x=" + pig.getX()
                        + " ulp=" + ulpX + ", z=" + pig.getZ() + " ulp=" + ulpZ + ")",
                Math.max(ulpX, ulpZ) > 0.001);

        // ⚠️ Nudged onto a coordinate a float cannot hold out here, and that is the difference
        // between this test and a decorative one. Game test scenes are placed at different offsets,
        // and a scene that happened to land on a whole number would round exactly — so the first
        // draft of this passed against a version that narrowed each side before subtracting, which
        // is precisely the mistake it is here to catch. A fraction of a block cannot survive a cast
        // at eleven million; it survives the subtraction.
        pig.setPos(pig.getX() + 0.317, pig.getY(), pig.getZ() + 0.719);
        ESGameTestHelpers.tick(pig);

        Vec3 at = collider.worldPositionAbsolute();
        // the collider sits one block above its object, and the object is at the tree root
        assertEq(helper, "x is the body's", pig.getX(), at.x, 0.001);
        assertEq(helper, "z is the body's", pig.getZ(), at.z, 0.001);
        assertEq(helper, "and y is one block above it", pig.getY() + 1.0, at.y, 0.001);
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
        mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "found where it started", rayAt(pig, 1.0, ANY, hurt()) != null);

        // ⚠️ A ray fixed in space, so that "it moved" cannot be satisfied by a ray that moved with
        // it — rayAt follows the pig, and on its own would pass against a volume welded to the world
        Vec3 from = new Vec3(pig.getX() - 1.2, pig.getY() + 1.0, pig.getZ());
        Vec3 to = new Vec3(pig.getX() + 1.2, pig.getY() + 1.0, pig.getZ());
        CollisionWorld world = CollisionWorld.existing(pig.level());
        assertTrue(helper, "the fixed ray finds it too", nearest(world, from, to, ANY, hurt()) != null);

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 3);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "the volume went with the body", rayAt(pig, 1.0, ANY, hurt()) != null);
        assertTrue(helper, "and is no longer where it was", nearest(world, from, to, ANY, hurt()) == null);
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
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);

        // ⚠️ Both of these look for the same kind of volume (this collider's own channel, es:hurt).
        // What differs is what is DOING the asking — which is the half of the filter the response
        // table writes, and the half that was missing until this assertion asked for it.
        long hurt = hurt();
        assertTrue(helper, "an attack-flavoured query finds it", rayAt(pig, 1.0, attack, hurt) != null);
        assertTrue(
                helper,
                "a trigger-flavoured one does not, because a hurt box ignores triggers",
                rayAt(pig, 1.0, trigger, hurt) == null);

        // and the other way round: the table is what decides, so changing it changes the answer
        collider.setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.OVERLAP);
        ESGameTestHelpers.tick(pig);
        assertTrue(
                helper,
                "a trigger finds it once the table stops ignoring triggers",
                rayAt(pig, 1.0, trigger, hurt) != null);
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
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "an object-mounted collider is in the world", rayAt(pig, 1.0, ANY, hurt()) != null);

        // the same object, now a joint of a rig with no pose: a source that answers null to
        // everything is exactly what a server outside a montage window has
        collider.owner().transform().bindToJoint(new EmptyPoseSource(), 0);
        ESGameTestHelpers.tick(pig);

        assertTrue(helper, "bound to an unposed joint, it is out of the world", rayAt(pig, 1.0, ANY, hurt()) == null);

        collider.owner().transform().bindToJoint(null, -1);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "and unbinding puts it back", rayAt(pig, 1.0, ANY, hurt()) != null);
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
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "placed where it started", rayAt(pig, 1.0, ANY, hurt()) != null);

        // the body has moved this tick; the collider's own tick has not run yet
        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 3);

        assertTrue(
                helper,
                "and until something asks, the volume is still where it was",
                rayAt(pig, 1.0, ANY, hurt()) == null);

        collider.syncNow(); // what a script node does before querying

        assertTrue(helper, "the pull brings it to where the body is now", rayAt(pig, 1.0, ANY, hurt()) != null);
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
        mounted(helper, pig, c -> {});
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
     * ⭐⭐ <b>A volume follows its profile until it is edited</b> — Unreal's profile rules
     * ({@code BodyInstance.cpp:564–611}): picking a profile writes its three values; changing any of
     * them makes the volume Custom, <i>even onto exactly another profile's values</i>; writing the same
     * answer changes nothing. And the masks the backend filters on are the table, read out. No natives
     * and no level — a failure here names itself rather than as "the ray missed".
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeFollowsItsProfileUntilItIsEdited(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        long attack = CollisionChannels.bit(CollisionChannels.ATTACK_ID);
        long trigger = CollisionChannels.bit(CollisionChannels.TRIGGER_ID);
        long hurt = CollisionChannels.bit(CollisionChannels.HURT_ID);

        ColliderComponent collider = new ColliderComponent();
        assertEq(helper, "a new volume is a hurt box", CollisionProfiles.HURT_BOX, collider.profile());
        assertEq(helper, "its own channel is what it IS", hurt, collider.objectTypeBit());
        assertTrue(helper, "an attack can find it", (collider.responses().anyMask() & attack) != 0);
        assertEq(helper, "a trigger cannot", 0L, collider.responses().anyMask() & trigger);
        assertEq(helper, "and it stops no attack", 0L, collider.responses().blockMask() & attack);

        collider.setResponse(CollisionChannels.TRIGGER_ID, ChannelResponse.IGNORE);
        assertEq(helper, "the answer it already gives changes nothing", CollisionProfiles.HURT_BOX, collider.profile());

        collider.setResponse(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        assertEq(
                helper,
                "a blocking channel is in the block mask",
                attack,
                collider.responses().blockMask() & attack);
        assertTrue(
                helper,
                "and in the any-mask, which is what the broad phase filters on",
                (collider.responses().anyMask() & attack) != 0);
        assertEq(
                helper,
                "an edit makes it Custom — though these are exactly the shield's values",
                CollisionProfiles.CUSTOM,
                collider.profile());

        collider.setProfile(CollisionProfiles.TRIGGER);
        assertEq(helper, "picking a profile takes it", CollisionProfiles.TRIGGER, collider.profile());
        assertEq(helper, "and its type", CollisionChannels.TRIGGER_ID, collider.objectType());
        assertEq(
                helper,
                "and its whole table",
                CollisionProfiles.get(CollisionProfiles.TRIGGER).responses(),
                collider.responses());

        collider.setObjectType(CollisionChannels.TRIGGER_ID);
        assertEq(
                helper,
                "naming the type is an edit even when it is the same one, as in Unreal",
                CollisionProfiles.CUSTOM,
                collider.profile());

        collider.setProfile(CollisionProfiles.ATTACK_VOLUME);
        assertTrue(helper, "a blade's profile starts it off", !collider.isCollisionEnabled());
        collider.setCollisionEnabled(true);
        assertEq(helper, "and switching it is an edit too", CollisionProfiles.CUSTOM, collider.profile());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Borrowing the switch</b> (doc 41 §4.3): two windows swinging one blade cannot switch each
     * other off; the last one closed puts back what the switch says; a write during a lease wins for
     * good; and borrowing writes nothing, so the blade stays on its profile.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void leasesHoldABladeOnAndAWriteDuringThemWins(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(0.2f));
        assertTrue(helper, "a blade starts off", !blade.isCollisionEnabled());

        CollisionLease first = blade.lease();
        CollisionLease second = blade.lease();
        assertTrue(helper, "borrowed, it is on", blade.isCollisionEnabled());
        first.close();
        assertTrue(helper, "one window closing does not switch it off under the other", blade.isCollisionEnabled());
        first.close();
        assertEq(helper, "closing twice is harmless", 1, blade.leaseCount());
        second.close();
        assertTrue(helper, "the last one closed puts back what the switch says", !blade.isCollisionEnabled());
        assertEq(helper, "and borrowing wrote nothing", CollisionProfiles.ATTACK_VOLUME, blade.profile());

        CollisionLease held = blade.lease();
        blade.setCollisionEnabled(false);
        assertTrue(helper, "a write during a lease wins at once", !blade.isCollisionEnabled());
        CollisionLease another = blade.lease();
        assertTrue(helper, "a second window opening meanwhile does not undo it", !blade.isCollisionEnabled());
        another.close();
        held.close();
        assertTrue(helper, "nor does closing them", !blade.isCollisionEnabled());

        CollisionLease fresh = blade.lease();
        assertTrue(
                helper,
                "a borrow starting from none lights it again — the write lasted as long as the "
                        + "borrows it was made under",
                blade.isCollisionEnabled());
        fresh.close();

        blade.setCollisionEnabled(true);
        CollisionLease last = blade.lease();
        last.close();
        assertTrue(helper, "a switch that is on stays on when a lease ends", blade.isCollisionEnabled());
        helper.succeed();
    }

    /**
     * <b>A volume that is off has nothing to ask with</b> — Unreal's component with no collision
     * (doc 41 §5): asked as itself it finds nothing, and in particular not what stood where it was
     * last placed.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeThatIsOffFindsNothing(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent volume = watcher(helper, body);
        walker.moveTo(body.getX(), body.getY(), body.getZ());
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertTrue(
                helper,
                "on, it finds the body standing in it",
                Collision.overlapVolume(volume).ignore(body).world(false).multi().stream()
                        .anyMatch(found -> found.entity() == walker));

        volume.setCollisionEnabled(false);
        assertTrue(
                helper,
                "off, it finds nothing",
                Collision.overlapVolume(volume)
                        .ignore(body)
                        .world(false)
                        .multi()
                        .isEmpty());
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
        Vec3 sideFrom = new Vec3(pig.getX() + 0.8, pig.getY() + 1.0, pig.getZ() - 1.5);
        Vec3 sideTo = new Vec3(pig.getX() + 0.8, pig.getY() + 1.0, pig.getZ() + 1.5);
        assertTrue(
                helper, "upright, a ray 0.8 to the side misses", nearest(world, sideFrom, sideTo, ANY, hurt()) == null);

        collider.rotationDegrees().set(0f, 0f, 90f);
        ESGameTestHelpers.tick(pig);

        assertTrue(
                helper,
                "laid on its side, the ray to the side now hits",
                nearest(world, sideFrom, sideTo, ANY, hurt()) != null);
        assertTrue(helper, "and the one above no longer does", rayAt(pig, 1.8, ANY, hurt()) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A collider costs no replication slot</b>, and that is a decision rather than an
     * accident.
     *
     * <p>Unreal replicates none of this — {@code UPrimitiveComponent} has no {@code DOREPLIFETIME}
     * at all — because collision state is <b>derived</b>: a montage notify, an ability or a script
     * flips it, and all of those already happen on every machine. The same holds here, because a
     * script graph runs on every copy of the entity.
     *
     * <p>⚠️⚠️ <b>The guard is worth the four lines.</b> A collider is the component this project has
     * the most instances of, and one {@code ESStateField.NET} added to it later — for a reason that
     * will look perfectly good at the time — puts every one of them into the per-entity slot list,
     * into the per-tick dirty scan and into the periodic audit. Nothing would fail; a body with a
     * dozen volumes would simply start costing a dozen more slots than it did, and this is the line
     * that says somebody chose otherwise.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aColliderTakesNoReplicationSlot(GameTestHelper helper) {
        assertTrue(helper, "a collider replicates nothing — see the note", !new ColliderComponent().replicatesState());
        helper.succeed();
    }

    // ---- overlap, as a pair (doc 33 §34): Unreal's OnComponentBegin/EndOverlap ----

    /**
     * Every overlap one volume reported, in order, as {@code "+id"} / {@code "-id"} — subscribed on the
     * volume itself, so another test's overlaps elsewhere in the world cannot land in it.
     */
    private static final class OverlapLog implements AutoCloseable {
        final List<String> events = new java.util.ArrayList<>();
        private final List<com.lowdragmc.entitystudio.core.util.Subscription> subscriptions =
                new java.util.ArrayList<>();

        OverlapLog(ColliderComponent volume) {
            subscriptions.add(volume.onBeginOverlap(
                    overlap -> events.add("+" + overlap.other().getId())));
            subscriptions.add(volume.onEndOverlap(
                    overlap -> events.add("-" + overlap.other().getId())));
        }

        @Override
        public void close() {
            subscriptions.forEach(com.lowdragmc.entitystudio.core.util.Subscription::close);
        }
    }

    /**
     * A trigger volume on {@code watcher} that reports what walks in, and the log it writes to.
     *
     * <p>⚠️ Radius 1.5 and no offset, so a pig on the same block is inside and one six blocks away
     * is not — the two places the tests below move between. Wide enough that a tick of settling
     * cannot carry a body across the boundary by accident.
     *
     * <p>⚠️ A <b>trigger</b>, not the hurt box a new volume is: a hurt box and a body ignore each
     * other (doc 41 §3.3), so a hurt box reporting overlaps would report nothing, and every test
     * below would be asserting silence for the wrong reason.
     */
    private static ColliderComponent watcher(GameTestHelper helper, Pig body) {
        return mounted(helper, body, c -> {
            c.shape().kind = EsShape.Kind.SPHERE;
            c.shape().radius = 1.5f;
            c.offset().set(0f, 0f, 0f);
            c.setProfile(CollisionProfiles.TRIGGER);
            c.setGenerateOverlapEvents(true);
        });
    }

    /**
     * ⭐⭐⭐ <b>Begin and end, both of them</b> — Unreal's {@code OnComponentBeginOverlap} and
     * {@code OnComponentEndOverlap}, which this layer had neither of.
     *
     * <p>⚠️⚠️ <b>The end is the assertion.</b> A begin on its own is what the attack window already
     * gave; everything this pair exists for — a body that stops standing in fire, a beam that leaves
     * its target, a door that closes — is the other half, and a test that checked only the begin
     * would pass with the whole end path deleted.
     *
     * <p>⚠️ And once each. A volume that re-reported a body it already knew about, every tick, would
     * be the stream of pulses that was already there under another name.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeReportsWhatWalksInAndOutExactlyOnce(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent volume = watcher(helper, body);
        try (OverlapLog log = new OverlapLog(volume)) {
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "nothing is inside to begin with", 0, log.events.size());

            walker.moveTo(body.getX(), body.getY(), body.getZ());
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "it walked in, once", List.of("+" + walker.getId()), log.events);

            walker.moveTo(body.getX() + 7, body.getY(), body.getZ() + 7);
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "and out again, once", List.of("+" + walker.getId(), "-" + walker.getId()), log.events);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Switching the volume off ends what was inside it</b> — Unreal says this in a comment
     * on the line that does it: <i>"End all overlaps that exist, in case GetGenerateOverlapEvents()
     * was true last tick (i.e. was just turned off)"</i>.
     *
     * <p>⚠️⚠️ Without it the body never left as far as any graph is concerned, and a door opened on
     * begin stays open for ever. It is the easiest half of this feature to leave out, because
     * everything looks correct until somebody switches a volume off with something standing in it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void switchingAVolumeOffEndsWhatWasInsideIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        // ⚠️ Spawned apart and moved in, not spawned on top: two bodies in one block are pushed
        // apart by vanilla before the third tick, and "it is inside" then depends on which way.
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent volume = watcher(helper, body);
        try (OverlapLog log = new OverlapLog(volume)) {
            walker.moveTo(body.getX(), body.getY(), body.getZ());
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "it is inside", List.of("+" + walker.getId()), log.events);

            volume.setCollisionEnabled(false);
            // ⚠️ No tick in between: the end is sent by the switch itself, as Unreal's is, not by the
            // next update — by which time whatever it was meant to undo has run a tick longer
            assertEq(
                    helper,
                    "switching the volume off ended the overlap on the spot",
                    List.of("+" + walker.getId(), "-" + walker.getId()),
                    log.events);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>What a volume is overlapping can be asked, and the answer is the same set the events
     * maintain</b> — Unreal's {@code GetOverlappingActors} / {@code IsOverlappingActor}.
     *
     * <p>⚠️⚠️ <b>Not a fresh query, and that is the point.</b> Answering by sweeping the world again
     * would let a graph that counted begins and ends disagree with a graph that asked — the same
     * question with two answers, and a bug nobody could reproduce. So the reading below is taken
     * against the events: what walked in is in the list, and what walked out is not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAVolumeIsOverlappingCanBeAsked(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent volume = watcher(helper, body);

        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertEq(helper, "nothing inside to begin with", 0, volume.overlapping().size());

        walker.moveTo(body.getX(), body.getY(), body.getZ());
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertEq(helper, "one inside", 1, volume.overlapping().size());
        assertTrue(
                helper, "and it is the one that walked in", volume.overlapping().contains(walker));

        walker.moveTo(body.getX() + 7, body.getY(), body.getZ() + 7);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertEq(helper, "and out again", 0, volume.overlapping().size());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A volume reports nothing until it is asked to.</b> A volume made bare starts with its
     * events off, as Unreal's skeletal mesh does ({@code SkeletalMeshComponent.cpp:449}) — a hurt box
     * is the commonest volume there is, and one reporting by default would put an overlap query on
     * every one of them every tick. The presets that exist to report (a trigger, a blade) are made
     * with it on ({@code ColliderComponent.trigger}).
     *
     * <p>⚠️ On the trigger preset, which pairs with a body: on a hurt box — which ignores bodies —
     * the silence below would say nothing about the flag.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeReportsNothingUntilItIsAskedTo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        walker.moveTo(body.getX(), body.getY(), body.getZ());
        // ⚠️ On the walker's entity, and before the volume exists: mounting places the volume and runs
        // its first update, so a log on the volume itself would come too late to hear a begin that
        // the flag failed to stop
        List<String> walkerHeard = new java.util.ArrayList<>();
        var told = com.lowdragmc.entitystudio.runtime.collision.Body.of(walker)
                .onBeginOverlap(overlap -> walkerHeard.add("+" + overlap.other().getId()));
        ColliderComponent volume;
        try {
            volume = mounted(helper, body, c -> {
                c.shape().kind = EsShape.Kind.SPHERE;
                c.shape().radius = 1.5f;
                c.offset().set(0f, 0f, 0f);
                c.setProfile(CollisionProfiles.TRIGGER);
            });
            assertTrue(helper, "off by default", !volume.isGeneratingOverlapEvents());

            try (OverlapLog log = new OverlapLog(volume)) {
                for (int i = 0; i < 3; i++) {
                    ESGameTestHelpers.tick(body);
                }
                assertEq(helper, "and says nothing, with a body standing in it", 0, log.events.size());
            }
        } finally {
            told.close();
        }
        assertEq(helper, "holds nothing", 0, volume.overlapping().size());
        assertEq(helper, "and the body standing in it was told nothing either", List.of(), walkerHeard);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A volume that loses its pose ends what was inside it</b> — the third way out of the world
     * beside the switch and the release: a joint nobody is posing (a server outside a montage window).
     * Unreal's {@code UpdateOverlaps} ends everything a component is holding once it stops generating
     * overlaps, for whatever reason, and says so in a comment on the line.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeThatLosesItsPoseEndsWhatWasInsideIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig body = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(11, 2, 11));
        ColliderComponent volume = watcher(helper, body);
        try (OverlapLog log = new OverlapLog(volume)) {
            walker.moveTo(body.getX(), body.getY(), body.getZ());
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "it is inside", List.of("+" + walker.getId()), log.events);

            volume.owner().transform().bindToJoint(new EmptyPoseSource(), 0);
            ESGameTestHelpers.tick(body);
            assertTrue(helper, "bound to an unposed joint, the volume is out of the world", !volume.isInWorld());
            assertEq(
                    helper,
                    "and ended what it was holding",
                    List.of("+" + walker.getId(), "-" + walker.getId()),
                    log.events);
        } finally {
            volume.owner().transform().bindToJoint(null, -1);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>On a machine with no backend, a body of ours is still met as its box</b> (doc 41 §3.4,
     * §14): its volumes hold nothing, so precise first must not step the body aside for them — or
     * nothing could hit an ES character at all where the natives are missing.
     *
     * <p>⚠️ In the Nether, with the backend swapped out for the empty one ({@link CollisionWorld#useBackend}):
     * a world keeps the backend it was made with, and the overworld's was made long ago by the other
     * scenes — the Nether's is made here, and nothing else in a run lives there.
     */
    @GameTest(template = "empty", batch = "collider_no_backend")
    @PrefixGameTestTemplate(false)
    public static void withNoBackendABodyOfOursIsStillItsBox(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        var nether = helper.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        assertTrue(helper, "the server has a Nether", nether != null);
        var was = CollisionWorld.backend();
        CollisionWorld.unload(nether);
        CollisionWorld.useBackend(new com.lowdragmc.entitystudio.runtime.collision.NoCollisionBackend("test"));
        Pig pig = net.minecraft.world.entity.EntityType.PIG.create(nether);
        try {
            assertTrue(helper, "a pig could be made", pig != null);
            pig.setNoGravity(true);
            pig.moveTo(8.5, 200.0, 8.5, 0f, 0f);
            var tree = MoverPrefabs.giveBody(pig, () -> {
                ESObject root = new ESObject("body");
                ESObject carrier = new ESObject("HurtBox");
                carrier.addComponent(ColliderComponent.hurtBox(EsShape.sphere(0.5f)));
                root.addChild(carrier);
                return root;
            });
            assertTrue(helper, "the body was built", tree != null);
            ESGameTestHelpers.tick(pig);
            ESGameTestHelpers.tick(pig);
            ColliderComponent volume = tree.root().getComponentInChildren(ColliderComponent.class);
            assertTrue(helper, "the volume is out of the world, there being none to be in", !volume.isInWorld());
            // the one rule every query and vanilla's aim ask before stepping a body aside
            assertTrue(
                    helper,
                    "so an attack of ours meets the box",
                    !com.lowdragmc.entitystudio.runtime.collision.Body.answersByVolumes(
                            pig, CollisionChannels.ATTACK_ID, ~0L));
            assertTrue(helper, "and so does vanilla's aim", !VanillaHits.aimsAtVolumes(pig));
        } finally {
            if (pig != null) {
                pig.discard();
            }
            CollisionWorld.useBackend(was);
            CollisionWorld.unload(nether);
        }
        helper.succeed();
    }

    // ---- the review round (2026-09-25) ----

    /**
     * ⭐⭐ <b>A level's world made again takes its volumes in</b> — what switching the backend does to a live
     * level.
     *
     * <p>⚠️⚠️ Matched by level alone, a collider kept the closed world's volume, called itself in the
     * world — so its body stepped aside, precise first — and could be found by nothing.
     */
    @GameTest(template = "empty", batch = "collider_world_swap")
    @PrefixGameTestTemplate(false)
    public static void aWorldMadeAgainTakesItsVolumesIn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        CollisionChannels.bootstrap();
        var nether = helper.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        assertTrue(helper, "the server has a Nether", nether != null);
        CollisionWorld.unload(nether);
        Pig pig = net.minecraft.world.entity.EntityType.PIG.create(nether);
        try {
            assertTrue(helper, "a pig could be made", pig != null);
            pig.setNoGravity(true);
            pig.moveTo(8.5, 200.0, 8.5, 0f, 0f);
            var tree = MoverPrefabs.giveBody(pig, () -> {
                ESObject root = new ESObject("body");
                ESObject carrier = new ESObject("HurtBox");
                ColliderComponent collider = ColliderComponent.hurtBox(EsShape.sphere(0.5f));
                collider.offset().set(0f, 1f, 0f);
                carrier.addComponent(collider);
                root.addChild(carrier);
                return root;
            });
            assertTrue(helper, "the body was built", tree != null);
            ColliderComponent volume = tree.root().getComponentInChildren(ColliderComponent.class);
            ESGameTestHelpers.tick(pig);
            ESGameTestHelpers.tick(pig);
            CollisionWorld first = CollisionWorld.existing(nether);
            assertEq(helper, "it is in the Nether's world", volume, rayAt(pig, 1.0, ANY, hurt()));

            CollisionWorld.unload(nether);
            ESGameTestHelpers.tick(pig);
            assertTrue(
                    helper,
                    "a new world was made",
                    CollisionWorld.existing(nether) != null && CollisionWorld.existing(nether) != first);
            assertEq(helper, "and the volume is in it, to be found", volume, rayAt(pig, 1.0, ANY, hurt()));
        } finally {
            if (pig != null) {
                pig.discard();
            }
            CollisionWorld.unload(nether);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A switched-off component asked a question stays out of the world</b>.
     *
     * <p>⚠️⚠️ A query aimed at a volume places it first, and that used to bring a disabled component's volume
     * back — where nothing ticked it again, so it stayed there for triggers to pair with for good.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDisabledColliderAskedAQuestionStaysOut(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "it is found to begin with", collider, rayAt(pig, 1.0, ANY, hurt()));
        int volumes = CollisionWorld.existing(pig.level()).census().volumes();

        collider.setEnabled(false);
        Collision.overlapVolume(collider).multi();
        Collision.sweepVolume(collider, pig.position(), pig.position().add(0.0, 1.0, 0.0))
                .multi();
        assertTrue(
                helper,
                "asked two questions, it did not come back",
                !collider.isInWorld() && rayAt(pig, 1.0, ANY, hurt()) == null);
        assertEq(
                helper,
                "and the world holds one volume fewer",
                volumes - 1,
                CollisionWorld.existing(pig.level()).census().volumes());

        collider.setEnabled(true);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "enabled again, it is back", collider, rayAt(pig, 1.0, ANY, hurt()));
        helper.succeed();
    }

    /**
     * ⭐ <b>A profile set while a window borrows the volume wins over the borrow</b> — its switch is written,
     * as {@code Set Collision Enabled} writes it. A blade given NoCollision mid-swing used to keep hitting
     * until the window ended, while its profile already said NoCollision.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aProfileSetDuringABorrowWinsOverIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent blade = mounted(helper, pig, c -> c.setProfile(CollisionProfiles.ATTACK_VOLUME));
        CollisionLease lease = blade.lease();
        try {
            ESGameTestHelpers.tick(pig);
            assertTrue(helper, "borrowed, it is on", blade.isCollisionEnabled() && blade.isInWorld());
            blade.setProfile(CollisionProfiles.NO_COLLISION);
            assertTrue(
                    helper,
                    "on NoCollision it is off at once, the borrow notwithstanding",
                    !blade.isCollisionEnabled() && !blade.isInWorld());
        } finally {
            lease.close();
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A profile nothing registered makes the volume Custom</b> and changes no value — Unreal's
     * {@code InvalidateCollisionProfileName} ({@code BodyInstance.cpp:4508–4512}). Kept as a name, it read
     * back as a preset that had applied nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUnknownProfileMakesTheVolumeCustom(GameTestHelper helper) {
        CollisionProfiles.bootstrap();
        ColliderComponent volume = ColliderComponent.hurtBox(EsShape.sphere(0.5f));
        String type = volume.objectType();
        var table = volume.responses();
        volume.setProfile("es:no_such_profile");
        assertEq(helper, "it is Custom", CollisionProfiles.CUSTOM, volume.profile());
        assertEq(helper, "its type is what it was", type, volume.objectType());
        assertEq(helper, "and so is its table", table, volume.responses());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A frame never moves the volume in the world</b> — only where it is drawn.
     *
     * <p>⚠️⚠️ Frames wrote the collision world: between a frame and the next tick every client volume stood
     * at a render-interpolated pose, and whatever ticked first on the client met it where the server's copy
     * never was.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFrameNeverMovesTheVolumeInTheWorld(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = mounted(helper, pig, c -> {});
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        Vec3 placed = collider.worldPositionAbsolute();
        pig.setPos(pig.getX() + 0.5, pig.getY(), pig.getZ());
        collider.updateFrame(0.05f);
        assertTrue(
                helper,
                "the world's copy stayed where the tick put it: " + collider.worldPositionAbsolute(),
                collider.worldPositionAbsolute().distanceTo(placed) < 1.0E-6);
        assertTrue(
                helper,
                "and the drawing moved with the body: " + collider.drawnPositionAbsolute(),
                Math.abs(collider.drawnPositionAbsolute().x - (placed.x + 0.5)) < 1.0E-3);
        ESGameTestHelpers.tick(pig);
        assertTrue(
                helper,
                "the next tick places it",
                Math.abs(collider.worldPositionAbsolute().x - (placed.x + 0.5)) < 1.0E-3);
        helper.succeed();
    }
}

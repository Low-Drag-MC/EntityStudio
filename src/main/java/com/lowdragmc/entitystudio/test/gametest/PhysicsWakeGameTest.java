package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsWake;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A simulated body waking or falling asleep, told to whoever listens (doc 90 §7, {@link PhysicsWake}): a crate coming
 * to rest and pushed, a ragdoll bone by bone; seen only while somebody listens, from a silent first look; not told when
 * woken or put to sleep by its own functions, nor for a body that does not simulate.
 *
 * <p>Each waits for the level's physics to settle the body, however long that takes, rather than reading a fixed tick.
 * A batch each: the prefab a body is given is the server's one test prefab.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsWakeGameTest {

    private static final String BATCH = "es_physics_wake";
    private static final String STILL = "estest:wake_still";
    private static final String HUMANOID = "estest:wake_humanoid";

    private PhysicsWakeGameTest() {}

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return false;
        }
        return true;
    }

    /** A block-wide Physics Actor box standing on the root's origin, and the root's rigid body. */
    private static ESObject crate() {
        ESObject root = new ESObject("Crate");
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
        box.offset().set(0f, 0.5f, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(box);
        root.addComponent(new RigidBodyComponent());
        return root;
    }

    /** A crate a block above the floor, falling as the test starts. */
    private static StudioEntity droppedCrate(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 3, 3));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, PhysicsWakeGameTest::crate);
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static RigidBodyComponent rigidBody(StudioEntity entity) {
        PrefabInstance tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(RigidBodyComponent.class);
    }

    private static void assertMade(GameTestHelper helper, StudioEntity crate) {
        RigidBodyComponent body = rigidBody(crate);
        assertTrue(
                helper,
                "the body is made, simulating",
                body != null && body.currentBody() != null && body.currentBody().type() == BodyType.DYNAMIC);
    }

    private static boolean asleep(StudioEntity crate) {
        RigidBodyComponent body = rigidBody(crate);
        return body != null && body.currentBody() != null && !body.currentBody().isAwake();
    }

    /** At rest and asleep, and told so {@code sleeps} times in all. */
    private static void assertRestsTold(GameTestHelper helper, StudioEntity crate, Told told, int sleeps) {
        assertTrue(helper, "at rest, asleep", asleep(crate));
        assertEq(helper, "told it slept", sleeps, told.slept.size());
    }

    /** Up, four blocks a second: a push through its handle, which wakes it as any push would. */
    private static void push(RigidBodyComponent body) {
        body.getPhysicsBody().addImpulse(new Vector3f(0f, body.getMass() * 4f, 0f), false);
    }

    /** The ragdoll's bones still awake, each with its speed: what a failed wait for rest says. */
    private static String awakeBones(AnimationComponent source) {
        PoseSourcePhysics physics = source.physicsInLevel();
        if (physics == null || physics.instance() == null) {
            return "no ragdoll";
        }
        PhysicsAssetInstance running = physics.instance();
        List<String> awake = new ArrayList<>();
        for (int i = 0; i < running.bodyCount(); i++) {
            Body body = running.isLive(i) ? running.body(i) : null;
            if (body != null && body.isAwake()) {
                awake.add(running.bodySource(i).bone + (running.isSimulating(i) ? "" : " (kinematic)") + " "
                        + String.format(
                                "%.3f", body.linearVelocity(new Vector3f()).length()));
            }
        }
        return awake.toString();
    }

    /** What the two events told, through the script events; closed together. */
    private static final class Told {
        final List<PhysicsWake.Change> woke = new ArrayList<>();
        final List<PhysicsWake.Change> slept = new ArrayList<>();
        private final List<Subscription> subscriptions = new ArrayList<>();

        static Told on(PhysicsWake.Source source) {
            Told told = new Told();
            told.subscriptions.add(PhysicsWake.ON_COMPONENT_WAKE.listen(source, Map.of(), told.woke::add));
            told.subscriptions.add(PhysicsWake.ON_COMPONENT_SLEEP.listen(source, Map.of(), told.slept::add));
            return told;
        }

        static List<String> bones(List<PhysicsWake.Change> changes) {
            return changes.stream().map(PhysicsWake.Change::bone).toList();
        }

        static long count(List<PhysicsWake.Change> changes, String bone) {
            return changes.stream().filter(change -> change.bone().equals(bone)).count();
        }

        void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    /**
     * Falling, then come to rest: told it slept, of the rigid body, no bone. Pushed: told it woke. At rest again: told
     * again. Nothing for its fall — it was awake when first looked at.
     */
    @GameTest(template = "empty", batch = BATCH + "_rest", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aCrateComingToRestIsToldAsleepAndAPushAsAwake(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Told[] told = new Told[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertMade(helper, crate))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "falling, awake",
                            rigidBody(crate).currentBody().isAwake());
                    told[0] = Told.on(rigidBody(crate));
                })
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 1))
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    assertEq(helper, "its fall was no wake", List.of(), told[0].woke);
                    PhysicsWake.Change slept = told[0].slept.getFirst();
                    assertTrue(helper, "told of the rigid body", slept.component() == body);
                    assertEq(helper, "with no bone", "", slept.bone());
                    push(body);
                    assertTrue(helper, "the push woke it", body.currentBody().isAwake());
                })
                .thenWaitUntil(() -> assertEq(helper, "told it woke", 1, told[0].woke.size()))
                .thenExecute(() -> {
                    PhysicsWake.Change woke = told[0].woke.getFirst();
                    assertTrue(helper, "told of the rigid body", woke.component() == rigidBody(crate));
                    assertEq(helper, "with no bone", "", woke.bone());
                })
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 2))
                .thenExecute(() -> {
                    assertEq(helper, "and one wake for one push", 1, told[0].woke.size());
                    told[0].close();
                })
                .thenSucceed();
    }

    /**
     * Nobody listening, nothing is looked at: the body never met the watch. A listener arriving at a body already
     * asleep hears nothing for it — the first look is where it starts — then hears the next change. Once the last one
     * leaves, what was seen is let go and nothing is looked at again.
     */
    @GameTest(template = "empty", batch = BATCH + "_first_look", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aListenerLooksFirstAndNobodyListeningLooksAtNothing(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Told[] told = new Told[1];
        Body[] raw = new Body[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    assertMade(helper, crate);
                    assertTrue(helper, "at rest, asleep, nobody listening", asleep(crate));
                })
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    raw[0] = body.currentBody();
                    assertTrue(
                            helper,
                            "never looked at",
                            raw[0].attachment(PhysicsWake.Watch.class) == null
                                    && !body.wakeWatch().wantsLook());
                    told[0] = Told.on(body);
                    assertTrue(
                            helper,
                            "a listener asks for a look",
                            body.wakeWatch().wantsLook());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    assertTrue(
                            helper,
                            "looked at once somebody listened",
                            raw[0].attachment(PhysicsWake.Watch.class) == body.wakeWatch());
                    assertEq(helper, "asleep when first looked at: no sleep told", List.of(), told[0].slept);
                    assertEq(helper, "nor a wake", List.of(), told[0].woke);
                    push(body);
                })
                .thenWaitUntil(() -> assertEq(helper, "the next change is told", 1, told[0].woke.size()))
                .thenExecute(() -> told[0].close())
                .thenIdle(2)
                .thenExecute(() -> assertTrue(
                        helper,
                        "nobody listening again, nothing looked at",
                        !rigidBody(crate).wakeWatch().wantsLook()))
                .thenSucceed();
    }

    /** Woken and put to sleep by the rigid body's own functions: not told. */
    @GameTest(template = "empty", batch = BATCH + "_component", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void wakingOrSleepingItByItsComponentIsNotTold(GameTestHelper helper) {
        onPurposeIsNotTold(helper, RigidBodyComponent::wakeRigidBody, RigidBodyComponent::putRigidBodyToSleep);
    }

    /** Woken and put to sleep through its {@code PhysicsBody} handle, as a script holding the body does: not told. */
    @GameTest(template = "empty", batch = BATCH + "_handle", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void wakingOrSleepingItByItsHandleIsNotTold(GameTestHelper helper) {
        onPurposeIsNotTold(helper, body -> body.getPhysicsBody().wakeRigidBody(), body -> body.getPhysicsBody()
                .putRigidBodyToSleep());
    }

    /**
     * At rest, woken on purpose: not told, and left alone it falls asleep again by itself, which is. Pushed (told),
     * then put to sleep on purpose in the air: not told, and asleep it stays.
     */
    private static void onPurposeIsNotTold(
            GameTestHelper helper, Consumer<RigidBodyComponent> wake, Consumer<RigidBodyComponent> sleep) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Told[] told = new Told[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertMade(helper, crate))
                .thenExecute(() -> told[0] = Told.on(rigidBody(crate)))
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 1))
                .thenExecute(() -> {
                    wake.accept(rigidBody(crate));
                    assertTrue(
                            helper,
                            "woken on purpose",
                            rigidBody(crate).currentBody().isAwake());
                })
                .thenIdle(3)
                .thenExecute(() -> assertEq(helper, "which is not told", List.of(), told[0].woke))
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 2))
                .thenExecute(() -> push(rigidBody(crate)))
                .thenWaitUntil(() -> assertEq(helper, "a push is told", 1, told[0].woke.size()))
                .thenExecute(() -> {
                    sleep.accept(rigidBody(crate));
                    assertTrue(helper, "put to sleep on purpose, in the air", asleep(crate));
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(helper, "still asleep", asleep(crate));
                    assertEq(helper, "which is not told", 2, told[0].slept.size());
                    assertEq(helper, "nor anything else", 1, told[0].woke.size());
                    told[0].close();
                })
                .thenSucceed();
    }

    /**
     * A body that does not simulate is not watched: asleep on the floor, made kinematic and carried along — awake, a
     * change a simulating body is told of — nothing is told. Simulating again it is looked at afresh, its waking by the
     * switch not told, and its coming to rest again is.
     */
    @GameTest(template = "empty", batch = BATCH + "_kinematic", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatDoesNotSimulateIsNotWatched(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Told[] told = new Told[1];
        Body[] raw = new Body[1];
        Vec3[] start = new Vec3[1];
        double[] bodyX = new double[1];
        List<Boolean> awakeWhileCarried = new ArrayList<>();
        boolean[] carrying = {false};
        helper.onEachTick(() -> {
            if (carrying[0]) {
                awakeWhileCarried.add(raw[0].isAwake());
            }
        });
        GameTestSequence sequence = helper.startSequence()
                .thenWaitUntil(() -> {
                    assertMade(helper, crate);
                    assertTrue(helper, "at rest, asleep", asleep(crate));
                })
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    raw[0] = body.currentBody();
                    assertTrue(helper, "simulating, it counts", PhysicsWake.counts(raw[0]));
                    told[0] = Told.on(body);
                    body.setSimulatePhysics(false);
                    assertTrue(
                            helper,
                            "kinematic, the same body, and it does not count",
                            body.currentBody() == raw[0]
                                    && raw[0].type() == BodyType.KINEMATIC
                                    && !PhysicsWake.counts(raw[0]));
                    start[0] = crate.position();
                    bodyX[0] = raw[0].position(new Vector3d()).x;
                    carrying[0] = true;
                });
        for (int step = 1; step <= 10; step++) {
            int at = step;
            sequence = sequence.thenExecute(() -> crate.setPos(start[0].x + 0.1 * at, start[0].y, start[0].z))
                    .thenIdle(1);
        }
        sequence.thenIdle(5)
                .thenExecute(() -> {
                    carrying[0] = false;
                    double moved = raw[0].position(new Vector3d()).x - bodyX[0];
                    assertTrue(helper, "carried along: " + moved, moved > 0.5);
                    assertTrue(
                            helper,
                            "awake while carried, having been asleep: " + awakeWhileCarried,
                            awakeWhileCarried.contains(true));
                    assertEq(helper, "not simulating, no wake told", List.of(), told[0].woke);
                    assertEq(helper, "nor a sleep", List.of(), told[0].slept);
                    rigidBody(crate).setSimulatePhysics(true);
                    assertTrue(
                            helper,
                            "simulating again it counts, woken by the switch",
                            PhysicsWake.counts(raw[0]) && raw[0].isAwake());
                })
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 1))
                .thenExecute(() -> {
                    assertEq(helper, "starting to count again was no wake", List.of(), told[0].woke);
                    told[0].close();
                })
                .thenSucceed();
    }

    /**
     * Told it woke after the tick's steps have put its entity where its body went: a listener reading where the entity
     * is reads this tick's place, the body's, not the place it rested at.
     */
    @GameTest(template = "empty", batch = BATCH + "_where", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aListenerToldItWokeReadsWhereTheEntityIsThisTick(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Vec3[] rested = new Vec3[1];
        Vec3[] entityAt = new Vec3[1];
        Vector3d[] bodyAt = new Vector3d[1];
        Subscription[] listening = new Subscription[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    assertMade(helper, crate);
                    assertTrue(helper, "at rest, asleep", asleep(crate));
                })
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    rested[0] = crate.position();
                    listening[0] = PhysicsWake.ON_COMPONENT_WAKE.listen(body, Map.of(), change -> {
                        entityAt[0] = crate.position();
                        bodyAt[0] = body.currentBody().position(new Vector3d());
                    });
                })
                // its first look, which tells nothing
                .thenIdle(2)
                .thenExecute(() -> push(rigidBody(crate)))
                .thenWaitUntil(() -> assertTrue(helper, "told it woke", entityAt[0] != null))
                .thenExecute(() -> {
                    listening[0].close();
                    assertTrue(
                            helper,
                            "its body moved up in the tick it woke: " + bodyAt[0].y + " from " + rested[0].y,
                            bodyAt[0].y > rested[0].y + 1e-3);
                    assertEq(helper, "the entity read where the body went, x", bodyAt[0].x, entityAt[0].x, 1e-9);
                    assertEq(helper, "y", bodyAt[0].y, entityAt[0].y, 1e-9);
                    assertEq(helper, "z", bodyAt[0].z, entityAt[0].z, 1e-9);
                })
                .thenSucceed();
    }

    /**
     * A listener switching the rigid body off as it hears it woke: told that once, the body let go and nothing more
     * told while it is off. Switched on again, it is made afresh and looked at from there without a word, and its
     * coming to rest is told.
     */
    @GameTest(template = "empty", batch = BATCH + "_switched_off", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aListenerSwitchingTheBodyOffAsItWakesIsToldNothingMore(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity crate = droppedCrate(helper);
        Told[] told = new Told[1];
        Subscription[] switching = new Subscription[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertMade(helper, crate))
                .thenExecute(() -> told[0] = Told.on(rigidBody(crate)))
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 1))
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    switching[0] =
                            PhysicsWake.ON_COMPONENT_WAKE.listen(body, Map.of(), change -> body.setEnabled(false));
                    push(body);
                })
                .thenWaitUntil(() -> assertEq(helper, "told it woke", 1, told[0].woke.size()))
                .thenExecute(() -> {
                    RigidBodyComponent body = rigidBody(crate);
                    assertTrue(
                            helper,
                            "switched off by the listener, its body let go",
                            !body.isEnabled() && body.currentBody() == null);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "nothing more told while off", 1, told[0].woke.size());
                    assertEq(helper, "nor a sleep", 1, told[0].slept.size());
                    switching[0].close();
                    rigidBody(crate).setEnabled(true);
                })
                .thenWaitUntil(() -> assertRestsTold(helper, crate, told[0], 2))
                .thenExecute(() -> {
                    assertEq(helper, "made again, which was no wake", 1, told[0].woke.size());
                    told[0].close();
                })
                .thenSucceed();
    }

    /** The block humanoid: a bone object per joint, its mesh skinned to them, a pose source with its bodies. */
    private static ESObject humanoid(PhysicsTestModels.Model model) {
        ESObject root = new ESObject("Humanoid");
        Skeleton rig = model.skeleton();
        LocalPose bind = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(bind);
        ESObject[] bones = new ESObject[rig.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObject(rig.joint(i).name());
            bones[i].transform().localPosition(bind.getTranslation(i, new Vector3f()));
            int parent = rig.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bones[i]);
        }
        ESObject drawn = new ESObject("drawn");
        root.addChild(drawn);
        SkinnedMeshRendererComponent mesh = drawn.addComponent(new SkinnedMeshRendererComponent());
        mesh.setMeshName(HUMANOID);
        mesh.setRootBone(bones[0]);
        mesh.setBones(bones);
        AnimationComponent source = new AnimationComponent();
        source.setClip(AssetRef.of(STILL));
        source.setSkeleton(AssetRef.of(HUMANOID));
        source.setPhysicsAssetRef(AssetRef.of(HUMANOID));
        source.setRootBone(bones[0]);
        source.setBones(bones);
        root.addComponent(source);
        return root;
    }

    /** The block humanoid standing on a floor, posed, its bodies yet to be made: its pose source. */
    private static AnimationComponent standingHumanoid(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(model);
        for (PhysicsBody body : asset.bodies) {
            // UE's damping (0.01, 0): an arm fallen to swing in its shoulder swung past the 600 ticks now and then,
            // the rest of the body long still; these tests are about the telling, not how long a ragdoll takes to rest
            body.angularDamping = 1f;
        }
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.CLIP,
                        ref -> STILL.equals(ref) ? ESGameTestHelpers.constX(STILL, "root", 0f, 1f, true) : null))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> HUMANOID.equals(ref) ? model.skeleton() : null))
                .source(AssetSource.of(ESAssetKinds.PHYSICS_ASSET, ref -> HUMANOID.equals(ref) ? asset : null))
                .source(AssetSource.of(ESAssetKinds.MESH, ref -> HUMANOID.equals(ref) ? model.mesh() : null))
                .build();
        StudioEntity holder = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        MoverPrefabs.giveBody(holder, ESMountFlags.CONTROL_ONLY, library, () -> humanoid(model));
        AnimationComponent source =
                ESEntityRuntime.instance(holder, MoverPrefabs.MOUNT).root().getComponent(AnimationComponent.class);
        // a server poses nothing of its own (doc 56 §20): given a pose as a script's Play gives it
        source.play();
        return source;
    }

    /** The bones whose bodies simulate, live. */
    private static Set<String> simulatingBones(AnimationComponent source) {
        Set<String> bones = new HashSet<>();
        PhysicsAssetInstance running = source.physicsInLevel().instance();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isLive(i) && running.isSimulating(i)) {
                bones.add(running.bodySource(i).bone);
            }
        }
        return bones;
    }

    /**
     * A ragdoll is told bone by bone, of its pose source: simulating, each bone's body comes to rest and is told asleep,
     * every change of it told (a bone knocked awake by another and asleep again is told both); the head pushed is told
     * awake by name. Woken on purpose by its own function, nothing is told.
     */
    @GameTest(template = "empty", batch = BATCH + "_ragdoll", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aRagdollIsToldBoneByBone(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        AnimationComponent source = standingHumanoid(helper);
        Told[] told = new Told[1];
        Set<String> bones = new HashSet<>();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PoseSourcePhysics physics = source.physicsInLevel();
                    assertTrue(helper, "the bodies are made", physics != null && physics.bodyOfBone("head") != null);
                })
                .thenExecute(() -> {
                    told[0] = Told.on(source);
                    source.setSimulatePhysics(true);
                    bones.addAll(simulatingBones(source));
                    assertTrue(
                            helper,
                            "its bones simulate, the head among them: " + bones,
                            bones.size() > 1 && bones.contains("head"));
                    assertTrue(helper, "awake", source.isAnyRigidBodyAwake());
                })
                .thenWaitUntil(() -> {
                    assertTrue(helper, "come to rest, asleep: " + awakeBones(source), !source.isAnyRigidBodyAwake());
                    assertTrue(
                            helper,
                            "every bone told asleep: " + Told.bones(told[0].slept),
                            new HashSet<>(Told.bones(told[0].slept)).containsAll(bones));
                })
                .thenExecute(() -> {
                    List<PhysicsWake.Change> all = new ArrayList<>(told[0].slept);
                    all.addAll(told[0].woke);
                    assertTrue(helper, "told of its pose source", all.stream().allMatch(c -> c.component() == source));
                    assertTrue(
                            helper,
                            "and only of its simulating bones: " + Told.bones(all),
                            bones.containsAll(Told.bones(all)));
                    for (String bone : bones) {
                        assertEq(
                                helper,
                                bone + " ended asleep, each change told once",
                                Told.count(told[0].woke, bone) + 1,
                                Told.count(told[0].slept, bone));
                    }
                    told[0].woke.clear();
                    told[0].slept.clear();
                    source.addImpulse(new Vector3f(0f, 3f, 0f), "head", true);
                    assertTrue(helper, "pushed, it woke", source.isAnyRigidBodyAwake());
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "the head told awake: " + Told.bones(told[0].woke),
                        Told.bones(told[0].woke).contains("head")))
                .thenWaitUntil(() -> {
                    assertTrue(helper, "at rest again, asleep", !source.isAnyRigidBodyAwake());
                    assertTrue(
                            helper,
                            "the head told asleep",
                            Told.bones(told[0].slept).contains("head"));
                })
                .thenExecute(() -> {
                    told[0].woke.clear();
                    source.wakeAllRigidBodies();
                    assertTrue(helper, "woken on purpose", source.isAnyRigidBodyAwake());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    assertEq(helper, "which is not told", List.of(), told[0].woke);
                    told[0].close();
                })
                .thenSucceed();
    }

    /**
     * At rest, the head pushed wakes the whole ragdoll at once; a listener switching the pose source off as it hears
     * the first bone woke: the bones after it are not told, every listener having heard that one alone, and nothing is
     * told after.
     */
    @GameTest(template = "empty", batch = BATCH + "_ragdoll_off", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aListenerSwitchingTheRagdollOffAsItWakesStopsTheTelling(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        AnimationComponent source = standingHumanoid(helper);
        Told[] told = new Told[1];
        int[] awakeAsTold = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PoseSourcePhysics physics = source.physicsInLevel();
                    assertTrue(helper, "the bodies are made", physics != null && physics.bodyOfBone("head") != null);
                })
                .thenExecute(() -> {
                    told[0] = Told.on(source);
                    source.setSimulatePhysics(true);
                    Set<String> bones = simulatingBones(source);
                    assertTrue(
                            helper,
                            "its bones simulate, the head among them: " + bones,
                            bones.size() > 1 && bones.contains("head"));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "come to rest, asleep: " + awakeBones(source), !source.isAnyRigidBodyAwake()))
                .thenExecute(() -> {
                    told[0].woke.clear();
                    told[0].slept.clear();
                    PhysicsWake.ON_COMPONENT_WAKE.listen(source, Map.of(), change -> {
                        awakeAsTold[0] = simulatingAwake(source);
                        source.setEnabled(false);
                    });
                    source.addImpulse(new Vector3f(0f, 3f, 0f), "head", true);
                })
                .thenWaitUntil(() -> assertTrue(helper, "told a bone woke", !told[0].woke.isEmpty()))
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(
                            helper, "the push woke more than one bone at once: " + awakeAsTold[0], awakeAsTold[0] > 1);
                    assertEq(helper, "switched off at the first, told no other", 1, told[0].woke.size());
                    assertEq(helper, "nor a sleep", List.of(), told[0].slept);
                    assertTrue(helper, "and it is off", !source.isEnabled());
                    told[0].close();
                })
                .thenSucceed();
    }

    /** How many of its simulating bones are awake. */
    private static int simulatingAwake(AnimationComponent source) {
        PhysicsAssetInstance running = source.physicsInLevel().instance();
        int awake = 0;
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isLive(i) && running.isSimulating(i) && running.body(i).isAwake()) {
                awake++;
            }
        }
        return awake;
    }
}

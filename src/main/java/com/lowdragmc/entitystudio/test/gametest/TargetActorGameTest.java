package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.GroundTraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask.ConfirmationType;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * <b>Target actors and the wait on them</b> — doc 41 §17.10 H, Unreal's {@code UAbilityTask_WaitTargetData} and its
 * {@code AGameplayAbilityTargetActor}s, driven through the Java API.
 *
 * <p>Two bodies, as {@code AbilityConfirmGameTest}: one a player drives, whose server copy waits for what the
 * player's client sends (handed to the handler it would reach), and a pig nobody steers, whose own copy is the
 * one that aims. The round trip — the player's client aiming, the reticle, the server hurting who was in the
 * circle — is {@code es_mp_ground_aoe}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TargetActorGameTest {

    private static final String MOCK_PLAYER = "esMockPlayer";
    private static final String NET = "ability_net";
    private static final String AIMER = "estest:target_aimer";
    private static final String TASK_NAME = "aim";

    // the test's own classes, each a Blueprint subclass of a shipped one as far as the wait can tell
    private static final ResourceLocation GATE = ResourceLocation.fromNamespaceAndPath("estest", "gate_target_actor");
    private static final ResourceLocation REFUSER = ResourceLocation.fromNamespaceAndPath("estest", "refuser_target_actor");
    private static final ResourceLocation PROBE = ResourceLocation.fromNamespaceAndPath("estest", "probe_target_actor");
    /** A ground trace that does its work on the server — a class default, as Unreal's flag is. */
    private static final ResourceLocation SERVER_GROUND_TRACE =
            ResourceLocation.fromNamespaceAndPath("estest", "server_ground_trace");
    /** A radius whose class says three blocks. */
    private static final ResourceLocation RADIUS_THREE = ResourceLocation.fromNamespaceAndPath("estest", "radius_three");

    // what the next wait is made of, set by each test before it asks
    private static ResourceLocation targetClass = TargetActorClasses.GROUND_TRACE;
    private static Map<String, Object> values = Map.of();
    @Nullable
    private static GameplayAbilityTargetActor given;
    private static ConfirmationType confirmation = ConfirmationType.INSTANT;
    @Nullable
    private static WaitTargetDataTask task;
    private static final List<TargetDataHandle> VALID = new ArrayList<>();
    private static final List<TargetDataHandle> CANCELLED = new ArrayList<>();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();

    private TargetActorGameTest() {
    }

    /** Waits for target data when told to — with the actor and the confirmation the test set. */
    private static final class Aimer implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
        }

        @Override
        public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
            PrefabClass<GameplayAbilityTargetActor> spawned = new PrefabClass<>(targetClass, values);
            task = given != null
                    ? WaitTargetDataTask.waitTargetDataUsingActor(run, TASK_NAME, confirmation, given)
                    : WaitTargetDataTask.waitTargetData(run, TASK_NAME, confirmation, spawned);
            task.validData.add(answer -> VALID.add(answer.data()));
            task.cancelled.add(answer -> CANCELLED.add(answer.data()));
            run.beginTask(task);
            return true;
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }
    }

    /** Confirmable only while {@link #allowed} — what a ground trace aimed nowhere good is, without the ground. */
    private static final class Gate extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_gate_target_actor";
        boolean allowed;

        Gate() {
            shouldProduceTargetDataOnServer = true;
        }

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public boolean isConfirmTargetingAllowed() {
            return allowed;
        }
    }

    /** Refuses whatever a client sends — Unreal's {@code OnReplicatedTargetDataReceived} returning false. */
    private static final class Refuser extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_refuser_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public boolean onReplicatedTargetDataReceived(TargetDataHandle data) {
            return false;
        }
    }

    private static void register() {
        GameplayAbilities.resetForTests();
        targetClass = TargetActorClasses.GROUND_TRACE;
        values = Map.of();
        given = null;
        confirmation = ConfirmationType.INSTANT;
        task = null;
        VALID.clear();
        CANCELLED.clear();
        CANCELLED_ENDS.set(0);
        GameplayAbilities.define(AIMER, Aimer::new);
        // ⚠️ Registered types: a built-in prefab is copied through its components' saved form, and a type nothing
        // registered does not survive the copy. Registering an id twice keeps the first, so every test may ask.
        ESComponents.register(Gate.TYPE, Gate::new);
        ESComponents.register(Refuser.TYPE, Refuser::new);
        ESComponents.register(Probe.TYPE, Probe::new);
        BuiltInPrefabs.register(GATE, () -> classOf(new Gate()));
        BuiltInPrefabs.register(REFUSER, () -> classOf(new Refuser()));
        BuiltInPrefabs.register(PROBE, () -> {
            Probe probe = new Probe();
            probe.setShouldProduceTargetDataOnServer(true);
            return classOf(probe);
        });
        BuiltInPrefabs.register(SERVER_GROUND_TRACE, () -> {
            GroundTraceTargetActor actor = new GroundTraceTargetActor();
            actor.setShouldProduceTargetDataOnServer(true);
            return classOf(actor);
        });
        BuiltInPrefabs.register(RADIUS_THREE, () -> {
            RadiusTargetActor actor = new RadiusTargetActor();
            actor.setRadius(3f);
            return classOf(actor);
        });
    }

    private static ESObject classOf(GameplayAbilityTargetActor actor) {
        ESObject root = new ESObject("Target Actor");
        root.addComponent(actor);
        return root;
    }

    /** How many prefabs stand in the test's level by themselves — the leak reading, compared within one tick. */
    private static int placed(GameTestHelper helper) {
        return LocalPrefabs.in(helper.getLevel()).size();
    }

    private record Fixture(Entity body, AbilitySystemComponent system, @Nullable ServerPlayer driver) {

        int handle() {
            var spec = system.abilityNamed(AIMER);
            return spec == null ? -1 : spec.handle();
        }

        AbilityActivation run() {
            return system.activation(handle());
        }

        boolean running() {
            var spec = system.abilityNamed(AIMER);
            return spec != null && spec.isActive();
        }
    }

    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity) {
        var instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("aim_body");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(AIMER));
            root.addComponent(system);
            return root;
        });
        return instance == null ? null : instance.root().getComponent(AbilitySystemComponent.class);
    }

    /** A pig nobody steers: its server copy is its own, and aims. */
    private static Fixture mob(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        AbilitySystemComponent system = mountSystem(pig);
        assertTrue(helper, "the tree built", system != null);
        return new Fixture(pig, system, null);
    }

    /** A body a player drives: the server's copy waits for what the player's client sends. */
    private static Fixture driven(GameTestHelper helper) {
        buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2));
        AbilitySystemComponent system = mountSystem(boat);
        assertTrue(helper, "the tree built", system != null);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
        return new Fixture(boat, system, driver);
    }

    private static void cleanUp(GameTestHelper helper, Fixture f, Entity... others) {
        if (f.driver() != null) {
            f.driver().stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(f.driver());
        }
        f.body().discard();
        for (Entity other : others) {
            other.discard();
        }
    }

    private static PredictionKey clientKey(int key) {
        return new PredictionKey(key, 0, false);
    }

    private static Sheep sheep(GameTestHelper helper, BlockPos at) {
        return helper.spawnWithNoFreeWill(EntityType.SHEEP, at);
    }

    /** The shipped radius, given {@code radius} around {@code body} and keeping sheep only. */
    private static void sheepAround(Entity body, float radius) {
        targetClass = TargetActorClasses.RADIUS;
        values = Map.of("radius", radius, "startLocation", TargetingLocation.of(body),
                "filter", new TargetDataFilter(null, TargetDataFilter.Self.ANY, null, Sheep.class, false));
    }

    // ---- the server's copy of a player's run ----------------------------------------------------

    /**
     * ⭐ <b>The server puts nothing up for a player's aim and waits for it</b> — Unreal's
     * {@code ShouldSpawnTargetActor} (not locally controlled, not produced on the server) and
     * {@code RegisterTargetDataCallbacks}: what the player's copy sends is the answer, under the key it came
     * with, and the wait ends itself and leaves the run's list.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void theServerPutsNothingUpAndWaitsForThePlayersAim(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            confirmation = ConfirmationType.USER_CONFIRMED;
            PredictionKey key = clientKey(2_100);
            f.system().serverTryActivateAbility(f.handle(), false, key, null);
            int live = placed(helper);
            f.run().callCustomScriptEvent("aim", null);
            assertTrue(helper, "nothing is put up on the server", f.system().spawnedTargetActors().isEmpty()
                    && placed(helper) == live && task.targetActor() == null);
            assertTrue(helper, "it waits on the player", task.isWaitingOnRemotePlayerData());

            TargetDataHandle data = TargetDataHandle.fromActors(List.of(f.body()), false);
            f.system().serverSetReplicatedTargetData(f.handle(), key, data, GameplayTag.NONE, clientKey(2_101));
            assertEq(helper, "what the player sent is the answer", List.of(data), VALID);
            assertTrue(helper, "not a cancel", CANCELLED.isEmpty());
            assertTrue(helper, "the aim's own key was acknowledged", f.system().isAcknowledged(2_101));
            assertTrue(helper, "and used up", !f.system().replicatedData(f.handle(), key).targetConfirmed());
            assertTrue(helper, "⭐ the wait ended itself and left the run's list", !f.run().hasTask(task)
                    && !task.isWaitingOnRemotePlayerData());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>An aim that came before the server's run reached the wait is its answer at once</b> — Unreal's
     * {@code CallReplicatedTargetDataDelegatesIfSet} in {@code RegisterTargetDataCallbacks}.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void anAimThatCameFirstIsAnsweredWhenTheWaitStarts(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            confirmation = ConfirmationType.USER_CONFIRMED;
            PredictionKey key = clientKey(2_200);
            f.system().serverTryActivateAbility(f.handle(), false, key, null);
            TargetDataHandle data = TargetDataHandle.fromActors(List.of(f.body()), false);
            f.system().serverSetReplicatedTargetData(f.handle(), key, data, GameplayTag.NONE, clientKey(2_201));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "the wait heard it at once", List.of(data), VALID);
            assertTrue(helper, "and waits on nobody", !task.isWaitingOnRemotePlayerData() && !f.run().hasTask(task));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>The player's cancel is a cancel here, and their run ending cancels the wait</b> — Unreal's
     * {@code OnTargetDataReplicatedCancelledCallback}, and {@code SetRemoteInstanceHasEnded} with a wait on the
     * player's data: nothing is coming.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void thePlayersCancelIsACancelAndTheirRunEndingCancelsTheWait(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            confirmation = ConfirmationType.USER_CONFIRMED;
            f.system().serverTryActivateAbility(f.handle(), false, clientKey(2_300), null);
            f.run().callCustomScriptEvent("aim", null);
            f.system().serverSetReplicatedTargetDataCancelled(f.handle(), clientKey(2_300), clientKey(2_301));
            assertEq(helper, "a cancel", 1, CANCELLED.size());
            assertTrue(helper, "handing back nothing", CANCELLED.get(0).isEmpty() && VALID.isEmpty());
            assertTrue(helper, "and the wait is over", !f.run().hasTask(task));
            f.system().endAbility(f.handle(), false);

            f.system().serverTryActivateAbility(f.handle(), false, clientKey(2_310), null);
            f.run().callCustomScriptEvent("aim", null);
            f.system().serverEndAbility(f.handle(), clientKey(2_310), PredictionKey.NONE);
            assertTrue(helper, "the player's run ended, so the server's stopped", !f.running());
            assertEq(helper, "cancelled, as Unreal's SetRemoteInstanceHasEnded does", 1, CANCELLED_ENDS.get());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A radius is put up on the server and answers the player's confirm</b> — Unreal's
     * {@code ShouldProduceTargetDataOnServer}: the player's copy only confirms, the server's searches, at the
     * moment the confirm arrives. Who was inside the circle is the answer; who was outside is not.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void aRadiusIsPutUpOnTheServerAndAnswersThePlayersConfirm(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        Sheep inside = sheep(helper, new BlockPos(3, 2, 2));
        Sheep outside = sheep(helper, new BlockPos(7, 2, 6));
        try {
            sheepAround(f.body(), 3f);
            confirmation = ConfirmationType.USER_CONFIRMED;
            PredictionKey key = clientKey(2_400);
            f.system().serverTryActivateAbility(f.handle(), false, key, null);
            int live = placed(helper);
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "put up on the server", 1, f.system().spawnedTargetActors().size());
            assertEq(helper, "standing in the level", live + 1, placed(helper));
            assertTrue(helper, "listening for the player's confirm, not this machine's buttons",
                    !f.system().isGenericConfirmBound());
            assertTrue(helper, "nothing yet", VALID.isEmpty());

            f.system().serverSetReplicatedEvent(GenericReplicatedEvent.GENERIC_CONFIRM, f.handle(), key,
                    clientKey(2_401));
            assertEq(helper, "the player's confirm is answered", 1, VALID.size());
            List<Entity> found = VALID.get(0).allActors();
            assertTrue(helper, "⭐ who was inside: " + found, found.contains(inside));
            assertTrue(helper, "⭐ and not who was outside", !found.contains(outside));
            assertTrue(helper, "and only what the filter keeps — not the player riding inside it: " + found,
                    found.stream().allMatch(Sheep.class::isInstance));
            assertTrue(helper, "and it went away", f.system().spawnedTargetActors().isEmpty()
                    && placed(helper) == live);
        } finally {
            cleanUp(helper, f, inside, outside);
        }
        helper.succeed();
    }

    /**
     * <b>An actor made beforehand can turn an aim into a cancel</b> — Unreal's {@code WaitTargetDataUsingActor}
     * hands the actor to {@code RegisterTargetDataCallbacks} before it knows it will not stay up, so an aim
     * already here is offered to it ({@code OnReplicatedTargetDataReceived}); refused, it is a cancel. And the
     * actor is taken down, the server having no use for it.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void anActorMadeBeforehandCanTurnAnAimIntoACancel(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            // spawned beforehand, as Unreal's Spawn Actor from Class would
            PrefabInstance spawned = LocalPrefabs.spawn(helper.getLevel(), REFUSER, f.body().position(),
                    new Quaternionf(), null);
            Refuser refuser = spawned.root().getComponent(Refuser.class);
            given = refuser;
            confirmation = ConfirmationType.USER_CONFIRMED;
            PredictionKey key = clientKey(2_500);
            f.system().serverTryActivateAbility(f.handle(), false, key, null);
            TargetDataHandle data = TargetDataHandle.fromActors(List.of(f.body()), false);
            f.system().serverSetReplicatedTargetData(f.handle(), key, data, GameplayTag.NONE, clientKey(2_501));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "the refused aim is a cancel", List.of(data), CANCELLED);
            assertTrue(helper, "not an answer", VALID.isEmpty());
            assertTrue(helper, "and the actor was taken down", refuser.isDestroyed()
                    && f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    // ---- a body nobody steers, aiming on the server ---------------------------------------------

    /**
     * <b>An instant radius answers at once, and counts its caster</b> — Unreal's default: a radius searches for
     * every pawn, and the one casting is one; a filter leaves it out.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anInstantRadiusAnswersAtOnceAndCountsItsCaster(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        Sheep inside = sheep(helper, new BlockPos(2, 2, 2));
        Sheep outside = sheep(helper, new BlockPos(7, 2, 6));
        try {
            targetClass = TargetActorClasses.RADIUS;
            values = Map.of("radius", 3f, "startLocation", TargetingLocation.of(f.body()));
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "answered at once", 1, VALID.size());
            List<Entity> found = VALID.get(0).allActors();
            assertTrue(helper, "the sheep inside: " + found, found.contains(inside) && !found.contains(outside));
            assertTrue(helper, "⚠️ and the caster, as Unreal's", found.contains(f.body()));
            assertTrue(helper, "and nothing is left up", f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f, inside, outside);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>An instant ground trace confirms</b>: it traces before it is asked whether it may (§17.10.4 #1 —
     * Unreal's is asked before its first tick and never may), aims along the body's own look with no player to
     * aim for it (#4 — Unreal's crashes), and hands back the spot on the ground the look meets.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anInstantGroundTraceConfirmsWhereTheLookMeetsTheGround(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            Entity pig = f.body();
            look(pig, 0f, 45f);
            Vec3 eye = pig.getEyePosition();
            targetClass = SERVER_GROUND_TRACE;
            values = Map.of("startLocation", TargetingLocation.literal(eye), "maxRange", 20f);
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "⭐ confirmed at once", 1, VALID.size());
            HitResult hit = VALID.get(0).hitResult(0);
            assertTrue(helper, "as a hit", hit != null);
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
            // looking 45° down along +z from the eyes: the ground is as far ahead as the eyes are high
            double ahead = eye.y - floor;
            assertTrue(helper, "on the ground: " + hit.location(), Math.abs(hit.location().y - floor) < 0.05);
            assertTrue(helper, "where the look meets it: " + hit.location() + " from " + eye,
                    Math.abs(hit.location().z - (eye.z + ahead)) < 0.1 && Math.abs(hit.location().x - eye.x) < 0.1);
            assertTrue(helper, "measured from where the aim starts", hit.traceStart().distanceTo(eye) < 1e-6);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A ground trace with a size finds a spot it fits</b>: Unreal's {@code AdjustCollisionResultForShape},
     * stepping back from where the aim landed towards the caster until the shape stands on something — and refused
     * when the aim is closer than the shape is wide ("Bad case!"), which the reticle is told.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aGroundTraceWithASizeFindsASpotItFits(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            Entity pig = f.body();
            look(pig, 0f, 45f);
            Vec3 eye = pig.getEyePosition();
            targetClass = SERVER_GROUND_TRACE;
            values = Map.of("startLocation", TargetingLocation.literal(eye), "maxRange", 20f,
                    "collisionRadius", 0.25f);
            confirmation = ConfirmationType.CUSTOM;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            GroundTraceTargetActor actor = (GroundTraceTargetActor) task.targetActor();
            actor.tick(0.05f);
            assertTrue(helper, "⭐ a spot fits: " + actor.position(), actor.lastTraceWasGood()
                    && actor.isConfirmTargetingAllowed());
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
            Vec3 at = actor.position();
            assertTrue(helper, "on the ground: " + at, Math.abs(at.y - floor) < 0.05);
            double ahead = eye.y - floor;
            assertTrue(helper, "between the caster and where the aim landed: " + at,
                    at.z > pig.getZ() + 0.25 - 1e-3 && at.z < eye.z + ahead + 1e-3);

            look(pig, 0f, 85f);   // at its own feet: nearer than the shape is wide
            actor.tick(0.05f);
            assertTrue(helper, "too near to fit is refused", !actor.lastTraceWasGood()
                    && !actor.isConfirmTargetingAllowed());
            // Unreal's ExternalConfirm hands back what the actor has without asking whether it may
            f.run().confirmTaskByInstanceName(TASK_NAME, false);
            HitResult refused = VALID.get(VALID.size() - 1).hitResult(0);
            assertTrue(helper, "⚠️ set down, not left floating by the shape's height (§17.10.4 #2): "
                    + refused.location(), Math.abs(refused.location().y - floor) < 0.05);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>Aimed at the horizon, a ground trace with a size says at once there is no spot</b> — nothing is below where
     * the aim ended. Unreal searches back from there in 20–50 cm steps; from the default range of ten thousand
     * blocks that held the server thread for minutes (a test of this file did, once).
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aGroundTraceAimedAtTheHorizonHasNoSpotAndSaysSoAtOnce(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            look(f.body(), 0f, -5f);   // a little above level, over the flat world
            targetClass = SERVER_GROUND_TRACE;
            values = Map.of("startLocation", TargetingLocation.literal(f.body().getEyePosition()),
                    "collisionRadius", 0.25f);
            confirmation = ConfirmationType.CUSTOM;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            GroundTraceTargetActor actor = (GroundTraceTargetActor) task.targetActor();
            long started = System.nanoTime();
            actor.tick(0.05f);
            long millis = (System.nanoTime() - started) / 1_000_000L;
            assertTrue(helper, "no spot", !actor.lastTraceWasGood());
            assertTrue(helper, "⭐ and said at once: " + millis + " ms", millis < 2_000L);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** A ground trace whose search for a spot the test asks directly. */
    private static final class Probe extends GroundTraceTargetActor {
        static final String TYPE = "estest_probe_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Nullable
        HitResult spotBetween(net.minecraft.world.level.Level level, Vec3 from, Vec3 to, Entity source) {
            return adjustCollisionResultForShape(level, from, to, source);
        }
    }

    /**
     * <b>A body is not somewhere to stand</b> — Unreal's {@code AdjustCollisionResultForShape} skips a spot whose
     * sweep lands on a pawn ("Off the map, or hit an actor"). Searched from high above, the shape's first tries come
     * down on a sheep's back; the spot it settles on is the ground short of the sheep.
     *
     * <p>⚠️ From above on purpose: from a caster's own height every try over a sheep starts inside it and is
     * skipped for that, which a spot-on-a-body rule taken away would not change — the first version of this test
     * passed both ways.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aGroundTraceDoesNotStandOnABody(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        Sheep inTheWay = sheep(helper, new BlockPos(1, 2, 4));
        try {
            // it ticks with the level while the test runs: aimed at the floor, not the horizon
            targetClass = PROBE;
            values = Map.of("collisionRadius", 0.25f, "maxRange", 10f);
            look(f.body(), 0f, 45f);
            confirmation = ConfirmationType.CUSTOM;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            Probe probe = (Probe) task.targetActor();
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
            Vec3 sheepAt = inTheWay.position();
            // three blocks up, from well short of the sheep to just past its middle
            Vec3 from = new Vec3(sheepAt.x, floor + 3.0, sheepAt.z - 2.5);
            Vec3 to = new Vec3(sheepAt.x, floor + 3.0, sheepAt.z + 0.3);
            HitResult spot = probe.spotBetween(helper.getLevel(), from, to, f.body());
            assertTrue(helper, "a spot is found", spot != null);
            assertTrue(helper, "⭐ on the ground, not on the sheep's back: " + spot.location() + " on " + spot.entity(),
                    spot.entity() == null && Math.abs(spot.location().y - (floor + 0.25)) < 0.05);
            assertTrue(helper, "short of the sheep: " + spot.location() + " against " + sheepAt,
                    spot.location().z < sheepAt.z - 0.45 - 0.25 + 1e-3);
        } finally {
            cleanUp(helper, f, inTheWay);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A refused confirm leaves the actor listening</b> (§17.10.4 #3): Unreal's player confirm is emptied
     * before anybody hears it, so a confirm its actor refused was the last one it ever heard; ours binds again.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aRefusedConfirmLeavesTheActorListening(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = GATE;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            Gate gate = (Gate) task.targetActor();
            assertTrue(helper, "it listens for the confirm", f.system().isGenericConfirmBound());
            f.system().inputConfirm();
            assertTrue(helper, "refused: nothing handed back", VALID.isEmpty() && !gate.isDestroyed());
            assertTrue(helper, "⭐ and still listening", f.system().isGenericConfirmBound());
            gate.allowed = true;
            f.system().inputConfirm();
            assertEq(helper, "the next confirm goes through", 1, VALID.size());
            assertTrue(helper, "and it went away with nothing left bound", gate.isDestroyed()
                    && !f.system().isGenericConfirmBound() && !f.system().isGenericCancelBound());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>Custom Multi hands back every confirm and ends only on a cancel</b> — Unreal's {@code ExternalConfirm(false)};
     * a wait that ends itself leaves the run's list (Unreal's {@code EndTask}), so its node may start it again.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void customMultiAnswersEveryConfirmAndEndsOnACancel(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            sheepAround(f.body(), 3f);
            confirmation = ConfirmationType.CUSTOM_MULTI;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            f.run().confirmTaskByInstanceName(TASK_NAME, false);
            f.run().confirmTaskByInstanceName(TASK_NAME, false);
            assertEq(helper, "two confirms, two answers", 2, VALID.size());
            assertTrue(helper, "still waiting", f.run().hasTask(task) && !task.targetActor().isDestroyed());
            f.run().cancelTaskByInstanceName(TASK_NAME);
            assertEq(helper, "a cancel by name waits for the next tick, as Unreal's", 0, CANCELLED.size());
            f.run().timers().tick(0.05f);
            assertEq(helper, "the cancel", 1, CANCELLED.size());
            assertTrue(helper, "⭐ ended, and off the run's list", !f.run().hasTask(task)
                    && task.targetActor().isDestroyed());

            // and the same for a wait that ends itself on its answer
            WaitConfirmCancelTask confirming = WaitConfirmCancelTask.waitConfirmCancel(f.run());
            f.run().beginTask(confirming);
            f.system().inputConfirm();
            assertTrue(helper, "⭐ a confirm wait that answered is off the run's list too",
                    !f.run().hasTask(confirming));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** <b>Target Confirm and Target Cancel</b> — Unreal's {@code TargetConfirm} / {@code TargetCancel} on every actor up. */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void targetConfirmAndTargetCancelReachEveryActorUp(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        Sheep inside = sheep(helper, new BlockPos(2, 2, 2));
        try {
            sheepAround(f.body(), 3f);
            confirmation = ConfirmationType.CUSTOM;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertTrue(helper, "not bound to the player's buttons", !f.system().isGenericConfirmBound());
            f.system().targetConfirm();
            assertEq(helper, "Target Confirm confirms it", 1, VALID.size());
            assertTrue(helper, "with who was inside", VALID.get(0).allActors().contains(inside));
            assertTrue(helper, "and it went away", f.system().spawnedTargetActors().isEmpty());

            f.run().callCustomScriptEvent("aim", null);
            f.system().targetCancel();
            assertEq(helper, "Target Cancel cancels it", 1, CANCELLED.size());
            assertTrue(helper, "and it went away", f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f, inside);
        }
        helper.succeed();
    }

    /** <b>The ability ending takes the actor down</b>, with the player's buttons it was listening to. */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void theAbilityEndingTakesTheActorDown(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            sheepAround(f.body(), 3f);
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            int live = placed(helper);
            f.run().callCustomScriptEvent("aim", null);
            assertTrue(helper, "up and listening", placed(helper) == live + 1 && f.system().isGenericConfirmBound());
            GameplayAbilityTargetActor actor = task.targetActor();
            f.system().endAbility(f.handle(), true);
            assertTrue(helper, "taken down", actor.isDestroyed() && placed(helper) == live
                    && f.system().spawnedTargetActors().isEmpty());
            assertTrue(helper, "and deaf", !f.system().isGenericConfirmBound() && !f.system().isGenericCancelBound());
            assertTrue(helper, "having handed back nothing", VALID.isEmpty() && CANCELLED.isEmpty());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    // ---- a class is a prefab ----------------------------------------------------------------------

    /**
     * ⭐⭐ <b>What the class holds is what a spawn given nothing uses, and what a spawn is given wins</b> — Unreal's
     * CDO and its {@code ExposeOnSpawn} pins: a radius whose class says three blocks takes the sheep beside it; the
     * same class spawned with half a block does not.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void theClassValueIsTheDefaultAndASpawnValueWins(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        Sheep beside = sheep(helper, new BlockPos(3, 2, 1));
        try {
            targetClass = RADIUS_THREE;
            values = Map.of("startLocation", TargetingLocation.of(f.body()));
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "answered", 1, VALID.size());
            assertTrue(helper, "⭐ three blocks, as the class says: " + VALID.get(0).allActors(),
                    VALID.get(0).allActors().contains(beside));
            f.system().endAbility(f.handle(), false);

            values = Map.of("startLocation", TargetingLocation.of(f.body()), "radius", 0.5f);
            assertTrue(helper, "it starts again", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "answered again", 2, VALID.size());
            assertTrue(helper, "⭐ half a block, as the spawn said: " + VALID.get(1).allActors(),
                    !VALID.get(1).allActors().contains(beside));
        } finally {
            cleanUp(helper, f, beside);
        }
        helper.succeed();
    }

    /**
     * ⭐ <b>A class's spawn parameters are its root's {@code ExposeOnSpawn} fields, with the class's values</b> —
     * Unreal's {@code CreatePinsForClass}: the base class's first, and nothing that is only a class default
     * ({@code ShouldProduceTargetDataOnServer} is {@code EditAnywhere} without it, as Unreal's is).
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aClassSpawnParametersAreItsExposedFields(GameTestHelper helper) {
        register();
        var parameters = SpawnParameters.of(RADIUS_THREE, ESAssets.server());
        List<String> names = parameters.stream().map(SpawnParameters.Parameter::name).toList();
        assertEq(helper, "the base's, then the radius's own",
                List.of("startLocation", "reticleClass", "reticleAoeScale", "filter", "debug", "radius"), names);
        assertEq(helper, "⭐ with the class's value on the pin", 3f,
                parameters.get(names.indexOf("radius")).classDefault());
        assertTrue(helper, "a class default is not a pin", !names.contains("shouldProduceTargetDataOnServer"));
        helper.succeed();
    }

    /** Turns a body to look {@code yaw} / {@code pitch} degrees, head and all. */
    private static void look(Entity body, float yaw, float pitch) {
        body.setYRot(yaw);
        body.setXRot(pitch);
        body.setYHeadRot(yaw);
        if (body instanceof net.minecraft.world.entity.LivingEntity living) {
            living.yHeadRotO = yaw;
            living.yBodyRot = yaw;
        }
        body.yRotO = yaw;
        body.xRotO = pitch;
    }
}

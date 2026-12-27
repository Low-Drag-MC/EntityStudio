package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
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
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.ability.target.RadiusTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.SingleLineTraceTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask.ConfirmationType;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Target actors and the wait on them — doc 41 §17.10 H, Unreal's {@code UAbilityTask_WaitTargetData} and its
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
    private static final ResourceLocation REFUSER =
            ResourceLocation.fromNamespaceAndPath("estest", "refuser_target_actor");
    private static final ResourceLocation AIM_CHECKER =
            ResourceLocation.fromNamespaceAndPath("estest", "aim_checker_target_actor");
    /** An actor whose end of play breaks, and a gate beside a component that breaks as it is switched off. */
    private static final ResourceLocation END_PLAY_BREAKS =
            ResourceLocation.fromNamespaceAndPath("estest", "end_play_breaks_target_actor");

    private static final ResourceLocation BREAKS_BESIDE =
            ResourceLocation.fromNamespaceAndPath("estest", "breaks_beside_target_actor");
    /** One whose making of the data breaks beside a component that breaks as it goes, and one whose tick breaks. */
    private static final ResourceLocation MAKES_NOTHING_BESIDE =
            ResourceLocation.fromNamespaceAndPath("estest", "makes_nothing_beside_target_actor");

    private static final ResourceLocation TICK_BREAKS =
            ResourceLocation.fromNamespaceAndPath("estest", "tick_breaks_target_actor");
    /** One whose making of the data ends in an Error beside a component that breaks as it goes; one whose check breaks. */
    private static final ResourceLocation ERRORS_BESIDE =
            ResourceLocation.fromNamespaceAndPath("estest", "errors_beside_target_actor");

    private static final ResourceLocation PRODUCES_BREAKS =
            ResourceLocation.fromNamespaceAndPath("estest", "produces_breaks_target_actor");
    /** One whose making of the data throws a checked one sneakily beside a component that breaks as it goes. */
    private static final ResourceLocation SNEAKS_BESIDE =
            ResourceLocation.fromNamespaceAndPath("estest", "sneaks_beside_target_actor");

    private static final ResourceLocation PROBE = ResourceLocation.fromNamespaceAndPath("estest", "probe_target_actor");
    /** A ground trace that does its work on the server — a class default, as Unreal's flag is. */
    private static final ResourceLocation SERVER_GROUND_TRACE =
            ResourceLocation.fromNamespaceAndPath("estest", "server_ground_trace");
    /** A line trace that does its work on the server. */
    private static final ResourceLocation SERVER_LINE_TRACE =
            ResourceLocation.fromNamespaceAndPath("estest", "server_line_trace");
    /** A radius whose class says three blocks. */
    private static final ResourceLocation RADIUS_THREE =
            ResourceLocation.fromNamespaceAndPath("estest", "radius_three");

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

    private TargetActorGameTest() {}

    /** Waits for target data when told to — with the actor and the confirmation the test set. */
    private static final class Aimer implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {}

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

    /**
     * Confirmable only while {@link #allowed} — what a ground trace aimed nowhere good is, without the ground; and while
     * {@link #breaks} gives something, the check throws it (a mod's check that breaks).
     */
    private static final class Gate extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_gate_target_actor";
        boolean allowed;

        @Nullable
        Supplier<? extends RuntimeException> breaks;

        Gate() {
            shouldProduceTargetDataOnServer = true;
        }

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public boolean isConfirmTargetingAllowed() {
            if (breaks != null) {
                throw breaks.get();
            }
            return allowed;
        }
    }

    /** Throws as it is offered what a client sends — a mod's check of the aim that breaks. */
    private static final class AimChecker extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_aim_checker_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public boolean onReplicatedTargetDataReceived(TargetDataHandle data) {
            throw new AimCheckBroke();
        }
    }

    private static final class AimCheckBroke extends IllegalStateException {
        AimCheckBroke() {
            super("a check of a player's aim that breaks");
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
        GameplayAbilities.register(AIMER, Aimer::new);
        // Registered types: a built-in prefab is copied through its components' saved form, and a type nothing
        // registered does not survive the copy. Registering an id twice keeps the first, so every test may ask.
        ESComponents.register(Gate.TYPE, Gate::new);
        ESComponents.register(Refuser.TYPE, Refuser::new);
        ESComponents.register(AimChecker.TYPE, AimChecker::new);
        ESComponents.register(Probe.TYPE, Probe::new);
        Prefabs.register(GATE, () -> classOf(new Gate()));
        Prefabs.register(REFUSER, () -> classOf(new Refuser()));
        Prefabs.register(AIM_CHECKER, () -> classOf(new AimChecker()));
        ESComponents.register(EndPlayBreaks.TYPE, EndPlayBreaks::new);
        ESComponents.register(BreaksAsItGoes.TYPE, BreaksAsItGoes::new);
        Prefabs.register(END_PLAY_BREAKS, () -> classOf(new EndPlayBreaks()));
        Prefabs.register(BREAKS_BESIDE, () -> {
            ESObject root = new ESObject("Target Actor");
            root.addComponent(new BreaksAsItGoes()); // walked before the actor as the tree goes
            root.addComponent(new Gate());
            return root;
        });
        ESComponents.register(MakesNothing.TYPE, MakesNothing::new);
        ESComponents.register(TickBreaks.TYPE, TickBreaks::new);
        Prefabs.register(MAKES_NOTHING_BESIDE, () -> {
            ESObject root = new ESObject("Target Actor");
            root.addComponent(new BreaksAsItGoes());
            root.addComponent(new MakesNothing());
            return root;
        });
        Prefabs.register(TICK_BREAKS, () -> classOf(new TickBreaks()));
        ESComponents.register(ErrorsAsItMakes.TYPE, ErrorsAsItMakes::new);
        ESComponents.register(ProducesBreaks.TYPE, ProducesBreaks::new);
        Prefabs.register(ERRORS_BESIDE, () -> {
            ESObject root = new ESObject("Target Actor");
            root.addComponent(new BreaksAsItGoes());
            root.addComponent(new ErrorsAsItMakes());
            return root;
        });
        Prefabs.register(PRODUCES_BREAKS, () -> classOf(new ProducesBreaks()));
        ESComponents.register(SneaksAsItMakes.TYPE, SneaksAsItMakes::new);
        Prefabs.register(SNEAKS_BESIDE, () -> {
            ESObject root = new ESObject("Target Actor");
            root.addComponent(new BreaksAsItGoes());
            root.addComponent(new SneaksAsItMakes());
            return root;
        });
        Prefabs.register(PROBE, () -> {
            Probe probe = new Probe();
            probe.setShouldProduceTargetDataOnServer(true);
            return classOf(probe);
        });
        Prefabs.register(SERVER_GROUND_TRACE, () -> {
            GroundTraceTargetActor actor = new GroundTraceTargetActor();
            actor.setShouldProduceTargetDataOnServer(true);
            return classOf(actor);
        });
        Prefabs.register(SERVER_LINE_TRACE, () -> {
            SingleLineTraceTargetActor actor = new SingleLineTraceTargetActor();
            actor.setShouldProduceTargetDataOnServer(true);
            return classOf(actor);
        });
        Prefabs.register(RADIUS_THREE, () -> {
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
        return mountSystem(entity, false);
    }

    /** @param controlled with a controller beside the ability system — what a player's camera is told to */
    @Nullable
    private static AbilitySystemComponent mountSystem(Entity entity, boolean controlled) {
        var instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("aim_body");
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(AIMER));
            root.addComponent(system);
            if (controlled) {
                root.addComponent(new ControllerComponent());
            }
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
        values = Map.of(
                "radius",
                radius,
                "startLocation",
                TargetingLocation.of(body),
                "filter",
                new TargetDataFilter(null, TargetDataFilter.Self.ANY, null, Sheep.class, false));
    }

    // ---- the server's copy of a player's run ----------------------------------------------------

    /**
     * The server puts nothing up for a player's aim and waits for it — Unreal's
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
            assertTrue(
                    helper,
                    "nothing is put up on the server",
                    f.system().spawnedTargetActors().isEmpty() && placed(helper) == live && task.targetActor() == null);
            assertTrue(helper, "it waits on the player", task.isWaitingOnRemotePlayerData());

            TargetDataHandle data = TargetDataHandle.fromActors(List.of(f.body()), false);
            f.system().serverSetReplicatedTargetData(f.handle(), key, data, GameplayTag.NONE, clientKey(2_101));
            assertEq(helper, "what the player sent is the answer", List.of(data), VALID);
            assertTrue(helper, "not a cancel", CANCELLED.isEmpty());
            assertTrue(helper, "the aim's own key was acknowledged", f.system().isAcknowledged(2_101));
            assertTrue(
                    helper,
                    "and used up",
                    !f.system().replicatedData(f.handle(), key).targetConfirmed());
            assertTrue(
                    helper,
                    "⭐ the wait ended itself and left the run's list",
                    !f.run().hasTask(task) && !task.isWaitingOnRemotePlayerData());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * An aim that came before the server's run reached the wait is its answer at once — Unreal's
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
            assertTrue(
                    helper,
                    "and waits on nobody",
                    !task.isWaitingOnRemotePlayerData() && !f.run().hasTask(task));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * The player's cancel is a cancel here, and their run ending cancels the wait — Unreal's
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
     * A radius is put up on the server and answers the player's confirm — Unreal's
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
            assertEq(
                    helper,
                    "put up on the server",
                    1,
                    f.system().spawnedTargetActors().size());
            assertEq(helper, "standing in the level", live + 1, placed(helper));
            assertTrue(
                    helper,
                    "listening for the player's confirm, not this machine's buttons",
                    !f.system().isGenericConfirmBound());
            assertTrue(helper, "nothing yet", VALID.isEmpty());

            f.system()
                    .serverSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_CONFIRM, f.handle(), key, clientKey(2_401));
            assertEq(helper, "the player's confirm is answered", 1, VALID.size());
            List<Entity> found = VALID.get(0).allActors();
            assertTrue(helper, "⭐ who was inside: " + found, found.contains(inside));
            assertTrue(helper, "⭐ and not who was outside", !found.contains(outside));
            assertTrue(
                    helper,
                    "and only what the filter keeps — not the player riding inside it: " + found,
                    found.stream().allMatch(Sheep.class::isInstance));
            assertTrue(
                    helper, "and it went away", f.system().spawnedTargetActors().isEmpty() && placed(helper) == live);
        } finally {
            cleanUp(helper, f, inside, outside);
        }
        helper.succeed();
    }

    /** An aim only its player can confirm goes with them, wherever its actor works. */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void anAimGoesWithThePlayerWhoHadToConfirmIt(GameTestHelper helper) {
        for (boolean onTheServer : List.of(true, false)) {
            register();
            Fixture f = driven(helper);
            String which = onTheServer ? "aimed on the server: " : "aimed by their client: ";
            try {
                if (onTheServer) {
                    sheepAround(f.body(), 3f);
                }
                confirmation = ConfirmationType.USER_CONFIRMED;
                f.system().updateTick(0.05f);
                f.system().serverTryActivateAbility(f.handle(), false, clientKey(2_450), null);
                int live = placed(helper);
                f.run().callCustomScriptEvent("aim", null);
                f.system().updateTick(0.05f);
                assertTrue(helper, which + "it waits", f.running());

                f.driver().stopRiding();
                f.system().updateTick(0.05f);
                assertTrue(helper, which + "cancelled as they got off", !f.running() && CANCELLED_ENDS.get() == 1);
                assertTrue(
                        helper,
                        which + "and nothing left standing",
                        f.system().spawnedTargetActors().isEmpty() && placed(helper) == live);
            } finally {
                cleanUp(helper, f);
            }
        }
        helper.succeed();
    }

    /**
     * An actor made beforehand can turn an aim into a cancel — Unreal's {@code WaitTargetDataUsingActor}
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
            PrefabInstance spawned =
                    LocalPrefabs.spawn(helper.getLevel(), REFUSER, f.body().position(), new Quaternionf(), null);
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
            assertTrue(
                    helper,
                    "and the actor was taken down",
                    refuser.isDestroyed() && f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * An actor whose check of the aim throws turns the aim into a cancel — taken as a refusal and said once, by the
     * ability whose wait asked: the wait ends on it, where the throw used to leave it sitting until its run ended.
     * (By the wait's ability, not the actor's: an aim that came first is offered before the actor starts targeting for
     * it, as Unreal's {@code RegisterTargetDataCallbacks} comes before {@code FinalizeTargetActor}.)
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER)
    @PrefixGameTestTemplate(false)
    public static void anActorWhoseCheckOfTheAimThrowsTurnsItIntoACancel(GameTestHelper helper) {
        register();
        Fixture f = driven(helper);
        try {
            PrefabInstance spawned =
                    LocalPrefabs.spawn(helper.getLevel(), AIM_CHECKER, f.body().position(), new Quaternionf(), null);
            AimChecker checker = spawned.root().getComponent(AimChecker.class);
            given = checker;
            confirmation = ConfirmationType.USER_CONFIRMED;
            PredictionKey key = clientKey(2_600);
            f.system().serverTryActivateAbility(f.handle(), false, key, null);
            TargetDataHandle data = TargetDataHandle.fromActors(List.of(f.body()), false);
            f.system().serverSetReplicatedTargetData(f.handle(), key, data, GameplayTag.NONE, clientKey(2_601));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "⭐ the aim is a cancel", List.of(data), CANCELLED);
            assertTrue(helper, "not an answer, and the actor taken down", VALID.isEmpty() && checker.isDestroyed());
            assertTrue(
                    helper,
                    "said by the side and the wait's ability",
                    WarnOnce.saidAny("target-actor-threw-server-" + AIMER + "-check of a player's aim#"
                            + AimCheckBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * A listener of an actor that is up for an ability is said by that ability — its answer still reaches the wait, the
     * actor still goes, and the throw is said by the side and the ability's name.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aListenerOfAnActorUpForAnAbilityIsSaidByThatAbility(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = GATE;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            Gate gate = (Gate) task.targetActor();
            gate.onTargetDataReady(data -> {
                throw new OwnedListenerBroke();
            });
            gate.allowed = true;
            f.system().inputConfirm();
            assertEq(helper, "⭐ the answer still reached the wait", 1, VALID.size());
            assertTrue(helper, "and the actor went", gate.isDestroyed());
            assertTrue(
                    helper,
                    "⭐ said by the side and the ability",
                    WarnOnce.saidAny("target-actor-listener-threw-server-" + AIMER + "-data#"
                            + OwnedListenerBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    private static final class OwnedListenerBroke extends IllegalStateException {
        OwnedListenerBroke() {
            super("a listener of an actor up for an ability that breaks");
        }
    }

    // ---- a body nobody steers, aiming on the server ---------------------------------------------

    /**
     * An instant radius answers at once, and counts its caster — Unreal's default: a radius searches for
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
            assertTrue(
                    helper,
                    "and nothing is left up",
                    f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f, inside, outside);
        }
        helper.succeed();
    }

    /**
     * An instant ground trace confirms: it traces before it is asked whether it may (§17.10.4 #1 —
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
            assertTrue(
                    helper,
                    "where the look meets it: " + hit.location() + " from " + eye,
                    Math.abs(hit.location().z - (eye.z + ahead)) < 0.1 && Math.abs(hit.location().x - eye.x) < 0.1);
            assertTrue(
                    helper,
                    "measured from where the aim starts",
                    hit.traceStart().distanceTo(eye) < 1e-6);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * <b>A shoulder camera aims where its crosshair is</b> — Unreal's two traces ({@code AimWithPlayerController}):
     * from the camera along its view to what lies under the crosshair, then from where the aim starts to that. On the
     * server the camera is where the player's client last said it was ({@code ControllerComponent.clientCamera}). A
     * camera a block to the side and one back puts a sheep standing off the eyes' line under the crosshair, and the
     * line from the eyes is bent to meet it; with no camera told of, the aim runs along the look and passes it by.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aShoulderCameraAimsWhereItsCrosshairIs(GameTestHelper helper) {
        register();
        // clear of the barrier ring Minecraft puts round the test (x, z = ±1, and its ceiling at y = 2), which a
        // camera behind the body would otherwise sit behind
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent system = mountSystem(pig, true);
        assertTrue(helper, "the tree built", system != null);
        Fixture f = new Fixture(pig, system, null);
        Sheep sheep = sheep(helper, new BlockPos(2, 2, 4));
        try {
            look(pig, 0f, 0f);
            Vec3 eye = pig.getEyePosition();
            ControllerComponent controller = ESEntityRuntime.drivingController(pig);
            assertTrue(helper, "the body has a controller", controller != null);
            assertTrue(
                    helper,
                    "the sheep is off the eyes' line: " + sheep.getBoundingBox() + " / " + eye,
                    sheep.getBoundingBox().maxX < eye.x - 0.3);
            Vec3 camera = eye.add(-1, 0, -1);
            List<HitResult> seen = Collision.trace(helper.getLevel(), camera, camera.add(0, 0, 8))
                    .byProfile(CollisionProfiles.BLOCK_ALL)
                    .ignore(pig)
                    .multi();
            assertTrue(
                    helper,
                    "from the camera along the look, the sheep is the first thing met: "
                            + (seen.isEmpty()
                                    ? "nothing"
                                    : seen.get(0).entity() + " / " + seen.get(0).blockPos()),
                    !seen.isEmpty() && seen.get(0).entity() == sheep);
            targetClass = SERVER_LINE_TRACE;
            values = Map.of("startLocation", TargetingLocation.literal(eye), "maxRange", 8f);
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));

            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "confirmed at once", 1, VALID.size());
            HitResult straight = VALID.get(0).hitResult(0);
            assertTrue(
                    helper,
                    "no camera told of: along the look from the eyes, past the sheep — " + straight.entity(),
                    straight != null && straight.entity() != sheep);

            // a block to the side the sheep is on (the body faces +z, so its look's +x is the world's), one back
            controller.setClientCamera(
                    new PlayerViewPoints.LocalCamera(new Vector3f(-1f, 0f, -1f), new Vector3f(0f, 0f, 1f)));
            PlayerViewPoints.ViewPoint view = PlayerViewPoints.of(pig);
            assertTrue(
                    helper,
                    "the server's view point is the camera the client said: " + view.origin(),
                    view.origin().distanceTo(camera) < 1e-4);
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "confirmed again", 2, VALID.size());
            HitResult aimed = VALID.get(1).hitResult(0);
            assertTrue(
                    helper,
                    "⭐ the sheep under the crosshair is what the aim meets — "
                            + (aimed == null
                                    ? null
                                    : aimed.entity() + " at " + aimed.location() + " towards " + aimed.traceEnd()),
                    aimed != null && aimed.entity() == sheep);
            assertTrue(
                    helper,
                    "⭐ traced from where the aim starts, not from the camera",
                    aimed.traceStart().distanceTo(eye) < 1e-6);

            Sheep behind = sheep(helper, new BlockPos(2, 2, 0));
            try {
                controller.setClientCamera(
                        new PlayerViewPoints.LocalCamera(new Vector3f(-1f, 0f, -1.48f), new Vector3f(0f, 0f, 1f)));
                assertTrue(
                        helper,
                        "the other is under the crosshair first, behind the caster: " + behind.getBoundingBox(),
                        behind.getBoundingBox()
                                .clip(PlayerViewPoints.of(pig).origin(), eye.add(-1, 0, 0))
                                .isPresent());
                f.run().callCustomScriptEvent("aim", null);
                HitResult past = VALID.get(VALID.size() - 1).hitResult(0);
                assertTrue(
                        helper,
                        "⭐ who stands between the camera and the caster does not take the aim — "
                                + (past == null ? null : past.entity() + " towards " + past.traceEnd()),
                        past != null && past.entity() == sheep);
            } finally {
                behind.discard();
            }

            Sheep beside = sheep(helper, new BlockPos(2, 2, 1));
            try {
                assertTrue(
                        helper,
                        "the crosshair's line passes the caster inside another: " + beside.getBoundingBox(),
                        beside.getBoundingBox().contains(eye.add(-1, 0, 0)));
                f.run().callCustomScriptEvent("aim", null);
                HitResult past = VALID.get(VALID.size() - 1).hitResult(0);
                assertTrue(
                        helper,
                        "⭐ nor does who stands right beside the caster — "
                                + (past == null ? null : past.entity() + " towards " + past.traceEnd()),
                        past != null && past.entity() == sheep);
            } finally {
                beside.discard();
            }

            controller.setClientCamera(null);
            assertTrue(
                    helper,
                    "told the eyes again, the eyes",
                    PlayerViewPoints.of(pig).origin().distanceTo(eye) < 1e-6);
        } finally {
            cleanUp(helper, f, sheep);
        }
        helper.succeed();
    }

    /**
     * A ground trace with a size finds a spot it fits: Unreal's {@code AdjustCollisionResultForShape},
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
            values = Map.of("startLocation", TargetingLocation.literal(eye), "maxRange", 20f, "collisionRadius", 0.25f);
            confirmation = ConfirmationType.CUSTOM;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            GroundTraceTargetActor actor = (GroundTraceTargetActor) task.targetActor();
            actor.tick(0.05f);
            assertTrue(
                    helper,
                    "⭐ a spot fits: " + actor.position(),
                    actor.lastTraceWasGood() && actor.isConfirmTargetingAllowed());
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
            Vec3 at = actor.position();
            assertTrue(helper, "on the ground: " + at, Math.abs(at.y - floor) < 0.05);
            double ahead = eye.y - floor;
            assertTrue(
                    helper,
                    "between the caster and where the aim landed: " + at,
                    at.z > pig.getZ() + 0.25 - 1e-3 && at.z < eye.z + ahead + 1e-3);

            look(pig, 0f, 85f); // at its own feet: nearer than the shape is wide
            actor.tick(0.05f);
            assertTrue(
                    helper,
                    "too near to fit is refused",
                    !actor.lastTraceWasGood() && !actor.isConfirmTargetingAllowed());
            // Unreal's ExternalConfirm hands back what the actor has without asking whether it may
            f.run().confirmTaskByInstanceName(TASK_NAME, false);
            HitResult refused = VALID.get(VALID.size() - 1).hitResult(0);
            assertTrue(
                    helper,
                    "⚠️ set down, not left floating by the shape's height (§17.10.4 #2): " + refused.location(),
                    Math.abs(refused.location().y - floor) < 0.05);
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * Aimed at the horizon, a ground trace with a size says at once there is no spot — nothing is below where the aim
     * ended. Unreal searches back from there in 20–50 cm steps; from the default range of ten thousand blocks that once
     * held the server thread for minutes, in a test of this file.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aGroundTraceAimedAtTheHorizonHasNoSpotAndSaysSoAtOnce(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            look(f.body(), 0f, -5f); // a little above level, over the flat world
            targetClass = SERVER_GROUND_TRACE;
            values = Map.of(
                    "startLocation", TargetingLocation.literal(f.body().getEyePosition()), "collisionRadius", 0.25f);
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

    /**
     * Aimed at a body, Unreal's way down stops on its back; with Ground Under Bodies it goes on to the ground under it,
     * at the same place over the ground, for a point and for a shape alike.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aGroundTraceAimedAtABodyMayBeTheGroundUnderIt(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        Sheep sheep = sheep(helper, new BlockPos(1, 2, 4));
        try {
            // from high up, down onto the sheep's back
            f.body().setPos(f.body().position().add(0, 3, 0));
            Vec3 eye = f.body().getEyePosition();
            Vec3 back = new Vec3(sheep.getX(), sheep.getBoundingBox().maxY, sheep.getZ());
            Vec3 way = back.subtract(eye);
            look(f.body(), (float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float)
                    Math.toDegrees(Math.atan2(-way.y, Math.hypot(way.x, way.z))));
            targetClass = SERVER_GROUND_TRACE;
            confirmation = ConfirmationType.CUSTOM;
            double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            for (float radius : new float[] {0f, 0.1f}) {
                for (boolean under : new boolean[] {false, true}) {
                    values = Map.of(
                            "startLocation",
                            TargetingLocation.literal(eye),
                            "maxRange",
                            20f,
                            "collisionRadius",
                            radius,
                            "groundUnderBodies",
                            under);
                    f.run().callCustomScriptEvent("aim", null);
                    GroundTraceTargetActor actor = (GroundTraceTargetActor) task.targetActor();
                    actor.tick(0.05f);
                    Vec3 at = actor.position();
                    String said = "radius " + radius + ", under bodies " + under + ": " + at + " / " + sheep.position();
                    double off = Math.hypot(at.x - sheep.getX(), at.z - sheep.getZ());
                    if (under) {
                        assertTrue(
                                helper, "⭐ the ground under it, " + said, Math.abs(at.y - floor) < 0.05 && off < 0.4);
                    } else if (radius == 0f) {
                        assertTrue(helper, "on its back, " + said, Math.abs(at.y - back.y) < 0.05 && off < 0.4);
                    } else {
                        assertTrue(helper, "short of it, " + said, Math.abs(at.y - floor) < 0.05 && off > 0.45);
                    }
                    f.run().confirmTaskByInstanceName(TASK_NAME, true);
                }
            }
        } finally {
            cleanUp(helper, f, sheep);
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
        HitResult spotBetween(Level level, Vec3 from, Vec3 to, Entity source) {
            return adjustCollisionResultForShape(level, from, to, source);
        }
    }

    /**
     * A body is not somewhere to stand — Unreal's {@code AdjustCollisionResultForShape} skips a spot whose sweep lands
     * on a pawn ("Off the map, or hit an actor"). Searched from high above, the shape's first tries come down on a
     * sheep's back; the spot it settles on is the ground short of the sheep.
     *
     * <p>From above on purpose: from a caster's own height every try over a sheep starts inside it and is skipped for
     * that, which taking the spot-on-a-body rule away would not change — the first version of this test passed both
     * ways.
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
            assertTrue(
                    helper,
                    "⭐ on the ground, not on the sheep's back: " + spot.location() + " on " + spot.entity(),
                    spot.entity() == null && Math.abs(spot.location().y - (floor + 0.25)) < 0.05);
            assertTrue(
                    helper,
                    "short of the sheep: " + spot.location() + " against " + sheepAt,
                    spot.location().z < sheepAt.z - 0.45 - 0.25 + 1e-3);
        } finally {
            cleanUp(helper, f, inTheWay);
        }
        helper.succeed();
    }

    /**
     * One of an actor's listeners that throws costs the others nothing, and the actor still goes — its cancel told to
     * the others, its data handed to the others (past one reaching a class that is not there), and it taken down either
     * way: a throw used to skip its going and leave it up in the world. A Blueprint's broken handler costs
     * Unreal's broadcast nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anActorsListenerThatThrowsCostsTheOthersNothingAndItStillGoes(GameTestHelper helper) {
        List<String> told = new ArrayList<>();
        Gate cancelled = new Gate();
        cancelled.onCanceled(data -> {
            throw new CancelListenerBreaks();
        });
        cancelled.onCanceled(data -> told.add("cancel heard"));
        Gate confirmed = new Gate();
        confirmed.allowed = true;
        confirmed.onTargetDataReady(data -> {
            throw new DataListenerBreaks();
        });
        confirmed.onTargetDataReady(data -> told.add("data heard"));
        boolean threw = false;
        try {
            cancelled.cancelTargeting();
            confirmed.confirmTargeting();
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ nothing came out", !threw);
        assertEq(helper, "⭐ the others were told", List.of("cancel heard", "data heard"), told);
        assertTrue(helper, "⭐ and both went away", cancelled.isDestroyed() && confirmed.isDestroyed());
        assertTrue(
                helper,
                "each throw said",
                WarnOnce.saidAny("target-actor-listener-threw-server-?-cancel#" + CancelListenerBreaks.class.getName())
                        && WarnOnce.saidAny(
                                "target-actor-listener-threw-server-?-data#" + DataListenerBreaks.class.getName()));
        helper.succeed();
    }

    /** What the listeners of {@link #anActorsListenerThatThrowsCostsTheOthersNothingAndItStillGoes} break with — its own. */
    private static final class CancelListenerBreaks extends IllegalStateException {
        CancelListenerBreaks() {
            super("a cancel listener that breaks");
        }
    }

    private static final class DataListenerBreaks extends NoClassDefFoundError {
        DataListenerBreaks() {
            super("com/example/missing/Class, reached from a data listener");
        }
    }

    /**
     * An actor's listener taken out by one told before it is not told after — Unreal's broadcast skips what was unbound
     * while it ran ({@code TMulticastDelegateBase::Broadcast}), as the ability system's own lists do.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anActorsListenerTakenOutByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        List<String> told = new ArrayList<>();
        Gate actor = new Gate();
        Subscription[] second = new Subscription[1];
        actor.onCanceled(data -> {
            told.add("first");
            second[0].close();
        });
        second[0] = actor.onCanceled(data -> told.add("second"));
        actor.cancelTargeting();
        assertEq(helper, "⭐ the one taken out was not told after", List.of("first"), told);
        helper.succeed();
    }

    /**
     * An actor whose own making of the data throws still goes away — the player's confirm list it was bound on is
     * already emptied, so nothing but a cancel or its ability's end would take it down; it goes, and the throw goes on
     * to whoever confirmed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anActorWhoseMakingOfTheDataThrowsStillGoes(GameTestHelper helper) {
        MakesNothing actor = new MakesNothing();
        boolean threw = false;
        try {
            actor.confirmTargeting();
        } catch (IllegalStateException expected) {
            threw = true;
        }
        assertTrue(helper, "⭐ its throw went on to whoever confirmed, and it went away", threw && actor.isDestroyed());
        helper.succeed();
    }

    /** Throws as it makes its data — a trace of a mod's that breaks. */
    private static final class MakesNothing extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_makes_nothing_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void confirmTargetingAndContinue() {
            throw new MadeNothing();
        }
    }

    /** What {@link MakesNothing} throws — a class of this file's own, as are the ones below. */
    private static final class MadeNothing extends IllegalStateException {
        MadeNothing() {
            super("a trace that breaks as it makes its data");
        }
    }

    private static final class CheckBroke extends IllegalStateException {
        CheckBroke() {
            super("a confirm check that breaks");
        }
    }

    private static final class ByNameCheckBroke extends IllegalStateException {
        ByNameCheckBroke() {
            super("a confirm check that breaks as a confirm by name makes the data");
        }
    }

    private static final class TargetConfirmCheckBroke extends IllegalStateException {
        TargetConfirmCheckBroke() {
            super("a confirm check that breaks as Target Confirm asks it");
        }
    }

    /** Throws as it goes away — a mod's own end of play that breaks. */
    private static final class EndPlayBreaks extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_end_play_breaks_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void onEndPlay() {
            throw new EndPlayBroke();
        }
    }

    private static final class EndPlayBroke extends IllegalStateException {
        EndPlayBroke() {
            super("an end of play that breaks");
        }
    }

    /** Another mod's component that throws as it is switched off — beside an actor in its prefab, walked first. */
    private static final class BreaksAsItGoes extends ESComponent {
        static final String TYPE = "estest_breaks_as_it_goes";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onDisable() {
            throw new BesideBroke();
        }
    }

    private static final class BesideBroke extends IllegalStateException {
        BesideBroke() {
            super("a component beside the actor that breaks as it is switched off");
        }
    }

    /** Throws as it ticks — a mod's trace following the aim that breaks — and counts how often it was ticked. */
    private static final class TickBreaks extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_tick_breaks_target_actor";
        int ticks;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void tick(float deltaSeconds) {
            ticks++;
            throw new TickBroke();
        }
    }

    private static final class TickBroke extends IllegalStateException {
        TickBroke() {
            super("a tick that breaks");
        }
    }

    /** Its making of the data ends in an {@code Error} of its own — not a {@code LinkageError}, so it passes through. */
    private static final class ErrorsAsItMakes extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_errors_as_it_makes_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void confirmTargetingAndContinue() {
            throw new TraceErrored();
        }
    }

    private static final class TraceErrored extends Error {
        TraceErrored() {
            super("a trace that ends in an Error");
        }
    }

    /** Its making of the data throws a checked exception sneakily — as Kotlin, or a mod's sneaky throw, can. */
    private static final class SneaksAsItMakes extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_sneaks_as_it_makes_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void confirmTargetingAndContinue() {
            throw TargetActorGameTest.<RuntimeException>sneaky(new IOException("a trace that throws a checked one"));
        }
    }

    /** Throws {@code thrown} as whatever the caller says — the compiler's check of checked exceptions sidestepped. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable thrown) throws E {
        throw (E) thrown;
    }

    /** Throws as the wait asks whether it makes the data — a mod's check that breaks. */
    private static final class ProducesBreaks extends GameplayAbilityTargetActor {
        static final String TYPE = "estest_produces_breaks_target_actor";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public boolean shouldProduceTargetData() {
            throw new ProduceCheckBroke();
        }
    }

    private static final class ProduceCheckBroke extends IllegalStateException {
        ProduceCheckBroke() {
            super("a check of whether it makes the data that breaks");
        }
    }

    /**
     * A confirm goes whatever its making of the data throws — an {@code Error} goes on out after the actor has gone,
     * what its going threw kept under it (it used to be dropped); a checked exception thrown sneakily goes on out too,
     * and the actor still goes: the player's confirm it was bound on is already used up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aConfirmGoesWhateverItsMakingOfTheDataThrows(GameTestHelper helper) {
        register();
        PrefabInstance spawned = LocalPrefabs.spawn(
                helper.getLevel(), ERRORS_BESIDE, helper.absoluteVec(new Vec3(1, 2, 1)), new Quaternionf(), null);
        ErrorsAsItMakes errs = spawned.root().getComponent(ErrorsAsItMakes.class);
        Throwable caught = null;
        try {
            errs.confirmTargeting();
        } catch (Throwable t) {
            caught = t;
        }
        assertTrue(
                helper,
                "⭐ the Error went on out, what its going threw under it",
                caught instanceof TraceErrored
                        && caught.getSuppressed().length == 1
                        && caught.getSuppressed()[0] instanceof BesideBroke);
        assertTrue(helper, "⭐ and it went first", errs.isDestroyed());
        SneaksAsItMakes sneaks = new SneaksAsItMakes();
        caught = null;
        try {
            sneaks.confirmTargeting();
        } catch (Throwable t) {
            caught = t;
        }
        assertTrue(
                helper,
                "⭐ a checked one thrown sneakily went on out too, and it went",
                caught instanceof IOException && sneaks.isDestroyed());
        PrefabInstance beside = LocalPrefabs.spawn(
                helper.getLevel(), SNEAKS_BESIDE, helper.absoluteVec(new Vec3(2, 2, 1)), new Quaternionf(), null);
        SneaksAsItMakes sneaksBeside = beside.root().getComponent(SneaksAsItMakes.class);
        caught = null;
        try {
            sneaksBeside.confirmTargeting();
        } catch (Throwable t) {
            caught = t;
        }
        assertTrue(
                helper,
                "⭐ and what its going threw is kept under the sneaky one",
                caught instanceof IOException
                        && caught.getSuppressed().length == 1
                        && caught.getSuppressed()[0] instanceof BesideBroke
                        && sneaksBeside.isDestroyed());
        helper.succeed();
    }

    /**
     * A cancel goes whatever what listens for it throws — an {@code Error} out of a listener, which the telling does
     * not keep, goes on out after the actor has gone: the player's cancel it was bound on is used up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelGoesWhateverWhatListensForItThrows(GameTestHelper helper) {
        Gate gate = new Gate();
        gate.onCanceled(data -> {
            throw new CancelErrored();
        });
        Throwable caught = null;
        try {
            gate.cancelTargeting();
        } catch (Throwable t) {
            caught = t;
        }
        assertTrue(
                helper,
                "⭐ the Error went on out, and the actor went",
                caught instanceof CancelErrored && gate.isDestroyed());
        helper.succeed();
    }

    private static final class CancelErrored extends Error {
        CancelErrored() {
            super("a cancel listener that ends in an Error");
        }
    }

    /**
     * An actor whose check of whether it makes the data throws is taken as one that does not — said once by the side
     * and the ability; the wait neither confirms it nor binds it, nor does a confirm by name make anything, where the
     * throw used to come out of the wait's start, cutting its node's flow, and out of the confirm.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anActorWhoseCheckOfWhetherItMakesTheDataThrowsIsANo(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = PRODUCES_BREAKS;
            confirmation = ConfirmationType.INSTANT;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            boolean threw = false;
            try {
                f.run().callCustomScriptEvent("aim", null);
            } catch (RuntimeException | Error unexpected) {
                threw = true;
            }
            assertTrue(
                    helper,
                    "⭐ nothing came out of the wait's start, and nothing was confirmed",
                    !threw && VALID.isEmpty() && CANCELLED.isEmpty());
            threw = false;
            try {
                f.run().confirmTaskByInstanceName(TASK_NAME, false);
            } catch (RuntimeException | Error unexpected) {
                threw = true;
            }
            assertTrue(helper, "⭐ nor out of a confirm by name, which makes nothing either", !threw && VALID.isEmpty());
            assertTrue(
                    helper,
                    "said by the side and the ability",
                    WarnOnce.saidAny("target-actor-threw-server-" + AIMER + "-check of whether it makes the data#"
                            + ProduceCheckBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * A confirm whose making of the data throws, and whose going throws too, hands on the first — what its prefab threw
     * as it went is kept under the trace's throw, not over it: the trace's was what went wrong, and it used to be lost.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aConfirmWhoseDataAndGoingBothThrowHandsOnTheFirst(GameTestHelper helper) {
        register();
        AbilitySystemComponent system = AbilityCopies.loaded(new AbilitySystemComponent());
        PrefabInstance spawned = LocalPrefabs.spawn(
                helper.getLevel(),
                MAKES_NOTHING_BESIDE,
                helper.absoluteVec(new Vec3(1, 2, 1)),
                new Quaternionf(),
                null);
        MakesNothing actor = spawned.root().getComponent(MakesNothing.class);
        system.addSpawnedTargetActor(actor);
        Throwable caught = null;
        try {
            system.targetConfirm();
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ the trace's throw handed on, its going's under it",
                caught instanceof MadeNothing
                        && caught.getSuppressed().length == 1
                        && caught.getSuppressed()[0] instanceof BesideBroke);
        assertTrue(helper, "and it went", actor.isDestroyed());
        helper.succeed();
    }

    /**
     * An actor whose tick throws is said once and ticked again — a mod's trace following the aim, as the level ticks it
     * and as a client's frame does: nothing comes out, and it is said by the side and the ability; it used to come out
     * of the level's tick every tick.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anActorWhoseTickThrowsIsSaidOnceAndTickedAgain(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = TICK_BREAKS;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            TickBreaks actor = (TickBreaks) task.targetActor();
            boolean threw = false;
            try {
                actor.updateTick(0.05f);
                actor.updateTick(0.05f);
                actor.updateFrame(0.05f); // a client's frame, where a player's aim is followed
            } catch (RuntimeException | Error unexpected) {
                threw = true;
            }
            assertTrue(
                    helper,
                    "⭐ nothing came out, and it was ticked each time — by the tick and by the frame",
                    !threw && actor.ticks == 3);
            assertTrue(
                    helper,
                    "said by the side and the ability",
                    WarnOnce.saidAny("target-actor-threw-server-" + AIMER + "-tick#" + TickBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * An actor up for an ability whose end of play throws still goes, and is said by that ability — placed in the
     * world, it goes as its prefab does (the tree walked, the actor told it is gone): its own end of play, a mod's,
     * is said once there, where it used to come out of whatever was taking the actor down — here the wait let go of as
     * the run ends.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anActorUpForAnAbilityWhoseEndOfPlayThrowsGoesAndIsSaidByIt(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = END_PLAY_BREAKS;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            GameplayAbilityTargetActor actor = task.targetActor();
            assertTrue(
                    helper,
                    "its actor stands in the world",
                    actor instanceof EndPlayBreaks
                            && actor.owner() != null
                            && actor.owner().tree() != null
                            && actor.owner().tree().isPlaced());
            assertTrue(helper, "the run ends", f.system().endAbility(f.handle()));
            assertTrue(
                    helper,
                    "⭐ the actor went",
                    actor.isDestroyed() && f.system().spawnedTargetActors().isEmpty());
            assertTrue(
                    helper,
                    "⭐ and its end of play was said by the side and the ability",
                    WarnOnce.saidAny(
                            "target-actor-threw-server-" + AIMER + "-end of play#" + EndPlayBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * An actor goes whatever else its prefab throws as it goes — a component beside it, walked before it, throws as it
     * is switched off and stops the tree's walk short of the actor; the actor's own end of play runs all the same: let
     * go of the player's confirm and cancel, off its ability system's list. The tree, marked gone, is never walked
     * again — the actor used to stay bound for good.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anActorGoesWhateverElseItsPrefabThrowsAsItGoes(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = BREAKS_BESIDE;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            GameplayAbilityTargetActor actor = task.targetActor();
            assertTrue(
                    helper,
                    "its actor is up and listening",
                    actor instanceof Gate
                            && f.system().isGenericConfirmBound()
                            && f.system().spawnedTargetActors().contains(actor));
            assertTrue(helper, "the run ends", f.system().endAbility(f.handle()));
            assertTrue(
                    helper,
                    "⭐ the actor went, let go of the confirm and off the list",
                    actor.isDestroyed()
                            && !f.system().isGenericConfirmBound()
                            && !f.system().spawnedTargetActors().contains(actor));
            assertTrue(
                    helper,
                    "⭐ and what the tree threw went on — said by the run letting its wait go",
                    WarnOnce.saidAny("ability-let-go-threw-server-" + AIMER + "#" + BesideBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** Its own confirm throws before it goes, while {@link #breaks} — a subclass's {@code confirmTargeting} that breaks. */
    private static final class ConfirmBreaksEarly extends GameplayAbilityTargetActor {
        boolean breaks = true;

        @Override
        public String type() {
            return "estest_confirm_breaks_early_target_actor";
        }

        @Override
        public void confirmTargeting() {
            if (breaks) {
                throw new EarlyConfirmBroke();
            }
            super.confirmTargeting();
        }
    }

    private static final class EarlyConfirmBroke extends IllegalStateException {
        EarlyConfirmBroke() {
            super("a confirm of its own that breaks before it goes");
        }
    }

    /** The same for its own cancel. */
    private static final class CancelBreaksEarly extends GameplayAbilityTargetActor {
        boolean breaks = true;

        @Override
        public String type() {
            return "estest_cancel_breaks_early_target_actor";
        }

        @Override
        public void cancelTargeting() {
            if (breaks) {
                throw new EarlyCancelBroke();
            }
            super.cancelTargeting();
        }
    }

    private static final class EarlyCancelBroke extends IllegalStateException {
        EarlyCancelBroke() {
            super("a cancel of its own that breaks before it goes");
        }
    }

    /**
     * Target Confirm and Target Cancel reach every actor up whatever one throws — as Unreal's
     * {@code UAbilitySystemComponent::TargetConfirm} and {@code TargetCancel} walk them all: the one after a throw is
     * confirmed or cancelled, one whose own confirm or cancel threw before it went stays listed for what comes next,
     * and the first throw goes to the caller once all are through, the next under it. What is not its own confirm or
     * cancel is said where it throws and goes no further: its check of whether it may confirm (a no, as its player's
     * confirm takes it), its going.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void targetConfirmAndCancelReachEveryActorWhateverOneThrows(GameTestHelper helper) {
        AbilitySystemComponent system = AbilityCopies.loaded(new AbilitySystemComponent());
        MakesNothing breaks = new MakesNothing();
        Gate checkBreaks = new Gate();
        checkBreaks.breaks = TargetConfirmCheckBroke::new;
        ConfirmBreaksEarly early = new ConfirmBreaksEarly();
        Gate confirms = new Gate();
        confirms.allowed = true;
        Gate waits = new Gate();
        for (GameplayAbilityTargetActor actor : List.of(breaks, checkBreaks, early, confirms, waits)) {
            system.addSpawnedTargetActor(actor);
        }
        Throwable caught = null;
        try {
            system.targetConfirm();
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ the first throw was handed on, the next under it",
                caught instanceof MadeNothing
                        && caught.getSuppressed().length == 1
                        && caught.getSuppressed()[0] instanceof EarlyConfirmBroke);
        assertTrue(
                helper, "⭐ the one after them was confirmed and went", confirms.isDestroyed() && breaks.isDestroyed());
        assertEq(
                helper,
                "⭐ the one whose check threw (a no), the one whose own confirm threw before it went, and the one "
                        + "not allowed are still listed",
                List.of(checkBreaks, early, waits),
                system.spawnedTargetActors());
        assertTrue(
                helper,
                "the check that threw was said",
                WarnOnce.saidAny(
                        "target-actor-threw-server-?-confirm check#" + TargetConfirmCheckBroke.class.getName()));

        EndPlayBreaks goesBadly = new EndPlayBreaks();
        CancelBreaksEarly cancelEarly = new CancelBreaksEarly();
        system.addSpawnedTargetActor(goesBadly);
        system.addSpawnedTargetActor(cancelEarly);
        caught = null;
        try {
            system.targetCancel();
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ only a cancel of its own was handed on",
                caught instanceof EarlyCancelBroke && caught.getSuppressed().length == 0);
        assertTrue(
                helper,
                "⭐ every other one was cancelled, the one whose going threw too",
                checkBreaks.isDestroyed() && early.isDestroyed() && waits.isDestroyed() && goesBadly.isDestroyed());
        assertEq(
                helper,
                "⭐ and the one whose own cancel threw before it went is still listed",
                List.of(cancelEarly),
                system.spawnedTargetActors());
        assertTrue(
                helper,
                "the going that threw was said",
                WarnOnce.saidAny("target-actor-threw-server-?-end of play#" + EndPlayBroke.class.getName()));
        cancelEarly.breaks = false;
        system.targetCancel();
        assertTrue(
                helper,
                "⭐ which a later Target Cancel reaches",
                cancelEarly.isDestroyed() && system.spawnedTargetActors().isEmpty());
        helper.succeed();
    }

    /**
     * A confirm by name of an actor whose check throws hands nothing back, and still ends the wait — the data made
     * without a confirm asks whether it may again, as Unreal's
     * {@code AGameplayAbilityTargetActor::ConfirmTargetingAndContinue} does: a check that throws is a no, said once,
     * not handed to whoever confirmed; and the wait asked to end, ends.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aConfirmByNameOfAnActorWhoseCheckThrowsHandsNothingBack(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = GATE;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            Gate gate = (Gate) task.targetActor();
            gate.breaks = ByNameCheckBroke::new;
            boolean threw = false;
            try {
                f.run().confirmTaskByInstanceName(TASK_NAME, true);
            } catch (RuntimeException | Error unexpected) {
                threw = true;
            }
            assertTrue(helper, "⭐ nothing came out, and nothing was handed back", !threw && VALID.isEmpty());
            assertTrue(helper, "and the wait ended, its actor with it", !f.run().hasTask(task) && gate.isDestroyed());
            assertTrue(
                    helper,
                    "the check said by the side and the ability",
                    WarnOnce.saidAny("target-actor-threw-server-" + AIMER + "-confirm check#"
                            + ByNameCheckBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * An actor whose check of whether it may confirm throws takes it as no — it stays up and goes on listening, so the
     * next confirm goes through, where the throw used to leave it unbound and deaf; said by the side and the ability.
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void anActorWhoseConfirmCheckThrowsTakesItAsNo(GameTestHelper helper) {
        register();
        Fixture f = mob(helper);
        try {
            targetClass = GATE;
            confirmation = ConfirmationType.USER_CONFIRMED;
            assertTrue(helper, "it starts", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            Gate gate = (Gate) task.targetActor();
            gate.breaks = CheckBroke::new;
            f.system().inputConfirm();
            assertTrue(helper, "nothing handed back, and it is still up", VALID.isEmpty() && !gate.isDestroyed());
            assertTrue(helper, "⭐ and still listening", f.system().isGenericConfirmBound());
            gate.breaks = null;
            gate.allowed = true;
            f.system().inputConfirm();
            assertEq(helper, "⭐ the next confirm goes through", 1, VALID.size());
            assertTrue(
                    helper,
                    "and the throw was said by the side and the ability",
                    WarnOnce.saidAny(
                            "target-actor-threw-server-" + AIMER + "-confirm check#" + CheckBroke.class.getName()));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * A refused confirm leaves the actor listening (§17.10.4 #3): Unreal's player confirm is emptied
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
            assertTrue(
                    helper,
                    "and it went away with nothing left bound",
                    gate.isDestroyed()
                            && !f.system().isGenericConfirmBound()
                            && !f.system().isGenericCancelBound());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /**
     * Custom Multi hands back every confirm and ends only on a cancel — Unreal's {@code ExternalConfirm(false)}; a wait
     * that ends itself leaves the run's list (Unreal's {@code EndTask}), so its node may start it again.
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
            assertTrue(
                    helper,
                    "still waiting",
                    f.run().hasTask(task) && !task.targetActor().isDestroyed());
            f.run().cancelTaskByInstanceName(TASK_NAME);
            assertEq(helper, "a cancel by name waits for the next tick, as Unreal's", 0, CANCELLED.size());
            f.run().timers().tick(0.05f);
            assertEq(helper, "the cancel", 1, CANCELLED.size());
            assertTrue(
                    helper,
                    "⭐ ended, and off the run's list",
                    !f.run().hasTask(task) && task.targetActor().isDestroyed());

            // and the same for a wait that ends itself on its answer
            WaitConfirmCancelTask confirming = WaitConfirmCancelTask.waitConfirmCancel(f.run());
            f.run().beginTask(confirming);
            f.system().inputConfirm();
            assertTrue(
                    helper,
                    "⭐ a confirm wait that answered is off the run's list too",
                    !f.run().hasTask(confirming));
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    /** Target Confirm and Target Cancel — Unreal's {@code TargetConfirm} / {@code TargetCancel} on every actor up. */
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
            assertTrue(
                    helper, "and it went away", f.system().spawnedTargetActors().isEmpty());

            f.run().callCustomScriptEvent("aim", null);
            f.system().targetCancel();
            assertEq(helper, "Target Cancel cancels it", 1, CANCELLED.size());
            assertTrue(
                    helper, "and it went away", f.system().spawnedTargetActors().isEmpty());
        } finally {
            cleanUp(helper, f, inside);
        }
        helper.succeed();
    }

    /** The ability ending takes the actor down, with the player's buttons it was listening to. */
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
            assertTrue(
                    helper,
                    "up and listening",
                    placed(helper) == live + 1 && f.system().isGenericConfirmBound());
            GameplayAbilityTargetActor actor = task.targetActor();
            f.system().endAbility(f.handle(), true);
            assertTrue(
                    helper,
                    "taken down",
                    actor.isDestroyed()
                            && placed(helper) == live
                            && f.system().spawnedTargetActors().isEmpty());
            assertTrue(
                    helper,
                    "and deaf",
                    !f.system().isGenericConfirmBound() && !f.system().isGenericCancelBound());
            assertTrue(helper, "having handed back nothing", VALID.isEmpty() && CANCELLED.isEmpty());
        } finally {
            cleanUp(helper, f);
        }
        helper.succeed();
    }

    // ---- a class is a prefab ----------------------------------------------------------------------

    /**
     * What the class holds is what a spawn given nothing uses, and what a spawn is given wins — Unreal's CDO and its
     * {@code ExposeOnSpawn} pins: a radius whose class says three blocks takes the sheep beside it; the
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
            assertTrue(
                    helper,
                    "⭐ three blocks, as the class says: " + VALID.get(0).allActors(),
                    VALID.get(0).allActors().contains(beside));
            f.system().endAbility(f.handle(), false);

            values = Map.of("startLocation", TargetingLocation.of(f.body()), "radius", 0.5f);
            assertTrue(helper, "it starts again", f.system().tryActivateAbility(f.handle()));
            f.run().callCustomScriptEvent("aim", null);
            assertEq(helper, "answered again", 2, VALID.size());
            assertTrue(
                    helper,
                    "⭐ half a block, as the spawn said: " + VALID.get(1).allActors(),
                    !VALID.get(1).allActors().contains(beside));
        } finally {
            cleanUp(helper, f, beside);
        }
        helper.succeed();
    }

    /**
     * A class's spawn parameters are its root's {@code ExposeOnSpawn} fields, with the class's values — Unreal's
     * {@code CreatePinsForClass}: the base class's first, and nothing that is only a class default
     * ({@code ShouldProduceTargetDataOnServer} is {@code EditAnywhere} without it, as Unreal's is).
     */
    @GameTest(template = "empty", batch = NET)
    @PrefixGameTestTemplate(false)
    public static void aClassSpawnParametersAreItsExposedFields(GameTestHelper helper) {
        register();
        var parameters = SpawnParameters.of(RADIUS_THREE, ESAssets.server());
        List<String> names =
                parameters.stream().map(SpawnParameters.Parameter::name).toList();
        assertEq(
                helper,
                "the base's, then the radius's own",
                List.of("startLocation", "reticleClass", "reticleAoeScale", "filter", "debug", "radius"),
                names);
        assertEq(
                helper,
                "⭐ with the class's value on the pin",
                3f,
                parameters.get(names.indexOf("radius")).classDefault());
        assertTrue(helper, "a class default is not a pin", !names.contains("shouldProduceTargetDataOnServer"));
        helper.succeed();
    }

    /** Turns a body to look {@code yaw} / {@code pitch} degrees, head and all. */
    private static void look(Entity body, float yaw, float pitch) {
        body.setYRot(yaw);
        body.setXRot(pitch);
        body.setYHeadRot(yaw);
        if (body instanceof LivingEntity living) {
            living.yHeadRotO = yaw;
            living.yBodyRot = yaw;
        }
        body.yRotO = yaw;
        body.xRotO = pitch;
    }
}

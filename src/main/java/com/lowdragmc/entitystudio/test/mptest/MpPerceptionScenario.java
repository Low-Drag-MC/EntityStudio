package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.debug.PerceptionDebugSnapshot;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A watcher perceiving a player, watched from another machine</b> (doc 50 §6) — perception is the server's alone, and
 * what a client gets of it is the debugger's reading.
 *
 * <p>The watcher ({@link EsMpFixtures#WATCHER}, the perception example's brain on a body with no model) stands twelve
 * blocks along the stage looking south; the driver stands eight blocks behind it, then is put eight blocks in front.
 * The watching player stands off to its side, out of its cone, an operator so the debugger answers it.
 *
 * <p>What is checked:
 * <ul>
 *   <li>The server's copy sees the driver once in front, not before, and its script walks it to the driver.</li>
 *   <li>The watcher's client: its copy of the perception knows nothing, ever — it never listens.</li>
 *   <li>The debugger's reading of the server's copy reaches that client whole — its four senses and its level's, then the driver
 *       known by sight: the reading's codec runs only between two machines, never in a singleplayer world.</li>
 * </ul>
 *
 * <p>⚠️ Everything goes back in the teardown: the body, the operator, the driver's place and game mode.
 */
@LDLRegister(
        name = "es_mp_perception",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPerceptionScenario implements MPScenario {

    private static final String BODY = "es.mp.perception.body";
    private static final String ARRIVED = "es.mp.perception.arrived";
    /** Where the watcher stands, from the stage's origin: east, and how far it is to the driver either side. */
    private static final double ALONG = 12.0;

    private static final double APART = 8.0;
    /** Near enough: a move to a body ends within about a block and a half. */
    private static final double NEAR = 3.0;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ai", "replication")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixture prefabs on the server", sc -> EsMpFixtures.install());
        s.allClients("author them on each client too", b -> b.step("write", ctx -> EsMpFixtures.install()));

        s.server("the driver behind where the watcher will stand, the watching player off to its side", sc -> {
            ServerLevel level = sc.server().overworld();
            EsMpStage.stand(sc, ALONG + 10.0, -6.0, 90f);
            EsMpStage.place(sc.player(EsMpStage.DRIVER), level, EsMpStage.X + ALONG, EsMpStage.Z - APART, 0f);
            ServerPlayer watching = sc.player(EsMpStage.WATCHER);
            sc.server().getPlayerList().op(watching.getGameProfile());
        });
        s.server("the watcher, looking south", sc -> {
            ServerLevel level = sc.server().overworld();
            StudioLivingEntity body = ESEntities.STUDIO_LIVING.get().create(level);
            if (body == null) {
                throw new IllegalStateException("no studio_living");
            }
            body.moveTo(EsMpStage.X + ALONG, EsMpStage.Y, EsMpStage.Z, 0f, 0f);
            body.setYHeadRot(0f);
            body.setInvulnerable(true);
            level.addFreshEntity(body);
            body.setPrefabRef(EsMpFixtures.WATCHER);
            sc.put(BODY, body.getId());
        });
        s.serverWaitUntil("it stands, listening, with navigation built round it", sc -> {
            Entity body = body(sc);
            AIPerceptionComponent perception = serverPerception(sc);
            PerceptionSystem system = PerceptionSystem.existing(sc.server().overworld());
            NavigationSystem navigation = NavigationSystem.of(sc.server().overworld());
            return body != null
                    && body.onGround()
                    && perception != null
                    && system != null
                    && system.listener(perception) != null
                    && navigation.isSettled()
                    && navigation.section(body.getBlockX() >> 4, body.getBlockY() >> 4, body.getBlockZ() >> 4) != null;
        });
        // ⚠️ the driver, not "nothing": it sees 200 blocks, and a cow of the superflat's in its cone is seen too — its
        // script lets it be, but its perception has it
        s.server("behind it, the driver is not seen", sc -> {
            AIPerceptionComponent perception = serverPerception(sc);
            sc.check(
                    "the driver not seen yet: " + perception.getCurrentlyPerceivedActors(AISenses.SIGHT),
                    !perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(sc.player(EsMpStage.DRIVER)));
        });

        s.client(
                EsMpStage.WATCHER,
                "the watching player's copy, and the debugger's reading of the server's",
                b -> b.timeoutMs(20_000)
                        .waitUntil("its copy of the watcher", ctx -> clientPerception(ctx) != null)
                        .check(
                                "its copy knows nothing — perception is the server's",
                                ctx -> clientPerception(ctx).perceptualData().isEmpty())
                        .timeoutMs(20_000)
                        .waitUntil("the server's reading, its four senses", ctx -> {
                            PerceptionDebugSnapshot reading = reading(ctx);
                            return reading != null && reading.senses().size() == 4;
                        })
                        .check(
                                "sight 200 / 256 / 60°, hearing 16, damage, team; listening; the level's senses; the driver "
                                        + "not known",
                                ctx -> {
                                    PerceptionDebugSnapshot reading = reading(ctx);
                                    PerceptionDebugSnapshot.Sense sight =
                                            reading.senses().get(0);
                                    Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                                    ctx.log("the reading: " + reading);
                                    return sight.id().equals(AISenses.SIGHT)
                                            && sight.radius() == PerceptionExample.SIGHT_RADIUS
                                            && sight.loseRadius() == PerceptionExample.LOSE_SIGHT_RADIUS
                                            && sight.halfAngle() == 60f
                                            && reading.senses().get(1).radius() == 16f
                                            && reading.senses().get(2).id().equals(AISenses.DAMAGE)
                                            && reading.senses().get(3).id().equals(AISenses.TEAM)
                                            && reading.levelListeners() >= 1
                                            && reading.levelSenses().stream()
                                                    .anyMatch(line -> line.startsWith(AISenses.SIGHT))
                                            && driver != null
                                            && reading.known().stream()
                                                    .noneMatch(known -> known.entityId() == driver.getId());
                                }));

        s.server(
                "the driver in front of it",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.DRIVER),
                        sc.server().overworld(),
                        EsMpStage.X + ALONG,
                        EsMpStage.Z + APART,
                        180f));
        s.serverWaitUntil("seen", sc -> serverPerception(sc)
                .getCurrentlyPerceivedActors(AISenses.SIGHT)
                .contains(sc.player(EsMpStage.DRIVER)));
        s.serverWaitUntil("told by its script, its state tree Hunts them", sc -> {
            StateTreeComponent tree = ESEntityRuntime.find(body(sc), StateTreeComponent.class);
            return tree != null && tree.getActiveStateNames().contains("Hunt");
        });
        s.serverWaitUntil("and gone to", sc -> body(sc).distanceTo(sc.player(EsMpStage.DRIVER)) < NEAR);

        s.client(EsMpStage.WATCHER, "the reading has the driver, seen; the copy still knows nothing", b -> b.timeoutMs(
                        20_000)
                .waitUntil("the driver known by sight", ctx -> {
                    PerceptionDebugSnapshot reading = reading(ctx);
                    Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                    if (reading == null || driver == null) {
                        return false;
                    }
                    for (PerceptionDebugSnapshot.Known known : reading.known()) {
                        if (known.entityId() == driver.getId()
                                && known.stimuli().stream()
                                        .anyMatch(stimulus ->
                                                stimulus.sense().equals(AISenses.SIGHT) && stimulus.sensed())) {
                            ctx.log("known: " + known);
                            return true;
                        }
                    }
                    return false;
                })
                .check(
                        "its copy still knows nothing",
                        ctx -> clientPerception(ctx).perceptualData().isEmpty())
                .check("and its copy's state tree does not run — the server's does", ctx -> {
                    StateTreeComponent tree = clientTree(ctx);
                    return tree != null
                            && !tree.isRunning()
                            && tree.getActiveStateNames().isEmpty();
                }));

        s.teardownServer("take the watcher away, the operator back, the driver home", sc -> {
            Entity body = body(sc);
            if (body != null) {
                body.discard();
            }
            sc.server().getPlayerList().deop(sc.player(EsMpStage.WATCHER).getGameProfile());
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
        s.teardownAllClients("let go of the reading", b -> b.step("reset", ctx -> DebugReceiver.reset()));
    }

    @Nullable
    private static Entity body(ServerContext sc) {
        Integer id = sc.get(BODY);
        return id == null ? null : sc.server().overworld().getEntity(id);
    }

    @Nullable
    private static AIPerceptionComponent serverPerception(ServerContext sc) {
        Entity body = body(sc);
        return body == null ? null : ESEntityRuntime.find(body, AIPerceptionComponent.class);
    }

    /** This client's copy of the watcher's state tree. */
    @Nullable
    private static StateTreeComponent clientTree(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity body && EsMpFixtures.WATCHER.equals(body.prefabRef())) {
                return ESEntityRuntime.find(body, StateTreeComponent.class);
            }
        }
        return null;
    }

    /** This client's copy of the watcher's perception. */
    @Nullable
    private static AIPerceptionComponent clientPerception(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity body && EsMpFixtures.WATCHER.equals(body.prefabRef())) {
                return ESEntityRuntime.find(body, AIPerceptionComponent.class);
            }
        }
        return null;
    }

    /**
     * The newest reading of the server's copy — asked for again every call, as a debugger asks every frame it draws.
     */
    @Nullable
    private static PerceptionDebugSnapshot reading(TestContext ctx) {
        AIPerceptionComponent perception = clientPerception(ctx);
        if (perception == null) {
            return null;
        }
        ComponentAddress address = ComponentAddress.of(perception);
        DebugReceiver.want(address);
        ComponentReport report = DebugReceiver.latest(address);
        // what has arrived, said when it changes: a reading that never comes says nothing else
        String arrived = DebugReceiver.refused()
                ? "refused"
                : report == null
                        ? "nothing for " + address
                        : !report.found()
                                ? "not found"
                                : "readings " + report.readings().keySet();
        if (!arrived.equals(ctx.get(ARRIVED))) {
            ctx.put(ARRIVED, arrived);
            ctx.log("the debugger: " + arrived);
        }
        return report == null ? null : report.get(PerceptionReading.INSTANCE);
    }
}

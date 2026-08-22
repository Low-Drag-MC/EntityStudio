package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A player moved by EntityStudio instead of by vanilla.</b>
 *
 * <p>Doc 21's milestone, and the half no GameTest can reach. A GameTest can hand a
 * {@code ServerPrediction} a batch and watch the server simulate it; what it cannot do is press a
 * key, because the only thing that ever sets {@code MoveFlags.JUMP} in production is a key held on
 * this machine, sampled by {@code PlayerInputSampler}, produced by a component inside the mover's
 * own tick, sent upstream, and applied on the other side of a connection. Every step of that is
 * client-only or wire-only.
 *
 * <p>It is also the scenario where <b>two things moving one body</b> would show up. That failure
 * throws nothing and logs nothing — it presents as a player travelling at roughly twice the speed
 * they are animating at — so the check for it is arithmetic rather than a look: the distance covered
 * against what the mover's own velocity says it should have been.
 *
 * <p><b>Everything is put back in teardown.</b> This scenario suppresses vanilla movement for the
 * shared world's only player. A run that failed halfway and left the mount on would hand every
 * scenario after it a player who cannot walk, and the failure would have this file's name nowhere
 * in it.
 */
@LDLRegisterClient(name = "es_player", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerScenario implements UIScenario {

    private static final String START_X = "es.player_start_x";
    private static final String START_Z = "es.player_start_z";
    private static final String START_MS = "es.player_start_ms";
    private static final String TRAVELLED = "es.player_travelled";
    private static final String AVERAGE = "es.player_average";
    private static final String MOUNT = "control";

    /** Long enough to reach a steady speed and cover ground worth measuring. */
    private static final int WALK_MS = 2000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("author the prefab that drives a player", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB,
                                EsFixtures.createPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // Survival, on the ground, not flying: creative flight is a separate vanilla integrator and
        // it is one of the things isControlledCamera gates, so a flying player would be measuring
        // the wrong thing whichever way the result came out.
        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player on solid ground facing +Z", sc -> {
                    ServerPlayer player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .settleMs(600);

        s.group("vanilla owns the player until something says otherwise", g -> g
                .check("no mover, nothing driving", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    return player != null && ESEntityInstances.drivingMover(player) == null;
                }));

        s.server("mount the prefab on the player", sc -> {
            String prefab = sc.get(EsFixtures.PLAYER_PREFAB);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @s " + MOUNT + " \"" + prefab + "\" MODIFY");
        });

        s.group("the client takes the controls", g -> g
                .timeoutMs(15_000)
                .waitUntil("the mount reaches the client and builds a tree",
                        ctx -> clientMover(ctx) != null)
                // the sampler decides this, once a tick, by asking what is mounted — so this is also
                // the assertion that the client noticed at all
                .timeoutMs(10_000)
                .waitUntil("and this client's copy starts predicting",
                        ctx -> clientMover(ctx) != null
                                && clientMover(ctx).role() == MovementRole.AUTONOMOUS)
                .checkServer("the server has a mover for the player", sc ->
                        serverMover(sc) != null));

        s.group("holding forward walks", g -> {
            g.step("record where the player started", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(START_X, player == null ? Double.NaN : player.getX());
                ctx.put(START_Z, player == null ? Double.NaN : player.getZ());
                ctx.put(START_MS, System.currentTimeMillis());
            });
            // The settle belongs to THIS step, because a scenario's settle runs AFTER the step
            // body rather than before it. Put on the assertion instead, the assertion fires one
            // tick after the key goes down and measures a tenth of a block — which is a real
            // measurement of nothing, and reads exactly like movement not working.
            g.settleMs(WALK_MS).step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    player.input = new HeldForward();
                }
            });
            g.step("measure the walk", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double travelled = player == null ? 0 : Math.hypot(
                        player.getX() - ctx.<Double>get(START_X),
                        player.getZ() - ctx.<Double>get(START_Z));
                double seconds = (System.currentTimeMillis() - ctx.<Long>get(START_MS)) / 1000.0;
                ctx.put(TRAVELLED, travelled);
                ctx.put(AVERAGE, travelled / Math.max(0.001, seconds));
                ctx.log("travelled " + travelled + " blocks in " + seconds + " s");
            });

            g.check("the player moved", ctx -> ctx.<Double>get(TRAVELLED) > 3.0);

            // The one that catches two integrators. That failure throws nothing: it presents as a
            // body travelling at roughly twice the speed it animates at, so the check is the
            // measured average against what the mover itself says its ceiling is.
            g.check("and at the speed its own mover says, not twice it", ctx -> {
                MovementComponent mover = clientMover(ctx);
                if (mover == null) {
                    return false;
                }
                double ceiling = mover.settings().maxWalkSpeed * 1.35;   // sprint headroom
                ctx.log("average " + ctx.<Double>get(AVERAGE) + " b/s against a ceiling of "
                        + ceiling + ", mover reports " + mover.horizontalSpeed());
                return ctx.<Double>get(AVERAGE) < ceiling;
            });

            g.check("the mover reports a real speed", ctx -> {
                MovementComponent mover = clientMover(ctx);
                return mover != null && mover.horizontalSpeed() > 1f;
            });

            // The server is not being told where the player is any more — it is simulating from the
            // requests. If the uplink were not arriving, the server's copy would stand where it
            // started while this client walked away, and every client-side check above would still
            // pass.
            g.checkServer("the server simulated the same walk", sc -> {
                ServerPlayer player = sc.player();
                MovementComponent mover = serverMover(sc);
                sc.log("server at " + player.position() + ", mover speed "
                        + (mover == null ? "none" : mover.horizontalSpeed())
                        + ", driven=" + (mover != null && mover.isDriven())
                        + ", backlog=" + (mover == null || !mover.isDriven() ? "-"
                                : mover.prediction().backlog()));
                return mover != null && mover.horizontalSpeed() > 1f;
            });
            // A queue exists only because a message arrived, and nothing on the server ever fills a
            // PlayerInputComponent in — so this is the assertion that the uplink is what moved the
            // server's copy, rather than something local that happens to look the same.
            g.checkServer("because a request arrived, not because the server guessed", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && mover.isDriven();
            });
            // Ahead of the server by a tick or two and no more. A standing backlog is the fault
            // ServerPrediction's credit exists to prevent, and it is invisible from the client: the
            // path stays perfectly right and happens permanently late.
            g.checkServer("with nothing piling up", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && mover.isDriven() && mover.prediction().backlog() <= 1;
            });
            g.check("and the two ends agree about where it is", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var server = ctx.mc().getSingleplayerServer();
                if (player == null || server == null) {
                    return false;
                }
                ServerPlayer mirror = server.getPlayerList().getPlayer(player.getUUID());
                if (mirror == null) {
                    return false;
                }
                double apart = Math.hypot(mirror.getX() - player.getX(),
                        mirror.getZ() - player.getZ());
                ctx.log("client and server " + apart + " blocks apart");
                // one tick of walking is 0.216 blocks; a predicting client is a tick or two ahead
                return apart < 1.0;
            });
            g.screenshot("90_player_walking");
        });

        s.group("letting go stops it", g -> {
            g.step("release everything", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    player.input = new KeyboardInput(ctx.mc().options);
                }
            });
            g.timeoutMs(10_000).waitUntil("the speed comes back down", ctx -> {
                MovementComponent mover = clientMover(ctx);
                return mover != null && mover.horizontalSpeed() < 0.5f;
            }).screenshot("91_player_stopped");
        });

        s.group("taking the prefab off gives the player back to vanilla", g -> {
            g.server("unmount", sc -> sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es unmount @s " + MOUNT));
            g.timeoutMs(15_000).waitUntil("the client drops the mover",
                    ctx -> clientMover(ctx) == null);
            g.settleMs(600).check("and vanilla is moving the body again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null
                        && !com.lowdragmc.entitystudio.runtime.movement.DrivenEntities
                                .isDriven(player);
            });
        });

        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null && !(player.input instanceof KeyboardInput)) {
                player.input = new KeyboardInput(ctx.mc().options);
            }
        });
        s.teardownServer("and take the mount off whatever happened above", sc -> {
            var source = sc.player().createCommandSourceStack()
                    .withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    /** W, and nothing else. {@code tick} is where vanilla samples the keyboard. */
    private static final class HeldForward extends Input {
        @Override
        public void tick(boolean isSneaking, float sneakingSpeedMultiplier) {
            up = true;
            down = false;
            left = false;
            right = false;
            forwardImpulse = 1f;
            leftImpulse = 0f;
            jumping = false;
            shiftKeyDown = false;
        }
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityInstances.drivingMover(player);
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityInstances.drivingMover(sc.player());
    }
}

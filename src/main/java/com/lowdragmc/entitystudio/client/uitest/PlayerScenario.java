package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A player moved by EntityStudio instead of by vanilla.</b>
 *
 * <p>Doc 21's milestone, and the half no GameTest can reach. A GameTest can hand a
 * {@code ServerPrediction} a batch and watch the server simulate it; what it cannot do is press a
 * key, because the only thing that ever sets {@code MoveFlags.JUMP} in production is a key read by
 * {@code ClientKeys} on this machine, turned into an action by {@code ESInputRuntime}, turned into a
 * request by the prefab's script inside the mover's own tick, sent upstream, and applied on the
 * other side of a connection. Every step of that is client-only or wire-only.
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
@LDLRegisterClient(
        name = "es_player",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerScenario implements UIScenario {

    private static final String START_X = "es.player_start_x";
    private static final String START_Z = "es.player_start_z";
    private static final String START_MS = "es.player_start_ms";
    private static final String TRAVELLED = "es.player_travelled";
    private static final String AVERAGE = "es.player_average";
    private static final String MOUNT = "control";
    private static final String CAMERA_YAW = "es.player_camera_yaw";
    private static final String TRAVEL_YAW = "es.player_travel_yaw";
    private static final String TRAVEL_DIRECTION = "es.player_direction";
    private static final String YAW_BEFORE = "es.player_yaw_before";
    private static final String TURNED_BY_PREFAB = "es.player_turned_prefab";
    private static final String TURNED_BY_VANILLA = "es.player_turned_vanilla";

    /** Enough frames for the shove to be evaluated and applied, whichever side of one it landed. */
    private static final int MOUSE_MS = 400;

    /** Long enough to reach a steady speed and cover ground worth measuring. */
    private static final int WALK_MS = 2000;

    /** Shorter than a walk: a strafe is measured as a direction, and it reaches one in half a second. */
    private static final int STRAFE_MS = 1200;

    private static final String UPRIGHT_SPEED = "uprightSpeed";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "author the prefab that drives a player",
                        ctx -> ctx.log("prefab " + ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab())))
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

        s.group(
                "vanilla owns the player until something says otherwise",
                g -> g.check("no mover, nothing driving", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    return player != null && ESEntityRuntime.drivingMover(player) == null;
                }));

        s.server("mount the prefab on the player", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PLAYER_PREFAB);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + prefab + " control");
        });

        s.group("the client takes the controls", g -> g.timeoutMs(15_000)
                .waitUntil("the mount reaches the client and builds a tree", ctx -> clientMover(ctx) != null)
                // the sampler decides this, once a tick, by asking what is mounted — so this is also
                // the assertion that the client noticed at all
                .timeoutMs(10_000)
                .waitUntil(
                        "and this client's copy starts predicting",
                        ctx -> clientMover(ctx) != null && clientMover(ctx).role() == MovementRole.AUTONOMOUS)
                .checkServer("the server has a mover for the player", sc -> serverMover(sc) != null)
                // ⚠️ The keys are bound because a component on the tree said so, and this is the only
                // assertion anywhere that the declaration reaches the stack. Everything below it
                // measures movement, and movement stops the moment this stops — so a broken
                // reconciler presents as "the character does not walk", with the fault four layers
                // from where it would be looked for.
                .timeoutMs(10_000)
                .waitUntil("and the context the prefab declares is pushed", ctx -> {
                    String ref = EsFixtures.playerContextRef();
                    return !ref.isEmpty() && ESInputRuntime.get().isPushed(ref);
                })
                .check("exactly once, because the reconciler pushes on a change and not per tick", ctx -> {
                    int count = ESInputRuntime.get().pushCount(EsFixtures.playerContextRef());
                    ctx.log("push count " + count);
                    // ⚠️ A reconciler that pushed every tick would still work — the stack is
                    // counted, so the bindings would be right — and would climb by twenty a
                    // second for as long as the world is open. Nothing else would ever say so.
                    return count == 1;
                }));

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
                    HeldKeys.forward(player);
                }
            });
            g.step("measure the walk", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double travelled = player == null
                        ? 0
                        : Math.hypot(
                                player.getX() - ctx.<Double>get(START_X), player.getZ() - ctx.<Double>get(START_Z));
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
                var character = mover.settings().characterMovement();
                double walk = character == null ? 0 : character.maxSpeed;
                double ceiling = walk * 1.35; // sprint headroom
                ctx.log("average " + ctx.<Double>get(AVERAGE) + " b/s against a ceiling of " + ceiling
                        + ", mover reports " + mover.horizontalSpeed());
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
                        + ", backlog="
                        + (mover == null || !mover.isDriven()
                                ? "-"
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
            //
            // ⚠️ A WAIT, not a single sample, and the difference is the whole meaning of the check.
            // The backlog is a jittery quantity — the client and the server tick on two threads, so
            // the client is routinely a tick or two ahead of the moment the assertion happens to
            // read. What is being asserted is that it comes back down, which a standing backlog does only as
            // fast as ServerPrediction catches up on it (a tenth faster, TARGET_BACKLOG). Sampling once
            // measured thread scheduling and reported it as a movement fault.
            g.timeoutMs(10_000).waitUntil("with nothing piling up", ctx -> {
                var server = ctx.mc().getSingleplayerServer();
                LocalPlayer player = ctx.mc().player;
                if (server == null || player == null) {
                    return false;
                }
                ServerPlayer mirror = server.getPlayerList().getPlayer(player.getUUID());
                MovementComponent mover = mirror == null ? null : ESEntityRuntime.drivingMover(mirror);
                return mover != null && mover.isDriven() && mover.prediction().backlog() <= 1;
            });
            g.timeoutMs(10_000).waitUntil("and the two ends agree about where it is", ctx -> {
                LocalPlayer player = ctx.mc().player;
                var server = ctx.mc().getSingleplayerServer();
                if (player == null || server == null) {
                    return false;
                }
                ServerPlayer mirror = server.getPlayerList().getPlayer(player.getUUID());
                if (mirror == null) {
                    return false;
                }
                double apart = Math.hypot(mirror.getX() - player.getX(), mirror.getZ() - player.getZ());
                ctx.log("client and server " + apart + " blocks apart");
                // one tick of walking is 0.216 blocks; a predicting client is a tick or two ahead,
                // and this waits for it to be so rather than asserting it already was
                return apart < 1.0;
            });
            g.screenshot("90_player_walking");
        });

        // ---- the body and the look, which are two angles as soon as anything strafes ----
        //
        // Holding W proves nothing about them: forward is measured in the camera's frame, so the
        // direction of travel and the look direction are the same number and every arrangement of
        // the two agrees. Holding A is where they come apart, and it is the whole of what
        // PlayerInputComponent.orientRotationToMovement decides.

        strafe(s, "welded to the camera", false, "92_player_strafing", g -> {
            g.check("the body stayed on the camera", ctx -> {
                MovementComponent mover = clientMover(ctx);
                LocalPlayer player = ctx.mc().player;
                if (mover == null || player == null) {
                    return false;
                }
                float off = Mth.wrapDegrees(mover.yaw() - ctx.<Float>get(CAMERA_YAW));
                ctx.log("body " + mover.yaw() + " against a camera at " + ctx.<Float>get(CAMERA_YAW));
                return Math.abs(off) < 2f;
            });
            // and the angle between the two, which is the strafe axis a 2D locomotion blend space is
            // driven by. With the body pinned to its travel direction this is always zero and the
            // sideways half of every blend space in the project is unreachable — which is not a
            // rendering detail, it is the reason orientRotationToMovement is a field at all.
            g.check("so the travel is a right angle away from the facing, which is the strafe axis", ctx -> {
                float direction = ctx.get(TRAVEL_DIRECTION);
                ctx.log("direction " + direction + " degrees off the body");
                return Math.abs(Math.abs(direction) - 90f) < 15f;
            });
        });

        strafe(
                s,
                "free to face where it goes",
                true,
                "93_player_strafe_free",
                g -> g.check("the body turned to face the travel instead", ctx -> {
                    float direction = ctx.get(TRAVEL_DIRECTION);
                    ctx.log("direction " + direction + " degrees off the body");
                    return Math.abs(direction) < 15f;
                }));

        s.group("letting go stops it", g -> {
            g.step("release everything", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil("the speed comes back down", ctx -> {
                        MovementComponent mover = clientMover(ctx);
                        return mover != null && mover.horizontalSpeed() < 0.5f;
                    })
                    .screenshot("91_player_stopped");
        });

        // ⚠️ Vanilla's sprint is a state that holds, not a key being held (LocalPlayer.aiStep): Ctrl
        // starts it and it runs on after Ctrl comes up, letting go of W ends it, and a double tap of
        // W starts it with no Ctrl at all. It was the key held while moving — asked to be made
        // vanilla's as "按原版规则做". The rules are SprintRulesTest's; this is the keys reaching them,
        // on both ends.
        s.group("vanilla's sprint: it holds after Ctrl, ends with W, and starts on a double tap", g -> {
            g.step("walk, and hold Ctrl", ctx -> {
                HeldKeys.forward(ctx.mc().player);
                HeldKeys.sprint(true);
            });
            g.settleMs(300).step("walking with Ctrl down", ctx -> {});
            g.step("let go of Ctrl", ctx -> HeldKeys.sprint(false));
            g.settleMs(600).step("walking on with Ctrl up", ctx -> {});
            g.check("still sprinting, Ctrl long up", ctx -> sprinting(clientMover(ctx)));
            // ⚠️ A wait, not a one-shot read: the server learns the sprint from the client's next movement request, and
            // under four shards at once (2026-10-02) it had not yet when the client's check passed
            g.timeoutMs(3_000).waitUntilServer("and the server agrees", sc -> sprinting(serverMover(sc)));
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(2_000).waitUntil("which ends it", ctx -> !sprinting(clientMover(ctx)));

            HeldKeys.doubleTapForward(g, "double-tap W");
            g.timeoutMs(2_000).waitUntil("and a double tap of W starts it again", ctx -> sprinting(clientMover(ctx)));
            g.settleMs(300).step("run on it", ctx -> {});
            g.checkServer("the server agrees", sc -> sprinting(serverMover(sc)));
            g.step("release everything", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("and it comes to a stop", ctx -> {
                MovementComponent mover = clientMover(ctx);
                return mover != null && mover.horizontalSpeed() < 0.5f;
            });
        });

        // ⚠️ The one key here vanilla has no binding for. Everything above it is the same five keys
        // doing the same five things vanilla's own would; this one moves nothing unless the whole
        // chain carries it and the server decodes it.
        //
        // The chain: a raw key → an action with a Hold trigger → the script's Set Character Input
        // (Prone) → the character block's Prone button → the request → CharacterMoveBlock's stance →
        // WalkingMode's speed. A button a feature declares in a block of its own takes the same path
        // from the script on (PlayerScriptGameTest.aBlockAnotherFeatureDeclaredReachesTheSolver).
        s.group("a key vanilla does not have: hold C to go prone", g -> {
            g.step("walk first, so there is a speed to compare against", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forward(player);
                }
            });
            g.settleMs(WALK_MS).step("record the upright speed", ctx -> {
                MovementComponent mover = clientMover(ctx);
                ctx.put(UPRIGHT_SPEED, mover == null ? 0f : mover.horizontalSpeed());
                ctx.log("upright at " + ctx.<Float>get(UPRIGHT_SPEED) + " b/s");
            });
            g.check("it was walking to begin with", ctx -> ctx.<Float>get(UPRIGHT_SPEED) > 1f);

            g.step("and now hold C as well", ctx -> HeldKeys.raw("key.keyboard.c"));
            // ⚠️ Longer than the trigger's hold time, and by a margin. The action is authored with a
            // 0.3 s Hold, so a settle that merely matches it measures the tick it fires on — which
            // is one tick of a stance that has not reached the speed yet.
            g.timeoutMs(15_000).waitUntil("the stance arrives", ctx -> {
                MovementComponent mover = clientMover(ctx);
                var stance = mover == null
                        ? null
                        : mover.state().peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
                return stance != null && stance.prone;
            });

            g.check("and it is crawling, not walking", ctx -> {
                MovementComponent mover = clientMover(ctx);
                float now = mover == null ? 0f : mover.horizontalSpeed();
                float before = ctx.get(UPRIGHT_SPEED);
                ctx.log("upright " + before + " b/s, prone " + now + " b/s");
                // authored at 0.15 of the walk speed; anything under half says the stance reached
                // the mode rather than merely reaching the state
                return now < before * 0.5f && now > 0f;
            });

            // ⚠️ An idle step of its own: the server only learns about the stance from the next
            // movement request, and the settle that used to buy that time was written on the
            // assertion above — where it idled once the answer was already in.
            g.settleMs(WALK_MS).step("let the request reach the server", ctx -> {});

            // ⚠️ The half that could not be faked locally. The script runs on THIS client and
            // nowhere else; the server only ever sees the request. So a server that agrees the body
            // is prone is a server that decoded a bit it was told about — which is the whole claim.
            g.checkServer("and the server agrees, from the request alone", sc -> {
                MovementComponent mover = serverMover(sc);
                var stance = mover == null
                        ? null
                        : mover.state().peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
                sc.log("server stance prone=" + (stance != null && stance.prone) + ", speed "
                        + (mover == null ? "none" : mover.horizontalSpeed()));
                return stance != null && stance.prone;
            });
            g.screenshot("92_player_prone");

            g.step("stand back up", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.timeoutMs(10_000).waitUntil("and the stance goes away when the key does", ctx -> {
                MovementComponent mover = clientMover(ctx);
                var stance = mover == null
                        ? null
                        : mover.state().peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
                return stance == null || !stance.prone;
            });
        });

        // ⚠️ THE scenario for the mouse, and the only automated thing anywhere that touches it. The
        // camera path is client-only and none of it goes through a key: MouseHandler.turnPlayer is
        // private, its input is two private fields a GLFW callback fills, and the one time this
        // broke it broke as a client crash on startup — "Scanned 0 target(s)", from a mixin target
        // naming the declaring class instead of the receiver's.
        //
        // Three questions, each isolating a different failure:
        //
        //   1. Look pinned to zero, the mouse shoved hard   → the camera must NOT move. Vanilla's
        //      turn is suppressed because a BINDING mentions the mouse, not because the value
        //      happened to be interesting — which is what consumesMouse() promises and what a
        //      prefab whose author has not written a look handler depends on.
        //   2. the pin removed, shoved again                → the camera MUST move. Given (1), the
        //      only thing left that could have moved it is ClientMouse → es_look → the FRAME entry
        //      → Add Control Rotation.
        //   3. in the group below, once the prefab is off   → it moves again, by the SAME amount.
        //
        // ⚠️⚠️ FIRST PERSON, and that is load-bearing rather than tidy. The frame pass skips a
        // component whose kind says WHEN_DRAWN while nothing has drawn the owner — and Minecraft
        // draws no local player in first person, nor does ESMountRenderer, so nothing calls
        // noteDrawn() for the tree of the person holding the mouse. player_input shipped on the
        // default for a round and looking around worked in third person and did nothing at all in
        // first. Run from the third-person camera the groups above leave behind, every check here
        // passes against that bug.
        s.group("the mouse: while the prefab is on, the prefab decides where the camera goes", g -> {
            g.settleMs(MOUSE_MS).step("first person, hands off the keys, Look pinned to nothing", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return;
                }
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                // releases first: it clears every override, and the pin has to survive it
                HeldKeys.release(player);
                ClientKeys.hold(KeySpec.axis(KeyCatalogue.MOUSE_X), 0f);
                ClientKeys.hold(KeySpec.axis(KeyCatalogue.MOUSE_Y), 0f);
            });
            // the predicate the mixin asks, asserted directly — everything below is about what it
            // causes, and a false here would make all of it measure the ordinary game
            g.check("the prefab is claiming the mouse", ctx -> ESInputRuntime.get()
                    .consumesMouse());

            g.settleMs(MOUSE_MS).step("shove the mouse", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return;
                }
                ctx.put(YAW_BEFORE, player.getYRot());
                SyntheticMouse.move(SyntheticMouse.NUDGE, 0);
            });
            g.check("and the camera stood still, because vanilla no longer turns it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return false;
                }
                float moved = Mth.wrapDegrees(player.getYRot() - ctx.<Float>get(YAW_BEFORE));
                ctx.log("camera moved " + moved + " degrees with Look pinned to zero");
                return Math.abs(moved) < 0.05f;
            });

            g.settleMs(MOUSE_MS).step("unpin Look and shove it again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return;
                }
                ClientKeys.clearOverrides();
                ctx.put(YAW_BEFORE, player.getYRot());
                SyntheticMouse.move(SyntheticMouse.NUDGE, 0);
            });
            g.step("record how far the prefab turned it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                float moved = player == null ? 0f : Mth.wrapDegrees(player.getYRot() - ctx.<Float>get(YAW_BEFORE));
                ctx.put(TURNED_BY_PREFAB, moved);
                ctx.log("the prefab turned the camera " + moved + " degrees");
            });
            g.check(
                    "the prefab turned the camera, from the mouse, on the frame clock",
                    ctx -> Math.abs(ctx.<Float>get(TURNED_BY_PREFAB)) > 1f);
            g.screenshot("94_player_mouse");
        });

        s.group("taking the prefab off gives the player back to vanilla", g -> {
            g.server("unmount", sc -> sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s " + MOUNT));
            g.timeoutMs(15_000).waitUntil("the client drops the mover", ctx -> clientMover(ctx) == null);
            // ⚠️ …and the keys go with it. A context left pushed after its prefab is gone is a leak
            // with teeth: it keeps claiming its keys, so the next prefab's lower-priority bindings
            // for the same keys are masked out and simply never fire. Nothing throws, nothing logs,
            // and the symptom arrives in whatever is mounted next.
            g.timeoutMs(10_000).waitUntil("and the context it pushed is released", ctx -> {
                String ref = EsFixtures.playerContextRef();
                return !ref.isEmpty()
                        && !ESInputRuntime.get().isPushed(ref)
                        && ESInputRuntime.get().pushCount(ref) == 0;
            });
            g.settleMs(600).check("and vanilla is moving the body again", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && !com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(player);
            });

            // ⚠️ …and the camera with it. The suppression is decided when the binding list is
            // rebuilt, so a context that popped without a rebuild would leave consumesMouse() true
            // for ever — a player with no prefab whose mouse does nothing, which nothing else here
            // would notice.
            g.timeoutMs(10_000).waitUntil("and the mouse goes back to vanilla", ctx -> !ESInputRuntime.get()
                    .consumesMouse());
            g.settleMs(MOUSE_MS).step("shove the mouse with nothing mounted", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player == null) {
                    return;
                }
                ctx.put(YAW_BEFORE, player.getYRot());
                SyntheticMouse.move(SyntheticMouse.NUDGE, 0);
            });
            g.step("record how far vanilla turned it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                float moved = player == null ? 0f : Mth.wrapDegrees(player.getYRot() - ctx.<Float>get(YAW_BEFORE));
                ctx.put(TURNED_BY_VANILLA, moved);
                ctx.log("vanilla turned the camera " + moved + " degrees");
            });
            g.check(
                    "vanilla turns the player again — the predicate is about the binding, and there "
                            + "is no longer one",
                    ctx -> Math.abs(ctx.<Float>get(TURNED_BY_VANILLA)) > 1f);

            // ⚠️⚠️ The claim ClientMouse is written under, and the only place it is checked: what
            // the wrap takes is the number vanilla was ABOUT TO TURN BY, in vanilla's units, so a
            // script wiring Look straight into Add Control Rotation is bit-identical to no prefab
            // at all. A scale error anywhere along that chain — degrees where the units are
            // degrees × 20/3, a missing 0.15, a per-frame delta multiplied by dt — comes out here
            // as a ratio that is not one and NOWHERE ELSE: on its own, each half is a camera that
            // turns, and the difference reads as "the sensitivity feels off".
            g.check("and by the same amount the prefab did, because a pass-through changes nothing", ctx -> {
                float ours = ctx.get(TURNED_BY_PREFAB);
                float theirs = ctx.get(TURNED_BY_VANILLA);
                ctx.log("prefab turned " + ours + " degrees, vanilla " + theirs);
                return Math.abs(ours - theirs) < 0.1f;
            });
        });

        s.teardown("give the keyboard and the camera back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
            ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        });
        s.teardownServer("and take the mount off whatever happened above", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    /**
     * One strafe run under one orientation policy, with the checks every one of them shares.
     *
     * <p>Written as a helper because the two runs differ in exactly one flag and everything else
     * about them is setup: {@code orientRotationToMovement} is the single knob — Unreal's
     * {@code bOrientRotationToMovement} — and a test that spelled both runs out in full would be
     * inviting somebody to change one and not the other.
     *
     * <p><b>The flag is set on this client only, and that is the claim.</b> It is the input
     * component's, and what it decides travels in the request as an orientation intent; the server
     * replays the intent and never reads the flag. It used to be a setting both ends applied, and
     * this helper had to set it on the server as well or the two would predict different rules.
     *
     * <p>What is measured is the <b>velocity</b>, not a displacement. A displacement says nothing
     * when the ground happens to slope or something is in the way, and the quantity under test is a
     * direction rather than a distance.
     */
    private static void strafe(
            ScenarioBuilder s,
            String what,
            boolean orientToMovement,
            String screenshot,
            java.util.function.Consumer<ScenarioBuilder> extra) {
        s.group("strafing, " + what, g -> {
            g.step("stop, and face " + (orientToMovement ? "the travel" : "the camera") + " on this client", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
                MovementComponent mover = clientMover(ctx);
                PlayerInputComponent input = mover == null || mover.owner() == null
                        ? null
                        : mover.owner().getComponentInChildren(PlayerInputComponent.class);
                if (input != null) {
                    input.setOrientRotationToMovement(orientToMovement);
                }
                // and get behind the body, or the screenshot below is a picture of grass. The
                // subject here is the player's own model, which the first-person camera does not
                // draw at all — a shot that shows nothing is worse than no shot, because it goes in
                // the report looking like evidence.
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            g.server("square the player up on the server", sc -> {
                // square on, facing +Z, so the numbers below are readable rather than merely relative
                ServerPlayer player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                player.setDeltaMovement(0, 0, 0);
            });
            g.settleMs(STRAFE_MS).step("hold A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.left(player);
                }
            });
            g.step("measure which way it is going and which way it is pointing", ctx -> {
                MovementComponent mover = clientMover(ctx);
                LocalPlayer player = ctx.mc().player;
                Vector3f velocity = mover == null ? new Vector3f() : mover.velocity(new Vector3f());
                float travel = Orientation.yawOf(velocity.x, velocity.z);
                ctx.put(CAMERA_YAW, player == null ? 0f : player.getYRot());
                ctx.put(TRAVEL_YAW, travel);
                ctx.put(TRAVEL_DIRECTION, Mth.wrapDegrees(travel - (mover == null ? 0f : mover.yaw())));
                ctx.log("velocity " + velocity + " → travelling at " + travel
                        + ", body at " + (mover == null ? "none" : mover.yaw())
                        + ", camera at " + ctx.<Float>get(CAMERA_YAW));
            });

            g.check("it is actually strafing, or none of this measures anything", ctx -> {
                MovementComponent mover = clientMover(ctx);
                if (mover == null || mover.horizontalSpeed() < 1f) {
                    return false;
                }
                // the travel direction is a right angle off the camera whatever the body does —
                // that is what pressing A means, under either orientation policy
                float off = Mth.wrapDegrees(ctx.<Float>get(TRAVEL_YAW) - ctx.<Float>get(CAMERA_YAW));
                return Math.abs(Math.abs(off) - 90f) < 20f;
            });

            // The one that says the number the world draws is the number the code holds. yBodyRot is
            // what LivingEntityRenderer turns the model by and what ESMountRenderer turns a mount by;
            // if the two ever disagreed, the animation would be right and every query wrong, which is
            // precisely the failure this milestone exists to make impossible.
            g.check("and the angle the world is drawn at is the angle the mover holds", ctx -> {
                MovementComponent mover = clientMover(ctx);
                LocalPlayer player = ctx.mc().player;
                if (mover == null || player == null) {
                    return false;
                }
                ctx.log("yBodyRot " + player.yBodyRot + " against mover " + mover.yaw());
                return Math.abs(Mth.wrapDegrees(player.yBodyRot - mover.yaw())) < 1e-2f;
            });

            // Both ends simulate the facing from the same recorded moves. They are not told it here —
            // this is one machine and the predicting copy refuses broadcasts — so agreement is
            // evidence that the rule is deterministic across the two, which is what a correction
            // would otherwise be firing about every tick.
            g.checkServer("and the server reached the same body angle from the same requests", sc -> {
                MovementComponent mover = serverMover(sc);
                if (mover == null) {
                    return false;
                }
                sc.log("server body " + mover.yaw() + ", speed " + mover.horizontalSpeed());
                return mover.horizontalSpeed() > 1f;
            });
            g.check("to within a tick of turning", ctx -> {
                MovementComponent mover = clientMover(ctx);
                var server = ctx.mc().getSingleplayerServer();
                LocalPlayer player = ctx.mc().player;
                if (mover == null || server == null || player == null) {
                    return false;
                }
                ServerPlayer mirror = server.getPlayerList().getPlayer(player.getUUID());
                MovementComponent theirs = mirror == null ? null : ESEntityRuntime.drivingMover(mirror);
                if (theirs == null) {
                    return false;
                }
                float apart = Mth.wrapDegrees(theirs.yaw() - mover.yaw());
                ctx.log("client body " + mover.yaw() + ", server body " + theirs.yaw() + ", " + apart
                        + " degrees apart");
                return Math.abs(apart) < 30f;
            });

            extra.accept(g);
            g.screenshot(screenshot);
        });
    }

    @Nullable
    private static MovementComponent clientMover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityRuntime.drivingMover(sc.player());
    }

    private static boolean sprinting(@Nullable MovementComponent mover) {
        return mover instanceof com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView legs
                && legs.isSprinting();
    }
}

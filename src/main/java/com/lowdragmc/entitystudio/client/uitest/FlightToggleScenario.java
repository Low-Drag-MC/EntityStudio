package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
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
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Creative flight belongs to the prefab now, not to the player</b> — doc 28 §4.
 *
 * <p>The double tap on jump used to live in {@code LocalPlayer.aiStep}: it ran on the keyboard,
 * outside {@code travel}, so every suppression this project ever made left it working. A body whose
 * mover had never heard of flight flew anyway, and an author had no way to say "this dragon does not
 * do that". It is an action now, and this scenario is the proof — in both directions:
 *
 * <ol>
 *   <li>a prefab that <b>binds</b> {@code es_toggle_fly} flies when the player double-taps, and the
 *       vanilla flag the rest of the game reads agrees;</li>
 *   <li>the <b>same prefab with that one binding removed</b> does not fly, however creative the
 *       player is — and the vanilla toggle does not quietly do it instead.</li>
 * </ol>
 *
 * <p>The second is the one that matters, and it is the one that could not exist before: with the
 * toggle in vanilla there was no binding to remove.
 */
@LDLRegisterClient(name = "es_flight_toggle", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FlightToggleScenario implements UIScenario {

    private static final String MOUNT = "control";
    private static final String HEIGHT = "es.flight.height";
    /** What the plinth was built over, so teardown can take the plinth away again. */
    private static final String PLINTH_SAVED = "es.flight.plinth_saved";

    /**
     * ⚠️ This one keeps the idle after its assertions, unlike the rest of the suite.
     *
     * <p>The double tap has to fit inside {@code RepeatedPressTrigger}'s window, and that window is
     * <b>real seconds</b> — {@code ESInputRuntime.advance} is fed the wall clock since the previous
     * frame, so the second press has to land within 0.3 s of the first. The runner issues one step
     * per rendered frame, so how long the tap takes is how long four frames take. Dropping the idle everywhere else in the suite does not
     * make this scenario faster; it makes the other three shards busier, the frames longer, and the
     * tap stop being a tap. It passes on its own and went red twice in a four-way sweep, always as
     * "the body fell for fifteen seconds". Eleven assertions are not worth a second of idle.
     */
    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "movement")
                .guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("author the two prefabs: one that binds the toggle, one that does not", ctx -> {
                    ctx.put(EsFixtures.PLAYER_PREFAB, EsFixtures.createPlayerPrefab());
                    ctx.log("no-fly " + ctx.put(EsFixtures.NO_FLY_PREFAB,
                            EsFixtures.createNoFlyPrefab()));
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // Creative is the PERMISSION. Everything below turns on what the prefab does with it.
        s.setGameMode(GameType.CREATIVE)
                .server("put the player in the air, out of contact with the ground", sc -> {
                    ServerPlayer player = sc.player();
                    // ⚠️ The permission by hand, not only through setGameMode above: that is a
                    // no-op for a player already in creative, so one a previous scenario had taken
                    // `mayfly` from stayed grounded, and the double tap below toggled nothing
                    player.getAbilities().mayfly = true;
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    player.connection.teleport(player.getX(), player.getY() + 12, player.getZ(),
                            0f, 0f);
                })
                .settleMs(600);

        s.group("the prefab that binds it flies", g -> {
            mount(g, EsFixtures.PLAYER_PREFAB);
            g.timeoutMs(15_000).waitUntil("the client is driving", ctx -> mover(ctx) != null);
            g.check("and is not flying yet", ctx -> {
                MovementComponent mover = mover(ctx);
                return mover != null && !MovementModes.FLYING.equals(mover.modeId());
            });

            HeldKeys.doubleTapJump(g, "double-tap space");

            g.timeoutMs(15_000).waitUntil("it takes off", ctx -> {
                MovementComponent mover = mover(ctx);
                if (mover != null) {
                    ctx.log("mode " + mover.modeId());
                }
                return mover != null && MovementModes.FLYING.equals(mover.modeId());
            });
            // the server is the one that decides where the body is; a client-only take-off would be
            // corrected away a moment later
            g.checkServer("the server agrees", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && MovementModes.FLYING.equals(mover.modeId());
            });
            // ⚠️ Vanilla's own flag, written FROM our state — this is what keeps fall damage,
            // swimming and the flight speed agreeing with the simulation.
            g.checkServer("and vanilla's flag was published from it", sc ->
                    sc.player().getAbilities().flying);

            g.step("note the height", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(HEIGHT, player == null ? Double.NaN : player.getY());
            }).settleMs(1200);
            g.check("and it holds it — gravity is off", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double fell = ctx.<Double>get(HEIGHT) - (player == null ? 0 : player.getY());
                ctx.log("fell " + fell + " blocks in 1.2 s of flight");
                return Math.abs(fell) < 1.0;
            });

            HeldKeys.doubleTapJump(g, "double-tap again");
            g.timeoutMs(15_000).waitUntil("and the second tap drops it", ctx -> {
                MovementComponent mover = mover(ctx);
                return mover != null && !MovementModes.FLYING.equals(mover.modeId());
            });
            g.checkServer("vanilla's flag came off with it", sc ->
                    !sc.player().getAbilities().flying);
        });

        // ⚠️⚠️ Reported as "要间隔很长的空格才行，和mc原版完全不一样": from the ground, tap and then
        // press and HOLD, which is how a Minecraft player takes flight and climbs in one go. The
        // toggle was Unreal's Repeated Tap then, which fires on the second release and only for a
        // press let go within 0.2 s — so this only ever jumped. The group above taps crisply in
        // mid-air and could not see it.
        s.group("from the ground, tap then press and hold: flies on the press and climbs", g -> {
            g.timeoutMs(15_000).waitUntil("down on the ground, not flying", ctx -> {
                LocalPlayer player = ctx.mc().player;
                MovementComponent mover = mover(ctx);
                return player != null && player.onGround() && mover != null
                        && !MovementModes.FLYING.equals(mover.modeId());
            });
            g.step("note the ground", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(HEIGHT, player == null ? Double.NaN : player.getY());
            });
            HeldKeys.tapThenHoldJump(g, "tap, then hold");
            g.timeoutMs(2_000).waitUntil("it takes off with space still down", ctx -> {
                MovementComponent mover = mover(ctx);
                return mover != null && MovementModes.FLYING.equals(mover.modeId());
            });
            g.settleMs(600).step("keep holding", ctx -> { });
            g.check("and climbs past anything a jump reaches", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double rose = (player == null ? 0 : player.getY()) - ctx.<Double>get(HEIGHT);
                ctx.log("rose " + rose + " blocks");
                return rose > 2.0;
            });
            g.checkServer("the server agrees", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && MovementModes.FLYING.equals(mover.modeId());
            });
            g.step("let go", ctx -> ClientKeys.clearOverrides());
            HeldKeys.doubleTapJump(g, "and double-tap it off again");
            g.timeoutMs(15_000).waitUntil("out of the air again", ctx -> {
                MovementComponent mover = mover(ctx);
                return mover != null && !MovementModes.FLYING.equals(mover.modeId());
            });
        });

        s.group("the prefab that does not bind it cannot fly", g -> {
            unmount(g);
            g.server("back into the air", sc -> {
                ServerPlayer player = sc.player();
                player.connection.teleport(player.getX(), player.getY() + 12, player.getZ(), 0f, 0f);
            }).settleMs(400);
            mount(g, EsFixtures.NO_FLY_PREFAB);
            g.timeoutMs(15_000).waitUntil("the client is driving again", ctx -> mover(ctx) != null);
            g.step("note the height it starts from", ctx -> {
                LocalPlayer player = ctx.mc().player;
                ctx.put(HEIGHT, player == null ? Double.NaN : player.getY());
            });

            HeldKeys.doubleTapJump(g, "double-tap space, twice over");
            HeldKeys.doubleTapJump(g, "and again, in case one was missed");

            // ⚠️ A settle and a check rather than a waitUntil: this asserts that something does NOT
            // happen, and a waitUntil for the negative would pass on its first poll.
            //
            // ⚠️⚠️ The settle is on an idle step of its own, BEFORE the check. A step's settle idles
            // AFTER that step, and the builder gives it to the next step added — so
            // `settleMs(1200).check(..)` idled 1200 ms after asserting, and the assertion itself ran
            // one frame after the last tap. The negative this whole comment defends was being made
            // twenty times too early.
            g.settleMs(1200).step("give it a second to happen, if it is going to", ctx -> { });
            g.check("no flight, however creative the player is", ctx -> {
                MovementComponent mover = mover(ctx);
                if (mover == null) {
                    return false;
                }
                ctx.log("mode after four taps: " + mover.modeId());
                return !MovementModes.FLYING.equals(mover.modeId());
            });
            g.checkServer("the server did not fly either", sc -> {
                MovementComponent mover = serverMover(sc);
                return mover != null && !MovementModes.FLYING.equals(mover.modeId());
            });
            // and vanilla's own double tap did not quietly do it behind our back
            g.checkServer("and vanilla's flag stayed off", sc ->
                    !sc.player().getAbilities().flying);
            // ⚠️ Measured, not read off the mode. By now the body has fallen the twelve blocks it
            // was lifted and is walking again, so asserting FALLING here fails on a body that did
            // exactly the right thing — which is how this check first went red. What "it did not
            // fly" means is that it went down.
            g.check("and it fell instead, which is what not flying looks like", ctx -> {
                LocalPlayer player = ctx.mc().player;
                double fell = ctx.<Double>get(HEIGHT) - (player == null ? 0 : player.getY());
                ctx.log("fell " + fell + " blocks while asking to fly");
                return fell > 2.0;
            });
        });

        // ---- and the same rule for the other bit vanilla still read off the keyboard ----

        s.group("shift is the mover's stance, not the key", g -> {
            g.server("stand the no-fly body on the edge of a one-block drop", sc -> {
                ServerPlayer player = sc.player();
                var level = sc.level();
                var ground = level.getHeightmapPos(
                        net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        player.blockPosition());
                // a small plinth to step off, so "walked off" is unambiguous
                //
                // ⚠️⚠️⚠️ Saved, because this is built AT THE PLAYER'S FEET — `getHeightmapPos` returns
                // the first free position above the ground, which is exactly where they are standing.
                // Left behind it is a block in the floor at the spot every later scenario starts from:
                // measured, es_player lost nine checks to it, every one of them a way of saying "the
                // player did not move", because the player had been put back inside the stone.
                java.util.Map<net.minecraft.core.BlockPos,
                        net.minecraft.world.level.block.state.BlockState> saved =
                        new java.util.LinkedHashMap<>();
                sc.put(PLINTH_SAVED, saved);
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        var at = ground.offset(x, 0, z);
                        saved.put(at, level.getBlockState(at));
                        level.setBlock(at,
                                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    }
                }
                player.connection.teleport(ground.getX() + 0.5, ground.getY() + 1,
                        ground.getZ() + 0.5, 0f, 0f);
                sc.put(HEIGHT, (double) (ground.getY() + 1));
            }).settleMs(800);

            // ⚠️ This body's mover has no crouch bound at all (the no-fly prefab's script binds
            // SNEAK, so it does — which is the point: shift means what the SCRIPT says, and the
            // script says crouch). What is being proved is that vanilla is no longer reading the key
            // behind the mover's back: hold shift, and the ledge protection follows the STANCE.
            // ⚠️ The settle belongs to THIS step: a scenario's settle runs after the step it is
            // attached to, so `.step(...).settleMs(300)` waits after the CHECK rather than before
            // it, and the assertion fires on the frame the key changed. That is what made the
            // release check below read a body that had not yet stood up.
            g.settleMs(300).step("hold shift and walk at the edge", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.descend(player);
                }
            });
            g.check("the mover crouched, and vanilla was told", ctx -> {
                LocalPlayer player = ctx.mc().player;
                MovementComponent mover = mover(ctx);
                if (player == null || mover == null) {
                    return false;
                }
                ctx.log("stance " + mover.stance() + ", isShiftKeyDown " + player.isShiftKeyDown()
                        + ", isCrouching " + player.isCrouching());
                return mover.stance() == com.lowdragmc.entitystudio.core.movement.Stance.CROUCHING
                        && player.isShiftKeyDown();
            });
            g.settleMs(300).step("let go", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            // and the other direction: no crouch requested, so vanilla must not think there is one
            g.check("letting go takes it off vanilla too", ctx -> {
                LocalPlayer player = ctx.mc().player;
                MovementComponent mover = mover(ctx);
                return player != null && mover != null
                        && mover.stance() == com.lowdragmc.entitystudio.core.movement.Stance.STANDING
                        && !player.isShiftKeyDown();
            });
        });

        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("and take the mount off whatever happened above", sc -> {
            var source = sc.player().createCommandSourceStack().withPermission(4)
                    .withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().getAbilities().flying = false;
            sc.player().onUpdateAbilities();
        });
        s.teardownServer("take the plinth away again", sc -> {
            java.util.Map<net.minecraft.core.BlockPos,
                    net.minecraft.world.level.block.state.BlockState> saved = sc.get(PLINTH_SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
                sc.state().remove(PLINTH_SAVED);
            }
        });
    }

    private static void mount(ScenarioBuilder g, String prefabKey) {
        g.server("mount " + prefabKey, sc -> {
            ResourceLocation prefab = sc.get(prefabKey);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @s " + MOUNT + " " + prefab + " control");
        });
    }

    private static void unmount(ScenarioBuilder g) {
        g.server("unmount", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s " + MOUNT));
    }

    @Nullable
    private static MovementComponent mover(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    @Nullable
    private static MovementComponent serverMover(ServerContext sc) {
        return ESEntityRuntime.drivingMover(sc.player());
    }
}

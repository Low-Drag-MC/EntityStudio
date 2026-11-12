package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * <b>What the world does to a body its own mover is driving</b> — on a real client, which is the only
 * place these two questions have a different answer than they do on a server.
 *
 * <p>Two things a player reported, and one structural reason they might have been the same thing:
 * {@code MovementComponent.absorbExternalPush} — then the channel every shove reached a driven body
 * through — was gated on {@code role == AUTHORITY}, and <b>a player's own copy is
 * {@code AUTONOMOUS}</b>. So on the client nothing the world did was ever absorbed; the player was
 * supposed to find out from the server's correction. Every test of that channel was a GameTest,
 * where the player <i>is</i> the authority, so none of them could see this. (Today what the body's
 * own move meets — this column — goes through {@code absorbWorldPush} on every copy that simulates,
 * and everything written between ticks is the server's — doc 54 §9.)
 *
 * <p>⚠️ This scenario exists to <b>reproduce</b> first. Reading the code gives a plausible story for
 * both symptoms and this project has a scar from acting on plausible stories — the climbing chain
 * took four rounds of reasoning and was then located by one probe. So the numbers are logged, the
 * assertions state what a player should feel, and whichever of them goes red says which story was
 * right.
 */
@LDLRegisterClient(
        name = "es_push",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldPushScenario implements UIScenario {

    /** Per-tick Y samples, collected by a listener installed for the length of one measurement. */
    private static final String SAMPLES = "y_samples";

    private static final String BUILT = "built_character";
    private static final String TIMES = "y_times";
    private static final String LAST_STATE = "last_state";
    /** What the bubble column overwrote, so teardown can put every block of it back. */
    private static final String COLUMN_SAVED = "column_saved";
    /** Where it was built, so teardown can also sweep up the water that ran off it. */
    private static final String COLUMN_BASE = "column_base";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "movement", "push")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .defaultTimeoutMs(20_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        // ⚠️⚠️ This scenario flies the player about on purpose — up a bubble column, down under
        // creative flight — and every group leaves them somewhere else. The helper takes the one
        // reading that is true for all of them: where they stood before any of it.
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1000).step("close the editor", ctx -> ctx.mc().setScreen(null));

        // The same character es_character uses, mounted the same way. It has to be a real driven
        // body: a plain player is not driven at all, and the whole question is what the world can do
        // to one that is.
        s.settleMs(1500)
                .step(
                        "build the example character",
                        ctx -> ctx.put(
                                BUILT,
                                com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.install(
                                        "mc_man",
                                        com.lowdragmc.entitystudio.gui.editor.example.ClipSet.MC_MAN,
                                        "es_push_subject",
                                        true)));
        s.server("mount it", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body "
                                + sc.<com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.Installed>get(
                                                BUILT)
                                        .prefabRef()
                                + " replace"));
        // ⚠️ Third person, and not for the picture. A prefab tree is advanced by the render, and in
        // first person Minecraft draws no player model at all — so a first-person subject has a graph
        // that never resolves and a mover that never leaves its starting mode. The first version of
        // this scenario sat in first person and spent twenty seconds waiting for a flight that could
        // not happen.
        s.setGameMode(GameType.SURVIVAL);
        s.step(
                "look at the character",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        s.settleMs(1500).check("the player is driven by its own mover", ctx -> {
            var player = ctx.mc().player;
            return player != null
                    && com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(player) != null;
        });

        creativeFlightDescends(s);
        aBubbleColumnLifts(s);

        // ⚠️ Also in teardown, not only as a step. A scenario that fails before "stop sampling" would
        // otherwise leave a listener registered on the global event bus, holding this run's context
        // alive and sampling into it for the rest of the session.
        s.teardown("stop sampling", WorldPushScenario::stopSampling);
        s.teardown(
                "back to first person",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        s.teardown("give the keyboard back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("stop flying", sc -> {
            sc.player().getAbilities().flying = false;
            sc.player().onUpdateAbilities();
            sc.player().setGameMode(GameType.CREATIVE);
        });
        // ⚠️ Idempotent, and it has to be: this runs after a clean pass as well as after an abort,
        // and on a clean pass the column is still standing — nothing above takes it down.
        s.teardownServer("put the world, the body and the player back", sc -> {
            java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> saved = sc.get(COLUMN_SAVED);
            // ⚠️ `state().remove`, never `put(key, null)`: the scenario's scratch map is a
            // ConcurrentHashMap, which throws on a null value — and a teardown that throws is a
            // teardown that did not clean up, which is the one failure mode this whole step exists to
            // prevent. It cost a run: the column stayed standing and es_skirt ran its rig underwater.
            // ⚠️⚠️⚠️ <b>The water RAN OFF, and putting back the blocks we overwrote does not collect
            // it.</b> Ten source blocks in open air twenty blocks up spread sideways and then fall
            // the whole way to the ground, and every one of those positions is one this scenario
            // never wrote and therefore never saved. Restoring only the saved ones left a pool
            // standing where the player was about to be put back: measured, es_skirt ran the next
            // scenario with its character waist-deep in it and never got a walk out of the body.
            //
            // ⚠️ Swept BEFORE the saved states go back, so a position that was water to begin with
            // is restored as water rather than cleared. The box is generous on purpose — water
            // spreads seven blocks and falls as far as there is room — and stays inside /fill's
            // 32768 limit at 17 x 38 x 17.
            BlockPos base = sc.get(COLUMN_BASE);
            if (base != null) {
                var source =
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
                sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                source,
                                String.format(
                                        "fill %d %d %d %d %d %d air replace water",
                                        base.getX() - 8,
                                        base.getY() - 25,
                                        base.getZ() - 8,
                                        base.getX() + 8,
                                        base.getY() + 12,
                                        base.getZ() + 8));
                sc.state().remove(COLUMN_BASE);
            }
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
                sc.state().remove(COLUMN_SAVED);
            }
            // ⚠️ `replace` on {@code @s} again — the player IS this character until somebody says
            // otherwise, and "otherwise" has to be here rather than a last step. See the same note in
            // SkirtPhysicsScenario.
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s body");
        });
    }

    // ---- 1. creative flight, going down ----

    /**
     * <b>Descending in creative flight is one steady rate, not a series of lurches.</b>
     *
     * <p>Measured per tick rather than as a total distance, because the reported symptom is
     * <i>stuttering</i> and a stutter averages out: a body that falls a double step, then nothing,
     * then a double step covers exactly the distance a smooth one does. Only the per-tick shape can
     * tell them apart, which is why this installs a listener instead of sampling twice.
     */
    private static void creativeFlightDescends(ScenarioBuilder s) {
        s.group("creative flight descends smoothly", g -> {
            // ⚠️ Straight up into open air, NOT a shaft dug around the player. The first version
            // cleared a 7×33×7 box centred on them — including the floor — so the subject dropped
            // into its own hole, never took off, and the measurement was of a body in free fall.
            // There is nothing to dig at altitude.
            // ⚠️ Straight up into open air, NOT a shaft dug around the player. The first version
            // cleared a 7×33×7 box centred on them — including the floor — so the subject dropped
            // into its own hole and the measurement was of a body in free fall.
            g.server("go up where there is nothing", sc -> {
                var player = sc.player();
                player.setGameMode(GameType.CREATIVE);
                // ⚠️ through the connection: `teleportTo` moves the entity and leaves the client
                // believing it is where it was, which reads as the teleport doing nothing.
                player.connection.teleport(player.getX(), player.getY() + 80, player.getZ(), 0f, 0f);
                player.setDeltaMovement(0, 0, 0);
            });
            // ⚠️ A separate step, and this is the whole reason the first four attempts failed.
            // Vanilla clears the flight ability the moment a player is on the ground, and
            // `onGround()` is still true on the tick the teleport lands. Granting flight in the same
            // step therefore granted it and had it taken away again before the client heard.
            // ⚠️ The permission, not the flight. Setting Abilities.flying used to be the whole of
            // it; the toggle is an action now (doc 28 §4), so the game mode grants permission here
            // and the double tap below is what actually takes off.
            g.settleMs(800).server("grant flight, in the air", sc -> {
                var player = sc.player();
                player.getAbilities().mayfly = true;
                player.onUpdateAbilities();
            });
            HeldKeys.doubleTapJump(g, "double-tap to take off");
            // ⚠️ Waited for, not assumed. The first version of this went straight to sampling and
            // measured a body in free fall at 2.5 blocks a tick — which passed "it went down at
            // all" and would have been read as a stutter in flight. A measurement that cannot tell
            // which mode it measured is not a measurement.
            g.timeoutMs(20_000).waitUntil("the mover is actually flying", ctx -> {
                LocalPlayer player = ctx.mc().player;
                boolean flying = MovementModes.FLYING.equals(modeOf(ctx));
                if (!flying && player != null) {
                    // ⚠️ Only when the answer CHANGES. A waitUntil polls many times a second, and the
                    // first version of this logged every poll — twenty seconds of identical lines,
                    // which is the same as no diagnostic at all. What is worth reading is the
                    // sequence of states it went through on the way to giving up.
                    String state = "mode=" + modeOf(ctx) + " abilities.flying="
                            + player.getAbilities().flying + " y=" + String.format("%.0f", player.getY())
                            + " onGround=" + player.onGround();
                    if (!state.equals(ctx.get(LAST_STATE))) {
                        ctx.put(LAST_STATE, state);
                        ctx.log(state);
                    }
                }
                return flying;
            });
            g.step("hold descend", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.descend(player);
                }
            });
            // let the exponential approach settle before anything is measured — the first few ticks
            // are legitimately uneven, and calling that a stutter would be measuring the ramp
            g.server(
                    "where the server thinks it is, before",
                    sc -> sc.put("serverY0", sc.player().getY()));
            g.settleMs(600).step("start sampling", WorldPushScenario::startSampling);
            // ⚠️ by count, not by clock. `settleMs(2000)` produced eleven ticks' worth of samples,
            // not forty — whatever the harness's settle does, it is not "run the game for 2 s", and
            // a measurement whose length is a guess is a measurement of an unknown window.
            g.timeoutMs(30_000).waitUntil("sixty ticks of it", ctx -> samples(ctx) >= 60);
            g.step("stop sampling", WorldPushScenario::stopSampling);
            g.server("and after", sc -> {
                double was = sc.<Double>get("serverY0");
                sc.log("server player fell " + String.format("%.3f", sc.player().getY() - was)
                        + " blocks; its mover is "
                        + com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(sc.player()));
            });

            g.check("it descended at the flight rate, not by falling", ctx -> {
                List<Double> steps = steps(ctx);
                double total = steps.stream().mapToDouble(Double::doubleValue).sum();
                double perTick = steps.isEmpty() ? 0 : total / steps.size();
                ctx.log("descended " + String.format("%.3f", total) + " blocks over "
                        + steps.size() + " ticks (" + String.format("%.4f", perTick) + "/tick)"
                        + ", mode " + modeOf(ctx) + ", " + corrections(ctx)
                        + ", sample gaps ms " + gaps(ctx));
                // vanilla's creative descent is 7.5 blocks/s = 0.375 a tick; free fall is six times
                // that within a second, so this is what separates the two
                return perTick < -0.2 && perTick > -0.7;
            });

            // ⚠️ THE assertion. Vanilla's creative descent is 0.375 blocks a tick; ours is authored to
            // match. A stutter is a tick that barely moved while its neighbours moved a full step, so
            // what this asks is that no tick in the steady state is a small fraction of the median.
            g.check("and every tick of it moved", ctx -> {
                List<Double> steps = steps(ctx);
                if (steps.size() < 20) {
                    ctx.log("not enough samples: " + steps.size());
                    return false;
                }
                double median = median(steps);
                int stalled = 0;
                double worst = 0;
                for (double step : steps) {
                    double ratio = median == 0 ? 1 : step / median;
                    if (ratio < 0.5) {
                        stalled++;
                        worst = Math.min(worst == 0 ? ratio : worst, ratio);
                    }
                }
                ctx.log("median step " + String.format("%.4f", median) + ", stalled ticks "
                        + stalled + "/" + steps.size() + ", worst ratio "
                        + String.format("%.2f", worst));
                ctx.attach("descentSteps", steps.toString());
                return stalled == 0;
            });

            g.screenshot("push_flight_descend");
            g.step("release", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
        });
    }

    // ---- 2. the world shoving a driven body ----

    /**
     * <b>A bubble column lifts a driven player.</b>
     *
     * <p>The plainest external push there is: soul sand under water writes {@code deltaMovement}
     * from {@code BubbleColumnBlock.entityInside}, on both sides, from the same block. Nothing about
     * it is a guess — which is the whole argument about whether a predicting client should be
     * absorbing it.
     */
    private static void aBubbleColumnLifts(ScenarioBuilder s) {
        s.group("a bubble column lifts a driven player", g -> {
            g.server("build the column in the air and drop into it", sc -> {
                var player = sc.player();
                var level = player.level();
                // built at altitude on its own platform, so it needs no terrain and disturbs none:
                // stone floor, soul sand on it, water above. Vanilla forms the column itself.
                BlockPos base =
                        player.blockPosition().atY(player.blockPosition().getY() + 20);
                // ⚠️⚠️⚠️ Remembered, both of them, because "disturbs no terrain" is only true of the
                // world BELOW — the platform and the ten blocks of water are still there after this
                // scenario ends, twenty blocks over wherever the player was standing, and so is the
                // player. The next scenario that stands the player up where they already are stands
                // them up inside the column: measured, `es_skirt` ran its whole rig SWIMMING, which
                // reads as a character of the wrong height whose skirt never stops moving.
                java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> saved =
                        new java.util.LinkedHashMap<>();
                sc.put(COLUMN_SAVED, saved);
                sc.put(COLUMN_BASE, base);
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        BlockPos at = base.offset(x, -1, z);
                        saved.put(at, level.getBlockState(at));
                        level.setBlock(at, Blocks.STONE.defaultBlockState(), 3);
                    }
                }
                saved.put(base, level.getBlockState(base));
                level.setBlock(base, Blocks.SOUL_SAND.defaultBlockState(), 3);
                for (int y = 1; y <= 10; y++) {
                    BlockPos at = base.above(y);
                    saved.put(at, level.getBlockState(at));
                    level.setBlock(at, Blocks.WATER.defaultBlockState(), 3);
                }
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
                player.connection.teleport(base.getX() + 0.5, base.getY() + 2.0, base.getZ() + 0.5, 0f, 0f);
                player.setDeltaMovement(0, 0, 0);
            });
            // in the water and settled before anything is measured — a body still falling into the
            // pool would be measured on its way down and read as the column not working
            g.timeoutMs(20_000).waitUntil("the player is in the column", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.isInWater();
            });
            g.settleMs(1000).step("start sampling", WorldPushScenario::startSampling);
            g.timeoutMs(30_000).waitUntil("sixty ticks of it", ctx -> samples(ctx) >= 60);
            g.step("stop sampling", WorldPushScenario::stopSampling);

            g.check("the column carried it up", ctx -> {
                List<Double> steps = steps(ctx);
                double total = steps.stream().mapToDouble(Double::doubleValue).sum();
                ctx.log("bubble column moved the player " + String.format("%.3f", total) + " blocks, "
                        + corrections(ctx));
                ctx.attach("bubbleSteps", steps.toString());
                return total > 1.0;
            });
            g.screenshot("push_bubble_column");
        });
    }

    // ---- sampling ----

    /**
     * One Y reading per client tick, for as long as the listener is installed.
     *
     * <p>{@code PlayerTickEvent.Post} rather than a render hook: the question is what the simulation
     * did, and a render sample would fold in the interpolation that exists precisely to hide small
     * unevenness.
     */
    private static void startSampling(TestContext ctx) {
        List<Double> ys = new ArrayList<>();
        List<Long> times = new ArrayList<>();
        ctx.put(SAMPLES, ys);
        ctx.put(TIMES, times);
        Object listener = new Object() {
            @net.neoforged.bus.api.SubscribeEvent
            public void onTick(PlayerTickEvent.Post event) {
                if (event.getEntity() == ctx.mc().player) {
                    ys.add(event.getEntity().getY());
                    times.add(System.nanoTime());
                }
            }
        };
        ctx.put("sampler", listener);
        NeoForge.EVENT_BUS.register(listener);
    }

    private static void stopSampling(TestContext ctx) {
        Object listener = ctx.get("sampler");
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    private static int samples(TestContext ctx) {
        List<Double> ys = ctx.get(SAMPLES);
        return ys == null ? 0 : ys.size();
    }

    /** Milliseconds between consecutive samples — 50 is one client tick. */
    private static String gaps(TestContext ctx) {
        List<Long> times = ctx.get(TIMES);
        if (times == null || times.size() < 2) {
            return "<none>";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < times.size(); i++) {
            out.append((times.get(i) - times.get(i - 1)) / 1_000_000).append(' ');
        }
        return out.toString().trim();
    }

    /** How much the server has disagreed — the one thing a stutter and a dead push have in common. */
    private static String corrections(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var mover =
                player == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(player);
        if (!(mover instanceof com.lowdragmc.entitystudio.runtime.movement.MovementComponent c)) {
            return "corrections <unknown>";
        }
        return "corrections " + c.correctionsApplied() + " totalling "
                + String.format("%.2f", c.correctionDistance()) + " blocks (net y "
                + String.format("%+.2f", c.correctionRise()) + ")";
    }

    /** What the mover says it is doing — the guard against measuring the wrong mode. */
    private static String modeOf(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var mover =
                player == null ? null : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(player);
        return mover == null ? "<none>" : mover.modeId();
    }

    /** The per-tick differences, which is what a stutter lives in. */
    private static List<Double> steps(TestContext ctx) {
        List<Double> ys = ctx.get(SAMPLES);
        List<Double> steps = new ArrayList<>();
        if (ys == null) {
            return steps;
        }
        for (int i = 1; i < ys.size(); i++) {
            steps.add(ys.get(i) - ys.get(i - 1));
        }
        return steps;
    }

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Double::compare);
        return sorted.get(sorted.size() / 2);
    }
}

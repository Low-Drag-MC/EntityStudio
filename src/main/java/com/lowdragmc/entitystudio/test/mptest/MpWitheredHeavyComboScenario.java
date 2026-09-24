package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A heavy thrown into the middle of a light chain, watched from the other machine.</b>
 *
 * <p>{@code es_mp_withered_combo} clicks left three times and reports how evenly the chain carries
 * the body. This asks the harder question, and the one the combo table is actually <i>for</i>: what
 * a second player sees when the right button interrupts a chain that is already running.
 *
 * <h2>⭐ The claim being tested</h2>
 *
 * <p>The heavy is not one attack. It is <b>four</b> — one section per number of light stages played
 * before it ({@link WitheredExample#heavySection}) — and which one plays is decided from the stage
 * the light chain is <i>playing</i> at the moment the button goes down, not from how many times
 * anybody clicked. So a chain two stages in, finished with a right click, must show section
 * {@code "2"} <b>on the watcher</b>, which is a different machine from the one that decided it.
 *
 * <p>⚠️ Asserted on the watcher on purpose. Everything about that decision — the queued heavy, the
 * stage boundary it waits for, the section name computed before the play — happens on the driver
 * and is replicated. A check on the driver would pass on a table that never leaves the machine.
 *
 * <h2>⚠️⚠️ The watcher is in FIRST person, and that is a fix not a detail</h2>
 *
 * <p>In third person the watcher's own body is drawn in the middle of its own camera, directly
 * between it and what it is supposed to be looking at. The screenshots were mostly the back of a
 * player's head. First person removes the body without moving the camera, so the shots are of the
 * thing the scenario is named after.
 *
 * <h2>⚠️ It needs the seeded library</h2>
 *
 * <pre>gradlew runMpTest -PldMpTest=es_mp_withered_heavy_combo -PldMpSeedFrom=runs/uiTestShard0/ldlib2</pre>
 */
@LDLRegister(name = "es_mp_withered_heavy_combo", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWitheredHeavyComboScenario implements MPScenario {

    /** What {@code /entitystudio_example withered} writes, and the base its assets are named from. */
    private static final ResourceLocation WITHERED = PrefabLoader.defaultId("withered");
    private static final String ASSET_BASE = "Withered";
    private static final String LIGHT = ASSET_BASE + WitheredExample.LIGHT;
    private static final String HEAVY = ASSET_BASE + WitheredExample.HEAVY;
    private static final String MOUNT = "body";

    private static final String DRAWN = "es.mp.heavy.drawn";
    private static final String LAST_FRAME = "es.mp.heavy.last_frame";
    private static final String SEEN_HEAVY = "es.mp.heavy.section";

    /** How long to watch the body while the chain and its finisher run. */
    private static final int FRAMES = 150;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "replication")
                .scenarioTimeoutMs(360_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // ⚠️ Side-on. A body swinging straight at or away from the camera shows none of how its
        // root motion carries it, which is half of what there is to look at here.
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 2, 90f));
        s.serverSettle(20);

        s.server("mount the withered character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, WITHERED, "replace");
        });
        s.serverSettle(40);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                // ⚠️⚠️ FIRST person — see the class comment. Third person put the watcher's own
                // body between the camera and the thing being watched.
                .step("first person, facing them", ctx -> {
                    EsMpClient.firstPerson(ctx);
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                })
                .settleMs(600)
                .timeoutMs(25_000)
                .waitUntil("the character has arrived on this client",
                        ctx -> blueprintOn(ctx) != null)
                .screenshot("90_before_the_chain"));

        // ⚠️ The driver has to be in third person: the withered controls are third-person only,
        // which WitheredInputExample's context says at length. In first person the clicks do
        // nothing and this would read as the combo table being broken.
        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b
                .step("behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting",
                        ctx -> EsMpClient.ownMover(ctx) != null));

        // ---- two lights, then the right button: the heavy must be section "2" ----

        click(s, "light 1", WitheredInputExample.ATTACK_KEY);
        awaitLightStage(s, "1");
        click(s, "light 2", WitheredInputExample.ATTACK_KEY);
        awaitLightStage(s, "2");

        s.client(EsMpStage.WATCHER, "open a window on what it draws", b -> b
                .step("start", ctx -> {
                    ctx.put(DRAWN, new ArrayList<Double>());
                    ctx.put(LAST_FRAME, -1);
                }));

        click(s, "and a heavy on top of it", WitheredInputExample.HEAVY_KEY);

        s.client(EsMpStage.WATCHER, "the watcher sees the heavy that finishes a two-stage chain", b -> b
                .timeoutMs(20_000)
                .waitUntil("a heavy is playing on this copy", ctx -> {
                    MontageInstance heavy = activeOn(ctx, HEAVY);
                    if (heavy == null) {
                        return false;
                    }
                    ctx.put(SEEN_HEAVY, heavy.currentSection());
                    return true;
                })
                .screenshot("91_heavy_after_two_lights")
                // ⭐ The whole point: the section is the number of light stages that ran, decided
                // on the driver and read here.
                .check("it is the section for a chain two stages in", ctx -> {
                    String section = ctx.get(SEEN_HEAVY);
                    ctx.log("the watcher saw heavy section " + section + ", wanted "
                            + WitheredExample.heavySection(2));
                    return WitheredExample.heavySection(2).equals(section);
                })
                .check("and the light chain gave way to it", ctx -> activeOn(ctx, LIGHT) == null));

        // ---- and again from a fresh chain of one, which must pick a different section ----

        s.serverSettle(60);   // let the heavy finish and the chain reset

        click(s, "a fresh light", WitheredInputExample.ATTACK_KEY);
        awaitLightStage(s, "1");
        click(s, "finished immediately", WitheredInputExample.HEAVY_KEY);

        s.client(EsMpStage.WATCHER, "a one-stage chain picks its own section", b -> b
                .timeoutMs(20_000)
                .waitUntil("a heavy is playing again", ctx -> {
                    MontageInstance heavy = activeOn(ctx, HEAVY);
                    if (heavy == null) {
                        return false;
                    }
                    ctx.put(SEEN_HEAVY, heavy.currentSection());
                    return true;
                })
                .screenshot("92_heavy_after_one_light")
                // ⚠️⚠️ The comparison is what makes this a test of the TABLE rather than of one
                // entry in it: a heavy hard-coded to a single section passes the check above and
                // fails this one.
                .check("a shorter chain is finished differently", ctx -> {
                    String section = ctx.get(SEEN_HEAVY);
                    ctx.log("after one light the watcher saw heavy section " + section
                            + ", wanted " + WitheredExample.heavySection(1));
                    return WitheredExample.heavySection(1).equals(section);
                }));

        s.client(EsMpStage.WATCHER, "what it drew while all that ran", b -> {
            b.timeoutMs(30_000).waitUntil("a chain's worth of frames", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                int frame = ESFrameDriver.frame();
                if (frame == ctx.<Integer>get(LAST_FRAME)) {
                    return drawn.size() >= FRAMES;
                }
                ctx.put(LAST_FRAME, frame);
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                if (driver != null) {
                    drawn.add(drawnZ(ctx, driver));
                }
                return drawn.size() >= FRAMES;
            });
            b.screenshot("93_after_the_finisher");
            // ⚠️ Reported rather than asserted — it is derived from a frame rate, and a threshold
            // on one of those goes red on a busy machine. What it is for is being read beside the
            // knock-up's figures.
            b.check("the watcher saw the chain carry it", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                ctx.log("over " + drawn.size() + " frames: " + report(drawn));
                return !drawn.isEmpty();
            });
        });

        // two chains and their two finishers, every stage borne out by the server's own play of it
        s.server("the server bore out every travel the driver asked for", sc ->
                EsMpStage.checkMontageClaims(sc, 4));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b
                .step("release", EsMpClient::release));
        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
    }

    /** One press and release on the driver. Both buttons queue, so a tap is the whole input. */
    private static void click(MPScenarioBuilder s, String what, String key) {
        s.client(EsMpStage.DRIVER, what, b -> b
                .step("press", ctx -> EsMpClient.hold(ctx, key))
                .settleMs(60)
                .step("let go", EsMpClient::release));
    }

    /**
     * Waits until the watcher sees the light chain reach {@code section}.
     *
     * <p>⚠️⚠️ Waiting for the STAGE rather than sleeping a fixed time, and on the watcher rather
     * than the driver. The section a heavy picks is read off the stage that is playing, so a test
     * that clicked on a timer would be asserting against whatever stage the timing happened to land
     * on — it would pass and fail for reasons that have nothing to do with the table.
     */
    private static void awaitLightStage(MPScenarioBuilder s, String section) {
        s.client(EsMpStage.WATCHER, "the chain reaches stage " + section, b -> b
                .timeoutMs(20_000)
                .waitUntil("stage " + section + " is playing on this copy", ctx -> {
                    MontageInstance light = activeOn(ctx, LIGHT);
                    return light != null && section.equals(light.currentSection());
                }));
    }

    /** The driver's animation component as this client has it — the proxy it draws. */
    @Nullable
    private static AnimationBlueprintComponent blueprintOn(TestContext ctx) {
        Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    /**
     * The active instance of {@code montageName} on this copy.
     *
     * <p>⚠️⚠️⚠️ {@code isActive()} rather than a name match alone: a montage that has been
     * interrupted keeps reporting itself as playing while it blends out, so a heavy that cut a
     * light chain off would still find the light here for a few frames.
     */
    @Nullable
    private static MontageInstance activeOn(TestContext ctx, String montageName) {
        AnimationBlueprintComponent blueprint = blueprintOn(ctx);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive() && montageName.equals(instance.montage().name())) {
                return instance;
            }
        }
        return null;
    }

    /** Where this frame draws the body — the renderer's position, not the tick one. */
    private static double drawnZ(TestContext ctx, Player player) {
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        return Mth.lerp(partial, player.zOld, player.getZ());
    }

    /** The per-frame steps, as the numbers that decide whether it looks even. */
    private static String report(List<Double> drawn) {
        double biggest = 0;
        double travelled = 0;
        int still = 0;
        for (int i = 1; i < drawn.size(); i++) {
            double step = Math.abs(drawn.get(i) - drawn.get(i - 1));
            travelled += step;
            biggest = Math.max(biggest, step);
            if (step < 1e-9) {
                still++;
            }
        }
        return "it travelled " + travelled + " blocks, biggest single-frame step " + biggest
                + ", frames with no movement " + still + " of " + Math.max(0, drawn.size() - 1);
    }
}

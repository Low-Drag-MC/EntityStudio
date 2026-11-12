package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * <b>Watching somebody else's montage carry them</b> — what a second player actually sees while a
 * character attacks and its root motion moves it.
 *
 * <p>{@code MpMontageScenario} proves the montage <i>arrives</i>: predicted on the driver, served on
 * the server, played on the watcher, under the same key. It says nothing about what the watcher
 * <b>sees</b>, which is a different question and the one a person asks first — the body is moved by
 * the server and drawn between packets on a copy that is told where it was, not where it is.
 *
 * <h2>⚠️⚠️ Sampled once per rendered frame</h2>
 *
 * <p>The runner polls far faster than a client draws, so a sample per poll records the same frame
 * several times and every repeat looks like a frame in which nothing moved. Every smoothness figure
 * this suite produced before that was understood was measuring the <b>polling rate</b>; the fix is
 * {@link ESFrameDriver#frame}, which {@code MpCharacterScenario} already uses for the same reason.
 *
 * <h2>⭐ What this is really for: how much of "it stutters" is simply speed</h2>
 *
 * <p>A simulation that advances twenty times a second draws roughly three frames per tick. What
 * happens between those frames is interpolation, and it is exact — so how coarse the result looks
 * is decided almost entirely by <b>how far the body moves in a tick</b>. This montage travels
 * {@code LUNGE_DISTANCE} over {@code ATTACK_SECONDS}: about a thirtieth of a block per tick. A
 * knock-up moves more than a block per tick. If the first reads as smooth on the same client, on
 * the same connection, in the same session, then the second is not being drawn badly — it is going
 * thirty times faster.
 */
@LDLRegister(
        name = "es_mp_montage_travel",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpMontageTravelScenario implements MPScenario {

    private static final String DRAWN = "es.mp.travel.drawn";
    private static final String LAST_FRAME = "es.mp.travel.last_frame";

    /** Frames to watch. About two seconds of a six-second lunge at 60fps. */
    private static final int FRAMES = 120;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures", sc -> EsMpFixtures.install());
        s.allClients("and on each client", b -> b.step("write", ctx -> EsMpFixtures.install()));

        // ⚠️ To the side, not behind: the lunge travels +x, and a body moving straight away from
        // the camera shows none of how evenly it is doing it.
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -6, 3, 90f));
        s.serverSettle(20);

        s.server("mount the scripted prefab on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.SCRIPT_MONTAGE, "control");
        });

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                // ⚠️ First person: this client wears no tree, so third person only puts its own
                // player model between the camera and the body this scenario is a picture of.
                .step("out of its own way, facing them", ctx -> {
                    EsMpClient.firstPerson(ctx);
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                })
                .settleMs(500)
                .screenshot("70_before_the_attack"));

        s.client(EsMpStage.DRIVER, "the driver attacks", b -> b.timeoutMs(25_000)
                .waitUntil(
                        "its Begin Play ran and the montage was asked for",
                        ctx -> EsMpClient.scriptVariable(ctx, EsMpStage.DRIVER_NAME, "sent") != null));

        s.client(EsMpStage.WATCHER, "what the watcher draws while it is carried", b -> {
            b.step("open a window", ctx -> {
                ctx.put(DRAWN, new ArrayList<Double>());
                ctx.put(LAST_FRAME, -1);
            });
            b.timeoutMs(30_000).waitUntil("a couple of seconds of frames", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                int frame = ESFrameDriver.frame();
                if (frame == ctx.<Integer>get(LAST_FRAME)) {
                    return drawn.size() >= FRAMES;
                }
                ctx.put(LAST_FRAME, frame);
                Player driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                if (driver != null) {
                    drawn.add(drawnX(ctx, driver));
                }
                return drawn.size() >= FRAMES;
            });
            b.screenshot("71_mid_lunge");
            b.check("the watcher saw it travel", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                double moved = Math.abs(drawn.getLast() - drawn.getFirst());
                ctx.log("over " + drawn.size() + " frames the watcher drew it travel " + moved + " blocks; "
                        + report(drawn));
                return moved > 0.2;
            });
            // ⚠️⚠️ Logged, not asserted — the same call the arc scenario makes and for the same
            // reason: a frame-rate-derived number is not a threshold anything can hold to. What it
            // is for is being read beside the two windows, against the knock-up's figures.
            b.check("and it is still being drawn", ctx -> !ctx.<List<Double>>get(DRAWN)
                    .isEmpty());
        });
        // ⚠️ Begin Play plays before the owner's requests are flowing, so the server carries this
        // travel itself and the driver claims none: nothing to bear out, and nothing may be refused
        s.server(
                "the server refused none of the travel the driver asked for",
                sc -> EsMpStage.checkMontageClaims(sc, 0));
        // take the prefab off, so the next scenario's body carries only what it mounts itself
        s.server("tidy up", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
    }

    /** Where this frame draws the body — what the renderer uses, not the tick position. */
    private static double drawnX(TestContext ctx, Player player) {
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        return Mth.lerp(partial, player.xOld, player.getX());
    }

    /** The per-frame steps, as the numbers that decide whether it looks even. */
    private static String report(List<Double> drawn) {
        double biggest = 0;
        int still = 0;
        for (int i = 1; i < drawn.size(); i++) {
            double step = Math.abs(drawn.get(i) - drawn.get(i - 1));
            biggest = Math.max(biggest, step);
            if (step < 1e-9) {
                still++;
            }
        }
        return "biggest single-frame step " + biggest + ", frames with no movement " + still + " of "
                + (drawn.size() - 1);
    }
}

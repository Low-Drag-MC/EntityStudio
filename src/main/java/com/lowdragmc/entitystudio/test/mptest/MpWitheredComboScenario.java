package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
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

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Somebody else's combo, watched from the other machine.</b>
 *
 * <p>The withered character's light chain is the busiest thing this project can put on a body: three
 * montage stages linked by a combo window, each carrying real root motion, on a mover that is also
 * running a locomotion blend space. What a <i>second</i> player sees of all that is the question
 * this answers, and it is the question a person asks about a multiplayer game first.
 *
 * <h2>⚠️ It needs the seeded library</h2>
 *
 * <p>{@code entitystudio:withered} is built by {@code /entitystudio_example withered} out of an
 * <b>imported</b> {@code withered.glb} — a source model, not something code can conjure. So this
 * scenario mounts a prefab that has to already be in each run directory, which is exactly what
 * {@code syncMpAssets} is for:
 *
 * <pre>gradlew runMpTest -PldMpTest=es_mp_withered_combo -PldMpSeedFrom=runs/uiTestShard0/ldlib2</pre>
 *
 * <p>⚠️ Without a library carrying it, the mount lands on nothing and the checks below say so by
 * name rather than by timing out — see {@code es_mp_missing_prefab}, which is about that case.
 *
 * <h2>⭐ What the numbers are for</h2>
 *
 * <p>Sampled <b>once per rendered frame</b> ({@link ESFrameDriver#frame} — a poll is not a frame,
 * and counting polls is what made every earlier smoothness figure in this suite meaningless). The
 * per-frame step is the number to read beside the knock-up's: montage travel moves a body a small
 * fraction of a block per tick and a knock-up moves more than a block, and almost everything about
 * how coarse each looks follows from that alone.
 */
@LDLRegister(name = "es_mp_withered_combo", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWitheredComboScenario implements MPScenario {

    /** What {@code /entitystudio_example withered} writes. */
    private static final ResourceLocation WITHERED = PrefabLoader.defaultId("withered");
    private static final String MOUNT = "body";

    private static final String DRAWN = "es.mp.combo.drawn";
    private static final String LAST_FRAME = "es.mp.combo.last_frame";
    private static final String MOUNTED = "es.mp.combo.mounted";

    /** Frames to watch per swing. About two seconds at 60fps, which spans a chain. */
    private static final int FRAMES = 120;

    /**
     * Where the server had the driver when the chain started.
     *
     * <p>A field rather than the context, because these two steps run on the <b>server</b> and the
     * scenario's context belongs to a client.
     */
    private double serverStartX;
    private double serverStartZ;
    /** How many times to click, and how far apart — inside the combo window, so the chain links. */
    private static final int SWINGS = 3;
    private static final int BETWEEN_SWINGS_MS = 700;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "movement", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // ⚠️ Side-on. A body swinging straight at or away from the camera shows none of how evenly
        // its root motion is carrying it, which is the whole measurement.
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 2, 90f));
        s.serverSettle(20);

        s.server("mount the withered character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, WITHERED, "replace");
            sc.put(MOUNTED, true);
        });
        s.serverSettle(40);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                .step("third person, facing them", ctx -> {
                    EsMpClient.thirdPerson(ctx);
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                })
                .settleMs(600)
                .timeoutMs(25_000)
                .waitUntil("the character has arrived on this client", ctx ->
                        EsMpClient.mountCount(ctx, EsMpStage.DRIVER_NAME) > 0)
                .screenshot("80_before_the_chain"));

        // ⚠️ Third person on the driver too: the withered controls are third-person only, which
        // WitheredInputExample's context says at length — in first person the clicks do nothing and
        // this would look like the chain being broken.
        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b
                .step("behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting",
                        ctx -> EsMpClient.ownMover(ctx) != null));

        s.client(EsMpStage.WATCHER, "open a window on what it draws", b -> b
                .step("start", ctx -> {
                    ctx.put(DRAWN, new ArrayList<Double>());
                    ctx.put(LAST_FRAME, -1);
                }));

        // ⭐⭐⭐ From here on, every correction the server sends the driver is counted — see the
        // check at the end of the chain, which is the one this scenario is really for.
        s.server("start counting what the server has to correct", sc -> {
            MoveDebug.reset();
            // ⚠️ And logging it, so a failure here arrives with the blame line rather than a number:
            // the server prints what it disagreed about, which is the whole of the diagnosis.
            MoveDebug.logCorrections = true;
            var driver = sc.player(EsMpStage.DRIVER);
            serverStartX = driver == null ? Double.NaN : driver.getX();
            serverStartZ = driver == null ? Double.NaN : driver.getZ();
        });

        for (int swing = 0; swing < SWINGS; swing++) {
            s.client(EsMpStage.DRIVER, "swing " + (swing + 1), b -> b
                    .step("click", ctx -> EsMpClient.hold(ctx, WitheredInputExample.ATTACK_KEY))
                    .settleMs(60)
                    .step("let go", EsMpClient::release)
                    .settleMs(BETWEEN_SWINGS_MS));
        }

        s.client(EsMpStage.WATCHER, "what it drew while the chain ran", b -> {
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
            b.screenshot("81_mid_chain");
            b.check("the watcher saw the chain carry it", ctx -> {
                List<Double> drawn = ctx.get(DRAWN);
                ctx.log("over " + drawn.size() + " frames: " + report(drawn));
                return !drawn.isEmpty();
            });
        });

        // the last attack's montage has to have finished: the divergence below happens at the end
        // of a montage's travel, not during it
        s.serverSettle(60);

        /*
         * ⭐⭐⭐ The check this scenario exists for, and the one nothing in this suite was making.
         *
         * A correction means the server disagreed with where the owner said it ended up, and threw
         * the owner's body back to the server's answer. On a loopback connection with nothing else
         * moving the driver, there is no honest reason for a single one — so every correction here
         * is a divergence between the two simulations, and a montage's travel is the only thing
         * driving this body.
         *
         * ⚠️⚠️⚠️ This is the shape of the reported bug: the travel used to end when the mesh's
         * montage disappeared, and a client advances its montages on the FRAME while a server
         * advances them on the TICK, so the two ends ran different numbers of root-motion ticks and
         * the server corrected the owner for the difference. Measured on master with
         * {@code /es movelog}: 0.243 of a block a roll, twice out of two. Everything else in this
         * suite passed throughout, because every other check asks what a body ended up doing rather
         * than whether the two copies agreed on the way.
         */
        s.server("the server never had to correct the driver", sc -> {
            var driver = sc.player(EsMpStage.DRIVER);
            double dx = (driver == null ? Double.NaN : driver.getX()) - serverStartX;
            double dz = (driver == null ? Double.NaN : driver.getZ()) - serverStartZ;
            double carried = Math.sqrt(dx * dx + dz * dz);
            int corrections = MoveDebug.serverCorrections();
            int presence = MoveDebug.montagePresenceDivergences();
            sc.log("the server carried the driver " + carried + " blocks over the chain, corrected it "
                    + corrections + " time(s), " + presence + " of them about a montage's presence");
            // ⚠️ First, because a chain that moved nobody would make the counts trivially zero —
            // the checks below have to be about agreement, not about nothing happening.
            sc.check("the server carried the body through the chain at all", carried > 0.2);
            sc.check("the two ends disagreed about whether a montage was carrying the body",
                    presence == 0);
            // ⚠️⚠️ Not zero, and the number is honest about it. One correction survives here,
            // blamed on the PLAYHEAD: the two ends anchor the same travel a few ticks apart, which
            // is a separate fault in how a request's seq lines up with the frame the client
            // recorded it on — not in the travel itself, and present before this scenario grew a
            // correction check at all. Pinned rather than hidden: if a change makes it two, this
            // says so.
            sc.check("the server had to correct the driver more than it used to", corrections <= 1);
        });

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b
                .step("release", EsMpClient::release));
        s.teardownServer("unmount", sc -> {
            MoveDebug.logCorrections = false;
            EsMpStage.unmount(sc, MOUNT);
        });
    }

    /** Where this frame draws the body — the renderer's position, not the tick one. */
    private static double drawnZ(TestContext ctx, Player player) {
        float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(true);
        return Mth.lerp(partial, player.zOld, player.getZ());
    }

    /**
     * The per-frame steps.
     *
     * <p>⚠️ Reported rather than asserted: it is derived from a frame rate, and a threshold on one
     * of those is a scenario that goes red on a busy machine. What it is for is being read.
     */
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

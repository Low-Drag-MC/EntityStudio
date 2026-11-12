package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordInputExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Motion warping across the wire</b> (doc 34 §3.5): the driver's light attack lunges onto a pig,
 * and the warp target that aims it is <b>the server's</b>.
 *
 * <ul>
 *   <li>the driver's script sets the target as it predicts the play, the server's script sets its
 *       own as it serves the request, and the component replicates the server's set to <b>every</b>
 *       client — so the watcher, whose copy runs no key handler, holds the pig as {@code target}
 *       too, and sees the driver's body arrive beside it;</li>
 *   <li>⚠️⚠️ <b>a target the client made up does not stick</b>: the driver replaces its own target
 *       with a point off to the left the moment it sees its stage play, and still ends up beside
 *       the pig where the server put it. The driver's targets ride its requests now (doc 54), and
 *       the server holds each to its own of the same name: three blocks off a pig that stands still
 *       is past what the pig can have moved since the driver drew it, so the server's stands, the
 *       server's path corrects the body, and the server's set overwrites the invention. A client
 *       can only ever <i>propose</i> where a lunge goes.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_warp",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWarpScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId("hfman");
    private static final String MOUNT = "body";
    private static final String NAME = "HfMan";
    /** The pig: ahead (+Z) and to the driver's right (−X), past what one stage's animation travels. */
    private static final double PIG_AHEAD = 2.5;

    private static final double PIG_ASIDE = 1.2;
    /** Where the driver pretends the lunge should go: three blocks to its left. */
    private static final double INVENTED_ASIDE = 3.0;

    private static final String PIG_ID = "es.mp.warp.pig";
    private static final String BEFORE = "es.mp.warp.before";
    private static final String INVENTED = "es.mp.warp.invented";
    private static final String SERVER_X = "es.mp.warp.server_x";
    private static final String SERVER_Z = "es.mp.warp.server_z";
    private static final String MISSING =
            "this process has no " + PREFAB + " — the sword character comes from hf_man.glb, which is not "
                    + "in the repository. Build it with `gradlew runParTest -PldTest=es_sword -PldTestJobs=1`, then "
                    + "re-run runMpTest with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "warp", "movement", "replication", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the sword character", sc -> sc.check(MISSING, EsMpFixtures.has(PREFAB)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(PREFAB))));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);
        s.client(EsMpStage.DRIVER, "the driver wears it", b -> b.step("get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here and takes the controls", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(1_000)
                .step("let the controls settle before anything is pressed", ctx -> {}));
        s.client(EsMpStage.WATCHER, "the watcher can see it", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's tree reached this copy", ctx -> blueprintOn(ctx) != null)
                .step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME)));

        // 1. R: the blade out, so a click is an attack rather than a draw
        s.allClients("the driver draws the blade", b -> b.step("the driver presses R", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, SwordInputExample.DRAW_KEY);
                    }
                })
                .settleMs(150)
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "this copy's blueprint says the blade is out",
                        ctx -> EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, SwordCharacterExample.ARMED) > 0.5f)
                .timeoutMs(10_000)
                .waitUntil("and the draw is over", ctx -> {
                    var instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                }));

        // 2. a pig ahead and to the right, standing still
        s.server("a pig ahead of the driver, off to its right", sc -> {
            double x = EsMpStage.X - PIG_ASIDE;
            double z = EsMpStage.Z + PIG_AHEAD;
            EsMpStage.command(
                    sc,
                    String.format(
                            Locale.ROOT,
                            "summon minecraft:pig %.2f %.2f %.2f {NoAI:1b,Rotation:[180f,0f]}",
                            x,
                            EsMpStage.Y,
                            z));
        });
        s.allClients("every copy sees the pig, and remembers how far the driver is from it", b -> b.timeoutMs(15_000)
                .waitUntil("the pig reached this client", ctx -> pigNearDriver(ctx) != null)
                .step("measure", ctx -> {
                    Vec3 driver = driverPosition(ctx);
                    Entity pig = pigNearDriver(ctx);
                    ctx.require("the driver and the pig", driver != null && pig != null);
                    ctx.put(PIG_ID, pig.getId());
                    ctx.put(BEFORE, driver.subtract(pig.position()).horizontalDistance());
                    ctx.put(INVENTED, new Vec3(driver.x + INVENTED_ASIDE, driver.y, driver.z));
                }));

        // 3. the click: the driver aims and predicts; the server aims for itself and replicates
        s.allClients(
                "the driver clicks, and every copy holds the pig as the warp target — the watcher's came down the wire",
                b -> b.step("the driver clicks", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.hold(ctx, SwordInputExample.ATTACK_KEY);
                            }
                        })
                        .settleMs(150)
                        .step("holds it", ctx -> {})
                        .step("and lets go", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.release(ctx);
                            }
                        })
                        .timeoutMs(10_000)
                        .waitUntil(
                                "stage 1 plays on this copy — and the driver, seeing it, swaps its target for one it made up",
                                ctx -> {
                                    MontageInstance light = activeOn(ctx, NAME + SwordCharacterExample.LIGHT);
                                    ctx.log(who(ctx) + " light "
                                            + (light == null
                                                    ? null
                                                    : light.currentSection() + " key " + light.predictionKey()));
                                    if (light == null
                                            || !"1".equals(light.currentSection())
                                            || (isDriver(ctx) && light.predictionKey() == 0)) {
                                        return false;
                                    }
                                    if (isDriver(ctx)) {
                                        // ⚠️ The cheat: a target the server never set, written straight into this
                                        // client's component after the script aimed the real one. (By name, not
                                        // through mc().player: handing a LocalPlayer to a method typed Entity makes
                                        // the verifier load LocalPlayer, and the dedicated server has no such class —
                                        // the scenario then fails to register there at all.)
                                        MotionWarpingComponent warping =
                                                MotionWarpings.of(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME));
                                        Vec3 invented = ctx.get(INVENTED);
                                        ctx.require("the driver has a warping component", warping != null);
                                        warping.addOrUpdateWarpTargetFromLocation(
                                                SwordCharacterExample.WARP_TARGET, invented.x, invented.y, invented.z);
                                        ctx.log("driver invented a target at " + invented);
                                    }
                                    return true;
                                })
                        .timeoutMs(10_000)
                        .waitUntil("this copy holds the pig as 'target', following it", ctx -> {
                            WarpTarget target = targetOn(ctx);
                            Integer pig = ctx.get(PIG_ID);
                            ctx.log(who(ctx) + " target " + target);
                            return target != null && pig != null && target.entityId() == pig && target.isFollowing();
                        }));
        s.serverWaitUntil("the server's copy holds the pig too, by its own search", sc -> {
            MotionWarpingComponent warping = MotionWarpings.of(sc.player(EsMpStage.DRIVER));
            WarpTarget target = warping == null ? null : warping.findWarpTarget(SwordCharacterExample.WARP_TARGET);
            return target != null && target.isFollowing() && target.entityId() != 0;
        });

        // 4. where everybody ends up
        s.allClients("the swing is over on this copy", b -> b.timeoutMs(10_000).waitUntil("idle again", ctx -> {
            var instances = instancesOn(ctx);
            return instances != null && instances.isEmpty();
        }));
        s.serverWaitUntil("and on the server", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        // ⚠️ Fetched, not put: scratch is per process, a value the server puts is invisible to
        // every client — see MpKnockbackScenario
        s.fetch(SERVER_X, "where the server has the driver, east", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getX());
        s.fetch(SERVER_Z, "and south", Double.class, sc -> sc.player(EsMpStage.DRIVER)
                .getZ());
        s.allClients(
                "every copy has the driver beside the pig, where the server put it — not where the driver pretended",
                b -> b.check("closer to the pig by most of the gap, and not on top of it", ctx -> {
                            Vec3 driver = driverPosition(ctx);
                            Entity pig = pigNearDriver(ctx);
                            double before = ctx.get(BEFORE);
                            double now = driver == null || pig == null
                                    ? Double.NaN
                                    : driver.subtract(pig.position()).horizontalDistance();
                            ctx.log(who(ctx) + ": the pig was " + before + " away, is " + now + " now");
                            return now < before - 0.8 && now > 0.5;
                        })
                        .check("and nowhere near the invented point", ctx -> {
                            Vec3 driver = driverPosition(ctx);
                            Vec3 invented = ctx.get(INVENTED);
                            double off = driver == null || invented == null
                                    ? Double.NaN
                                    : driver.subtract(invented).horizontalDistance();
                            ctx.log(who(ctx) + ": " + off + " from the invented point");
                            return off > 2.0;
                        })
                        .check("and where the server has it", ctx -> {
                            Vec3 driver = driverPosition(ctx);
                            Double x = ctx.get(SERVER_X, null);
                            Double z = ctx.get(SERVER_Z, null);
                            double apart = driver == null || x == null || z == null
                                    ? Double.NaN
                                    : Math.hypot(driver.x - x, driver.z - z);
                            ctx.log(who(ctx) + ": client " + driver + ", server " + x + "/" + z + ": " + apart
                                    + " apart");
                            return apart < 0.5;
                        }));

        s.server("the pig goes away", sc -> EsMpStage.command(sc, "kill @e[type=minecraft:pig]"));
        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            EsMpStage.command(sc, "kill @e[type=minecraft:pig]");
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    private static boolean isDriver(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player != null
                && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName());
    }

    private static String who(TestContext ctx) {
        return isDriver(ctx) ? "driver" : "watcher";
    }

    /** The pig nearest the driver on this client, within reach of a lunge. */
    @Nullable
    private static Entity pigNearDriver(TestContext ctx) {
        var level = ctx.mc().level;
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        if (level == null || driver == null) {
            return null;
        }
        Entity nearest = null;
        double best = 36;
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof Pig && entity.isAlive() && entity.distanceToSqr(driver) < best) {
                best = entity.distanceToSqr(driver);
                nearest = entity;
            }
        }
        return nearest;
    }

    /** Where this client has the driver's body — its own, or the proxy it draws. */
    @Nullable
    private static Vec3 driverPosition(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : player.position();
    }

    /** The driver's warp target of the example's name, as this client's copy of the component holds it. */
    @Nullable
    private static WarpTarget targetOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        MotionWarpingComponent warping = player == null ? null : MotionWarpings.of(player);
        return warping == null ? null : warping.findWarpTarget(SwordCharacterExample.WARP_TARGET);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprintOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    @Nullable
    private static List<MontageInstance> instancesOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprintOn(ctx);
        return blueprint == null ? null : blueprint.montages().instances();
    }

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

    @Nullable
    private static AnimationBlueprintComponent serverBlueprint(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
    }
}

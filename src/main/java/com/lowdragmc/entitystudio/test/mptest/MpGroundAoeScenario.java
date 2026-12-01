package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.gui.editor.example.GroundReticle;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.target.PlayerViewPoints;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A circle on the ground, cast by one player and watched by another: doc 41 §17.10's gate, across real connections.
 * The driver holds G for the wither queen's ultimate, aims its circle, puts it down with a left click; the server
 * hurts who was inside the vortex's burst and not who was past it; the watcher sees the cast and never sees a circle.
 *
 * <p>What only this run can say: the aim crosses a real network (the driver's copy sends where it put the circle,
 * {@code server_set_replicated_target_data}, and a dedicated server decodes it and runs its own copy on to the
 * damage), the circle is the aiming player's alone (Unreal's reticle does not replicate), and the crosshair it is aimed
 * by is her shoulder camera's, which the driver's client tells the server of ({@code update_camera}): the server's view
 * of the driver goes through the spot the crosshair is on.
 *
 * <p>It needs the seeded library: the prefab is {@code es_ares_wither_queen}'s, built out of an imported model, so it
 * has to be in each run directory already, after a run of {@code es_ares_wither_queen} wrote it there:
 *
 * <pre>gradlew runMpTest -PldMpTest=es_mp_ground_aoe -PldMpSeedFrom=runs/uiTestShard0/ldlib2 -PldTestHeadless</pre>
 */
@LDLRegister(
        name = "es_mp_ground_aoe",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpGroundAoeScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(AresWitherQueenExample.PREFAB);
    private static final String MOUNT = "body";

    /** How far ahead of the driver the aim goes; the circle stands a footprint short of it. */
    private static final double AIM = 6.0;

    private static final double CENTRE = AIM - AresWitherQueenExample.AIM_FOOTPRINT;
    /** Enough for the burst to land and the pig to live: a pig that died would read as one never hit. */
    private static final float PIG_HEALTH = AresMoves.BLAST_DAMAGE * 3f;
    /** How far either side of the circle's middle the two inside stand. */
    private static final double ASIDE = 1.8;

    /** Every montage the watcher played, recorded by a listener rather than sampled. */
    private static final String WATCHER_SAW = "es.mp.aoe.watcher_saw";

    /** The three pigs, on the server: two inside the circle, one past it. */
    private final List<Integer> pigs = new ArrayList<>(3);

    private final List<Float> before = new ArrayList<>(3);

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "replication", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // Past the burst: five blocks aside stood 5.8 from where the circle goes, inside her pull (6) and her burst
        // (9); the watcher was drawn in and killed, and every scenario after this one that needs a watcher lost it
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -AresMoves.BLAST_RADIUS - 3, 2, 90f));
        s.serverSettle(20);
        s.server("mount the wither queen on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server's copy has its abilities", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && !system.abilities().isEmpty();
        });
        s.server("two pigs round where the circle will stand, one past it", sc -> {
            var level = sc.server().overworld();
            double x = EsMpStage.X;
            double z = EsMpStage.Z + CENTRE; // the driver faces +Z
            double[][] spots = {{x + ASIDE, z}, {x - ASIDE, z}, {x, z + AresMoves.BLAST_RADIUS + 2.0}};
            pigs.clear();
            before.clear();
            for (double[] spot : spots) {
                Pig pig = EntityType.PIG.create(level);
                if (pig == null) {
                    continue;
                }
                pig.goalSelector.removeAllGoals(goal -> true);
                pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(PIG_HEALTH);
                pig.setHealth(PIG_HEALTH);
                pig.moveTo(spot[0], EsMpStage.Y, spot[1], 0f, 0f);
                level.addFreshEntity(pig);
                pigs.add(pig.getId());
                before.add(pig.getHealth());
            }
            sc.check("three pigs", pigs.size() == 3);
        });
        s.serverSettle(10);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver, and listens for what it plays", b -> b.step(
                        "out of its own way, facing them", ctx -> {
                            EsMpClient.firstPerson(ctx);
                            EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                        })
                .timeoutMs(25_000)
                .waitUntil(
                        "the character has arrived on this client",
                        ctx -> EsMpClient.mountCount(ctx, EsMpStage.DRIVER_NAME) > 0
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null)
                .step("listen", ctx -> {
                    List<String> seen = new CopyOnWriteArrayList<>();
                    ctx.put(WATCHER_SAW, seen);
                    EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME)
                            .montages()
                            .addListener(new MontageListener() {
                                @Override
                                public void onMontageStarted(MontageInstance instance) {
                                    seen.add(instance.montage().name());
                                }
                            });
                }));

        // third person: the circle is aimed along the crosshair, and her controls are third-person only. Her camera
        // hangs off a shoulder arm, so the crosshair is not on the eyes' line: the view is turned until it is on the
        // spot
        s.client(EsMpStage.DRIVER, "the driver aims a circle", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null)
                .waitUntil(
                        "the crosshair is seen through her shoulder camera",
                        ctx -> PlayerViewPoints.localCamera() != null)
                .waitUntil(
                        "put the crosshair where it should go",
                        ctx -> EsMpClient.aimCrosshairAt(ctx, EsMpStage.X, EsMpStage.Y, EsMpStage.Z + AIM) < 0.05)
                // a settle is the wait after the next step: G held past the hold's threshold before it is let go
                .settleMs((int) (AresWitherQueenInput.HOLD_SECONDS * 1000) + 300)
                .step("hold G", ctx -> EsMpClient.hold(ctx, AresWitherQueenInput.SKILL_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(15_000)
                .waitUntil(
                        "a circle is up on this client",
                        ctx -> EsMpClient.reticleOf(ctx, EsMpStage.DRIVER_NAME) != null)
                .timeoutMs(5_000)
                .waitUntil("green, where the aim meets the ground", ctx -> {
                    var reticle = EsMpClient.reticleOf(ctx, EsMpStage.DRIVER_NAME);
                    ctx.log("circle "
                            + (reticle == null ? null : reticle.location() + " valid " + reticle.isTargetValid()));
                    return reticle != null
                            && reticle.isTargetValid()
                            && Math.abs(reticle.location().z - (EsMpStage.Z + CENTRE)) < 0.6
                            && Math.abs(reticle.location().x - EsMpStage.X) < 0.6;
                })
                .screenshot("90_the_circle"));
        s.serverWaitUntil("the server runs the ultimate too, waiting for where it is put", sc -> anyActive(sc));
        // The driver's client told the server where its camera is (ControllerComponent.serverUpdateCamera): the
        // server's
        // own view of the driver goes through the same spot as the crosshair, where its eyes' line alone would not
        s.timeoutMs(5_000)
                .serverWaitUntil(
                        "⭐ the server's view of the driver goes through the camera its client told it of",
                        sc -> serverMiss(sc, true) < 0.3);
        s.server("⭐ and on the spot the crosshair is, not along the eyes' line", sc -> {
            double through = serverMiss(sc, true);
            double eyes = serverMiss(sc, false);
            sc.check(
                    "through the camera " + String.format(Locale.ROOT, "%.2f", through)
                            + " from the spot, the eyes' line " + String.format(Locale.ROOT, "%.2f", eyes),
                    through < 0.3 && eyes > through + 0.25);
        });
        // The circle is the aiming player's alone, as Unreal's reticle is: nothing is sent to anybody else
        s.client(
                EsMpStage.WATCHER,
                "the watcher has no circle",
                b -> b.check(
                        "nothing stands in this world for it",
                        ctx -> EsMpClient.localPrefabs() == 0
                                && EsMpClient.reticleOf(ctx, EsMpStage.DRIVER_NAME) == null));

        // the click down for 120 ms: a settle is the wait after the step it comes before
        s.client(EsMpStage.DRIVER, "the driver puts it down", b -> b.settleMs(120)
                .step("left click", ctx -> EsMpClient.hold(ctx, GroundReticle.CONFIRM_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(5_000)
                .waitUntil(
                        "the circle is taken down",
                        ctx -> EsMpClient.reticleOf(ctx, EsMpStage.DRIVER_NAME) == null
                                && EsMpClient.localPrefabs() == 0));
        // the vortex rises 2.4 s into her montage and bursts 4.7 s after that
        s.timeoutMs(30_000)
                .serverWaitUntil("⭐ the two inside lose health", sc -> lostHealth(sc, 0) && lostHealth(sc, 1));
        s.server("⭐ and the one past it does not", sc -> sc.check("the far pig is untouched", !lostHealth(sc, 2)));
        s.client(EsMpStage.WATCHER, "the watcher saw the cast", b -> b.timeoutMs(10_000)
                .waitUntil("the driver's cast played here", ctx -> {
                    List<String> seen = ctx.get(WATCHER_SAW);
                    ctx.log("the watcher played " + seen);
                    return seen != null && seen.stream().anyMatch(name -> name.contains("Ultimate"));
                })
                .screenshot("91_the_watcher"));
        s.timeoutMs(30_000).serverWaitUntil("the ultimate is over", sc -> !anyActive(sc));
        // after a pass, a failure or an abort alike: a driver left holding G, aiming a circle or wearing her made the
        // next
        // scenario fail
        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back, put down any aim, first person", b -> b.step(
                        "release", EsMpClient::release)
                .step("cancel what it runs", EsMpClient::cancelOwnAbilities)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("cancel what she runs, take the pigs away and the character off", sc -> {
            AbilitySystemComponent system = system(sc);
            if (system != null) {
                system.cancelAllAbilities(null);
            }
            for (int id : pigs) {
                Entity pig = sc.server().overworld().getEntity(id);
                if (pig != null) {
                    pig.discard();
                }
            }
            pigs.clear();
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    /**
     * How far the server's view of the driver passes from the spot the crosshair was put on: through the camera the
     * driver's client told it of ({@code PlayerViewPoints}), or along the eyes' line alone. Infinite with no camera told.
     */
    private static double serverMiss(ServerContext sc, boolean throughTheCamera) {
        ControllerComponent controller = EsMpStage.driverController(sc);
        if (controller == null || controller.clientCamera() == null) {
            return Double.POSITIVE_INFINITY;
        }
        ServerPlayer driver = sc.player(EsMpStage.DRIVER);
        PlayerViewPoints.ViewPoint view = throughTheCamera
                ? PlayerViewPoints.of(driver)
                : new PlayerViewPoints.ViewPoint(driver.getEyePosition(), driver.getLookAngle());
        Vec3 to = new Vec3(EsMpStage.X, EsMpStage.Y, EsMpStage.Z + AIM).subtract(view.origin());
        double along = to.dot(view.direction());
        return along <= 0
                ? to.length()
                : to.subtract(view.direction().scale(along)).length();
    }

    private boolean lostHealth(ServerContext sc, int i) {
        if (i >= pigs.size()) {
            return false;
        }
        Entity pig = sc.server().overworld().getEntity(pigs.get(i));
        return pig instanceof LivingEntity living && living.getHealth() < before.get(i) - 0.01f;
    }

    /** Whether her ultimate runs on the server, found by its asset, which a library names in lower case. */
    private static boolean anyActive(ServerContext sc) {
        AbilitySystemComponent system = system(sc);
        if (system == null) {
            return false;
        }
        for (var spec : system.abilities()) {
            if (spec.isActive() && spec.def().id().toLowerCase(Locale.ROOT).contains("ultimate")) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static AbilitySystemComponent system(ServerContext sc) {
        return AbilitySystems.of(sc.player(EsMpStage.DRIVER));
    }
}

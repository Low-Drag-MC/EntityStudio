package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordInputExample;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.AttackReportEvent;
import com.lowdragmc.entitystudio.runtime.combat.AttackReports;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.Villager;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The steering player's client reports its blows, over a real connection</b> (doc 32 §10): the sword character's
 * first light stage at a man standing in front of it, on a dedicated server with a driver and a watcher.
 *
 * <ul>
 *   <li>The driver's copy of the damage window sends what it lands ({@code AttackReports.Outbox}); the watcher's copy
 *       of the same window sends nothing — it does not steer the body.</li>
 *   <li>The server bears the driver's report out ({@link AttackReportEvent}) — what crossed the wire named the play by
 *       the key the driver predicted it under, and the window by the notify both sides deliver it as.</li>
 *   <li>And the man takes the blow <b>once</b>: the report and the server's own sweep of the same window go through one
 *       ledger.</li>
 * </ul>
 *
 * <p>The game tests check each thing the server asks of a report ({@code AttackReportGameTest}); this is the two
 * processes agreeing on what a report is about.
 */
@LDLRegister(
        name = "es_mp_attack_reports",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAttackReportScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId("hfman");
    private static final String MOUNT = "body";
    private static final String NAME = "HfMan";
    private static final String SEEN_REPORTING = "es.mp.reports.seen";
    private static final String MISSING =
            "this process has no " + PREFAB + " — the sword character comes from hf_man.glb, which is not "
                    + "in the repository. Build it with `gradlew runParTest -PldTest=es_sword -PldTestJobs=1`, then re-run "
                    + "runMpTest with -PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    /** ⚠️ Fields, not the scratch map: every server segment runs in the one server process (MpColliderHitScenario). */
    private static volatile int manId = -1;

    private static final List<Boolean> borneOut = new CopyOnWriteArrayList<>();
    private static final List<Hit> taken = new CopyOnWriteArrayList<>();

    @Nullable
    private static volatile Consumer<AttackReportEvent> heard;

    @Nullable
    private static volatile AutoCloseable told;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "rpc", "combat", "needs-library")
                .scenarioTimeoutMs(240_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the sword character", sc -> sc.check(MISSING, EsMpFixtures.has(PREFAB)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(PREFAB))));
        s.server("stand the driver facing +Z, the watcher behind and aside", sc -> EsMpStage.stand(sc, 3, -5, 0f));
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
                .step("let the controls settle", ctx -> {}));
        s.client(EsMpStage.WATCHER, "the watcher can see it", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's tree reached this copy", ctx -> blueprintOn(ctx) != null)
                .step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME)));

        // the blade out first, as the character's own scenario does
        s.client(EsMpStage.DRIVER, "the driver draws the blade", b -> b.step(
                        "presses R", ctx -> EsMpClient.hold(ctx, SwordInputExample.DRAW_KEY))
                .settleMs(150)
                .step("lets go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil(
                        "the blade is out",
                        ctx -> EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, SwordCharacterExample.ARMED) > 0.5f)
                .timeoutMs(10_000)
                .waitUntil("and idle again", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                }));

        s.server(
                "a man a block and a half in front of the driver; listen for what is reported and what he takes",
                sc -> {
                    ServerPlayer driver = sc.player(EsMpStage.DRIVER);
                    Villager man = EntityType.VILLAGER.create(sc.level());
                    sc.check("a villager", man != null);
                    if (man == null) {
                        return;
                    }
                    man.setNoAi(true);
                    var health = man.getAttribute(Attributes.MAX_HEALTH);
                    if (health != null) {
                        health.setBaseValue(200);
                    }
                    man.setHealth(200f);
                    man.moveTo(driver.getX(), driver.getY(), driver.getZ() + 1.5, 180f, 0f);
                    sc.level().addFreshEntity(man);
                    manId = man.getId();
                    borneOut.clear();
                    taken.clear();
                    Consumer<AttackReportEvent> listener = event -> {
                        if (event.hit().attacker() == driver && event.hit().target() == man) {
                            // false: the server's own sweep had struck him already — the case that shows the one ledger
                            borneOut.add(event.hit().firstHitOnTarget());
                        }
                    };
                    NeoForge.EVENT_BUS.addListener(listener);
                    heard = listener;
                    told = Body.of(man).onTakeHit(hit -> {
                        if (hit.attacker() == driver && hit.authority()) {
                            taken.add(hit);
                        }
                    });
                });
        s.allClients("the man reached every client", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "he is here",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().player != null
                                && !ctx.mc()
                                        .level
                                        .getEntitiesOfClass(
                                                Villager.class,
                                                ctx.mc().player.getBoundingBox().inflate(16))
                                        .isEmpty()));

        s.allClients("the driver clicks; each copy's damage window does what its side does", b -> b.step(
                        "the driver clicks", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.hold(ctx, SwordInputExample.ATTACK_KEY);
                            }
                        })
                .settleMs(150)
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("this copy's damage window opens on the driver's body", ctx -> {
                    AttackWindow window = driversWindow(ctx);
                    if (window == null) {
                        return false;
                    }
                    // ⭐ the driver's copy reports; the watcher's, the same window on the same body, does not
                    ctx.put(SEEN_REPORTING, window.forward() instanceof AttackReports.Outbox);
                    ctx.log((isDriver(ctx) ? "driver" : "watcher") + " window reports: " + ctx.get(SEEN_REPORTING));
                    return true;
                })
                .check(
                        "the driver's copy sends its hits up, the watcher's does not",
                        ctx -> ctx.<Boolean>get(SEEN_REPORTING) == isDriver(ctx))
                .timeoutMs(10_000)
                .waitUntil("the first stage is over here", ctx -> {
                    MontageInstance light = activeOn(ctx, NAME + SwordCharacterExample.LIGHT);
                    return light == null;
                }));
        s.serverWaitUntil("the man took the blow", sc -> !taken.isEmpty());
        s.serverSettle(20);
        s.server("the driver's report was borne out, and the blow landed once", sc -> {
            LivingEntity man = sc.level().getEntity(manId) instanceof LivingEntity living ? living : null;
            sc.check("he is still there", man != null);
            sc.check(
                    "the server bore out what the driver's client reported (first on him: " + borneOut + ")",
                    !borneOut.isEmpty());
            // ⚠️ when the report came second (false above) this is the shared ledger at work; when it came first, the
            // server's own sweep of the same blow was the one turned away — either way one blow
            sc.check(
                    "one blow, not a blow and its report (" + taken + ", reported: "
                            + taken.stream().map(Hit::reported).toList() + ")",
                    taken.size() == 1);
        });

        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b.step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("stop listening, take the man away, hand the driver back", sc -> {
            Consumer<AttackReportEvent> listener = heard;
            if (listener != null) {
                NeoForge.EVENT_BUS.unregister(listener);
                heard = null;
            }
            AutoCloseable subscription = told;
            if (subscription != null) {
                try {
                    subscription.close();
                } catch (Exception ignored) {
                    // a subscription's close does not throw
                }
                told = null;
            }
            if (manId >= 0 && sc.level().getEntity(manId) != null) {
                sc.level().getEntity(manId).discard();
            }
            manId = -1;
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    private static boolean isDriver(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player != null
                && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName());
    }

    /** The damage window open on the driver's body as this client has it — its own, or the proxy it draws. */
    @Nullable
    private static AttackWindow driversWindow(TestContext ctx) {
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        if (driver == null) {
            return null;
        }
        for (AttackWindow window : OpenAttackWindows.view()) {
            if (window.info().attacker() == driver) {
                return window;
            }
        }
        return null;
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
}

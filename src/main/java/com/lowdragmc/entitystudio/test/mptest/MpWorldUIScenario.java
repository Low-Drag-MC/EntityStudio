package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A health bar over another player's head, on another machine.
 *
 * <p>The single-player scenarios cannot reach either half of this: there the client and the integrated server share
 * one process and one static field, so "a dedicated server never installs the client's answer" and "the numbers come
 * from what the server replicated" are both untested.
 *
 * <ul>
 *   <li>The dedicated server loads {@code WorldUIComponent}, builds the driver's tree with it in, and answers
 *       {@code userWidget()} with null: no client code reached, nothing thrown.</li>
 *   <li>The watcher builds its own interface for the driver's mount and draws it; when the server halves the driver's
 *       health, the fill halves on the watcher's screen. Nothing of the world UI replicates; the health does, as
 *       vanilla sends it, and the bar reads it there.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_world_ui",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpWorldUIScenario implements MPScenario {

    private static final String MOUNT = "hud";
    private static final ResourceLocation HEALTH_BAR =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "health_bar");

    private static final String SERVER_HAS_NO_WIDGET = "es.mp.world_ui.server_has_no_widget";
    private static final String RED_FULL = "es.mp.world_ui.red_full";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ui", "replication")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        // four blocks apart, the watcher to the south facing north, straight at the driver
        s.server("stand them apart, the watcher facing the driver", sc -> EsMpStage.stand(sc, 0, 4, 180f));
        s.serverSettle(20);
        s.server("mount the built-in health bar on the driver, at full health", sc -> {
            sc.player(EsMpStage.DRIVER).setHealth(sc.player(EsMpStage.DRIVER).getMaxHealth());
            EsMpStage.mount(sc, MOUNT, HEALTH_BAR, "additive");
        });
        s.serverWaitUntil("the dedicated server builds the tree, World UI and all", sc -> serverWorldUi(sc) != null);
        s.fetch(
                SERVER_HAS_NO_WIDGET,
                "whether the dedicated server has an interface to hand out",
                Boolean.class,
                sc -> {
                    WorldUIComponent ui = serverWorldUi(sc);
                    return ui != null && ui.userWidget() == null;
                });

        s.client(EsMpStage.WATCHER, "the watcher draws the driver's bar", b -> b.check(
                        "the dedicated server built the component and had no interface to give",
                        ctx -> Boolean.TRUE.equals(ctx.get(SERVER_HAS_NO_WIDGET)))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's World UI reaches this client",
                        ctx -> EsMpClient.worldUiOf(ctx, EsMpStage.DRIVER_NAME, MOUNT) != null)
                .step("look at the driver", ctx -> EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME))
                // The wait hangs off a step of its own: settleMs waits after the next step, so hung on the
                // measurement it would measure first and wait afterwards.
                .settleMs(1000)
                .step("let the first picture land", ctx -> {})
                .step("count the bar at full health", ctx -> ctx.put(RED_FULL, EsMpClient.barRedOnScreen(ctx)))
                .check("the bar is drawn over the driver", ctx -> {
                    int red = ctx.get(RED_FULL);
                    ctx.log("bar pixels at full health: " + red + ", the interface "
                            + (EsMpClient.worldUiOf(ctx, EsMpStage.DRIVER_NAME, MOUNT)
                                                    .userWidget()
                                            != null
                                    ? "is built"
                                    : "is not built"));
                    return red > 20;
                }));

        s.server("halve the driver's health", sc -> sc.player(EsMpStage.DRIVER)
                .setHealth(sc.player(EsMpStage.DRIVER).getMaxHealth() / 2f));

        s.client(EsMpStage.WATCHER, "the watcher sees it halve", b -> b.timeoutMs(10_000)
                // no logging in here: the predicate runs every frame
                .waitUntil("the fill halves on this screen", ctx -> {
                    double ratio = (double) EsMpClient.barRedOnScreen(ctx) / Math.max(1, ctx.<Integer>get(RED_FULL));
                    return ratio > 0.40 && ratio < 0.60;
                })
                .step("record the ratio", ctx -> {
                    int full = ctx.get(RED_FULL);
                    int half = EsMpClient.barRedOnScreen(ctx);
                    ctx.log("bar pixels: full=" + full + " half=" + half + " ratio="
                            + String.format(Locale.ROOT, "%.3f", (double) half / full));
                })
                .screenshot("mp_world_ui_half_health"));

        s.teardownServer("take the bar off and hand the players back", sc -> {
            EsMpStage.unmount(sc, MOUNT);
            sc.player(EsMpStage.DRIVER).setHealth(sc.player(EsMpStage.DRIVER).getMaxHealth());
            EsMpStage.creative(sc);
        });
    }

    @Nullable
    private static WorldUIComponent serverWorldUi(ServerContext sc) {
        PrefabInstance tree = ESEntityRuntime.instance(sc.player(EsMpStage.DRIVER), MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(WorldUIComponent.class);
    }
}

package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * A HUD worn by one player, on two machines: the wearer's screen shows it, the other player's does not — until the
 * other player spectates the wearer.
 *
 * <p>The single-player {@code es_hud} has the same rule against a villager it spectates; this is the shape a server
 * gives it, where the second screen belongs to another person and the HUD's tree reaches that machine with the mount:
 *
 * <ul>
 *   <li>The dedicated server loads {@code HUDComponent}, builds the driver's tree with it, and answers
 *       {@code userWidget()} with null: no client code reached, nothing thrown.</li>
 *   <li>The driver's own screen shows the HUD's panel; the watcher has the driver's HUD in its copy of the tree and
 *       neither draws it nor builds an interface for it.</li>
 *   <li>The watcher, spectating the driver, looks through the driver's body — and then it is the watcher's HUD too, as
 *       vanilla shows a spectated player's own hearts and hotbar.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_hud",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpHUDScenario implements MPScenario {

    private static final String MOUNT = "hud";
    private static final String SERVER_HAS_NO_WIDGET = "es.mp.hud.server_has_no_widget";

    /**
     * One HUD on one object, registered in every process: a mount names its prefab and each side builds it from its
     * own copy, and a dedicated server has no library to read one from.
     */
    private static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_mp_hud");

    /** What the HUD shows, built in code on each client: {@link EsMpClient#registerHudPanel}. */
    private static final ResourceLocation PANEL =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_mp_hud_panel");

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ui", "hud")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand them apart, the watcher facing the driver", sc -> EsMpStage.stand(sc, 0, 4, 180f));
        s.serverSettle(20);
        s.allClients(
                "the HUD's prefab and panel",
                b -> b.step("register them here", ctx -> {
                    registerPrefab();
                    EsMpClient.registerHudPanel(PANEL);
                }));
        s.server("the HUD's prefab on the dedicated server", sc -> registerPrefab());
        s.server("the driver wears the HUD", sc -> EsMpStage.mount(sc, MOUNT, PREFAB, "additive"));
        s.serverWaitUntil("the dedicated server builds the tree, HUD and all", sc -> serverHud(sc) != null);
        s.fetch(
                SERVER_HAS_NO_WIDGET,
                "whether the dedicated server has an interface to hand out",
                Boolean.class,
                sc -> {
                    HUDComponent hud = serverHud(sc);
                    return hud != null && hud.userWidget() == null;
                });

        s.client(EsMpStage.DRIVER, "the driver sees its own HUD", b -> b.check(
                        "the dedicated server built the component and had no interface to give",
                        ctx -> Boolean.TRUE.equals(ctx.get(SERVER_HAS_NO_WIDGET)))
                .step("show the GUI", ctx -> EsMpClient.showGui(ctx, true))
                .timeoutMs(20_000)
                .waitUntil(
                        "the panel is on this screen",
                        ctx -> EsMpClient.hudOf(ctx, EsMpStage.DRIVER_NAME, MOUNT) != null
                                && EsMpClient.hudPanelOnScreen(ctx) > 50)
                .screenshot("mp_hud_driver")
                .check("built here, once", ctx -> EsMpClient.hudInterfaces() == 1));

        s.client(EsMpStage.WATCHER, "the watcher does not", b -> b.step(
                        "show the GUI", ctx -> EsMpClient.showGui(ctx, true))
                .timeoutMs(20_000)
                .waitUntil(
                        "the driver's HUD reaches this client with the mount",
                        ctx -> EsMpClient.hudOf(ctx, EsMpStage.DRIVER_NAME, MOUNT) != null)
                // frames enough for anything that was going to draw it to have done so
                .waitMs(1000)
                .screenshot("mp_hud_watcher")
                .check("the driver's panel is not on this screen", ctx -> {
                    int pixels = EsMpClient.hudPanelOnScreen(ctx);
                    ctx.log("panel pixels on the watcher's screen: " + pixels);
                    return pixels == 0;
                })
                .check("and no interface was built for it here", ctx -> EsMpClient.hudInterfaces() == 0));

        s.server("the watcher spectates the driver", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            watcher.setGameMode(GameType.SPECTATOR);
            watcher.setCamera(sc.player(EsMpStage.DRIVER));
        });

        s.client(EsMpStage.WATCHER, "looking through the driver, the watcher sees the driver's HUD", b -> b.timeoutMs(
                        20_000)
                .waitUntil(
                        "the panel is on this screen now",
                        ctx -> ctx.mc().getCameraEntity() != ctx.mc().player && EsMpClient.hudPanelOnScreen(ctx) > 50)
                .screenshot("mp_hud_watcher_spectating")
                .check("built here now", ctx -> EsMpClient.hudInterfaces() == 1));

        s.teardownServer("stop spectating, take the HUD off and hand the players back", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            watcher.setCamera(watcher);
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
        s.teardownAllClients("hide the GUI again", b -> b.step("hide the GUI", ctx -> EsMpClient.showGui(ctx, false)));
    }

    private static void registerPrefab() {
        BuiltInPrefabs.register(PREFAB, () -> {
            ESObject root = new ESObject("UitestMpHud");
            HUDComponent hud = new HUDComponent();
            hud.setTemplate(AssetRef.of(PANEL.toString()));
            root.addComponent(hud);
            return root;
        });
    }

    @Nullable
    private static HUDComponent serverHud(ServerContext sc) {
        PrefabInstance tree = ESEntityRuntime.instance(sc.player(EsMpStage.DRIVER), MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(HUDComponent.class);
    }
}

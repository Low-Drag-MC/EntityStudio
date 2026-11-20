package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.gui.editor.example.HUDExample;
import com.lowdragmc.entitystudio.gui.editor.example.ReplicationExample;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDLayer;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * HUDs end to end (doc 68). Three HUDs on one prefab, each a flat colour at a known place so a pixel says which is on
 * top: a magenta panel and a cyan one overlapping it over vanilla's HUD, and a yellow strip along the bottom under it.
 * Looking straight up, so only sky is behind them; in creative, so there is a hotbar and no hearts. The harness runs
 * with the GUI hidden, so this shows it and hides it again.
 */
@LDLRegisterClient(
        name = "es_hud",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HUDScenario implements UIScenario {

    static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_hud");
    static final ResourceLocation MAGENTA = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_magenta");
    static final ResourceLocation CYAN = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_cyan");
    static final ResourceLocation STRIP = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_strip");
    static final String MOUNT = "hud";

    static final int MAGENTA_RGB = 0xFF00FF;
    static final int CYAN_RGB = 0x00FFFF;
    static final int YELLOW_RGB = 0xFFFF00;

    /** Gui-pixel points: magenta alone, cyan alone, and where the two overlap. */
    static final int[] MAGENTA_ONLY = {20, 20};

    static final int[] CYAN_ONLY = {90, 60};
    private static final int[] OVERLAP = {55, 40};

    /** How tall the yellow strip is, in gui pixels — over the hotbar's 22, so the hotbar sits inside it. */
    private static final int STRIP_HEIGHT = 30;

    private static final String HOME = "es.hud.home";
    private static final String CAMERA_TYPE = "es.hud.camera_type";
    private static final String GUI_SCALE = "es.hud.gui_scale";
    private static final String TOGGLE_BINDING = "es.hud.toggle_binding";
    private static final String MAGENTA_UI = "es.hud.magenta_ui";
    private static final String EXAMPLE = "es.hud.example";
    private static final String EDGE_BARE = "es.hud.edge_bare";

    /** The example's name in the library: not {@code /es example hud}'s own, so an author's copy is never touched. */
    private static final String EXAMPLE_NAME = "UitestHudExample";

    private static final String REPLICATION = "es.hud.replication";
    private static final String REPLICATION_NAME = "UitestReplicationExample";

    private static final int WHITE_RGB = 0xFFFFFF;

    private record Home(float yaw, float pitch, GameType gameMode) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "ui", "hud")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.server(
                        "remember how the player looked and played",
                        sc -> sc.put(
                                HOME,
                                new Home(
                                        sc.player().getYRot(),
                                        sc.player().getXRot(),
                                        sc.player().gameMode.getGameModeForPlayer())))
                .step("remember the camera, the gui scale and the HUDs' key", ctx -> {
                    ctx.put(CAMERA_TYPE, ctx.mc().options.getCameraType());
                    ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
                    ctx.put(TOGGLE_BINDING, HUDs.TOGGLE_KEY.getKey());
                })
                .step("register the three test HUDs and their prefab", ctx -> register())
                .step("show the GUI, as a player has it, in first person", ctx -> {
                    ctx.mc().options.hideGui = false;
                    ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
                });
        teardown(s);

        s.setGameMode(GameType.CREATIVE)
                .server("look straight up, at nothing but sky", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, -90f);
                })
                .server("wear the HUDs", sc -> run(sc, "es mount @s " + MOUNT + " " + PREFAB + " additive"))
                .timeoutMs(20_000)
                .waitUntil(
                        "all three are on the screen",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && is(ctx, CYAN_ONLY, CYAN_RGB)
                                && is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .check("the client built exactly the three", ctx -> HUDs.liveCount() == 3)
                .check("the higher Z Order is on top where they overlap", ctx -> is(ctx, OVERLAP, CYAN_RGB))
                .check(
                        "the strip spans the root's bottom edge, both corners: the root is the whole screen",
                        ctx -> is(ctx, bottomLeft(ctx), YELLOW_RGB) && is(ctx, bottomRight(ctx), YELLOW_RGB))
                .check(
                        "and vanilla's hotbar is drawn over it, the strip being below vanilla's HUD",
                        ctx -> !is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .check("Is Widget Visible says so", ctx -> hud(ctx, MAGENTA).isWidgetVisible());

        // ---- the order is Z Order's, not the tree's
        s.step("raise magenta's Z Order over cyan's", ctx -> hud(ctx, MAGENTA).setZOrder(10))
                .timeoutMs(5_000)
                .waitUntil("magenta is on top where they overlap", ctx -> is(ctx, OVERLAP, MAGENTA_RGB))
                .step("and put it back", ctx -> hud(ctx, MAGENTA).setZOrder(0))
                .timeoutMs(5_000)
                .waitUntil("cyan is on top again", ctx -> is(ctx, OVERLAP, CYAN_RGB));

        // ---- hiding a layer: the hotbar goes, the strip under it shows through — while the hiding HUD shows
        s.step("magenta hides the hotbar", ctx -> hud(ctx, MAGENTA).setGuiLayerHidden("minecraft:hotbar", true))
                .timeoutMs(5_000)
                .waitUntil("the strip shows where the hotbar was", ctx -> is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .step("show magenta only in third person — it is off the screen in first", ctx -> hud(ctx, MAGENTA)
                        .setPerspective(PerspectiveFilter.THIRD_PERSON))
                .timeoutMs(5_000)
                .waitUntil(
                        "magenta is gone, and so is its hiding: the hotbar is back",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .check("Is Widget Visible says it is not on the screen", ctx -> !hud(ctx, MAGENTA)
                        .isWidgetVisible())
                .step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK))
                .timeoutMs(5_000)
                .waitUntil(
                        "magenta is back, and the hotbar hidden again",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .step("first person, magenta in every perspective, the hotbar drawn", ctx -> {
                    ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
                    HUDComponent magenta = hud(ctx, MAGENTA);
                    magenta.setPerspective(PerspectiveFilter.ANY);
                    magenta.setGuiLayerHidden("minecraft:hotbar", false);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "back where it started",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .step("magenta lists the layer it is drawn in among those it hides", ctx -> hud(ctx, MAGENTA)
                        .setGuiLayerHidden(HUDs.ABOVE_LAYER.toString(), true))
                .frames(5)
                .check(
                        "that layer is never hidden: magenta and cyan are still drawn",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && is(ctx, CYAN_ONLY, CYAN_RGB))
                .step("and off the list again", ctx -> hud(ctx, MAGENTA)
                        .setGuiLayerHidden(HUDs.ABOVE_LAYER.toString(), false));

        // ---- switched off, a HUD lets go of its interface; switched on, it is built again
        s.step("switch magenta off", ctx -> hud(ctx, MAGENTA).setEnabled(false))
                .timeoutMs(5_000)
                .waitUntil(
                        "its interface is let go of, and it is off the screen",
                        ctx -> HUDs.liveCount() == 2 && !is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("switch it on", ctx -> hud(ctx, MAGENTA).setEnabled(true))
                .timeoutMs(5_000)
                .waitUntil("built again and drawn", ctx -> HUDs.liveCount() == 3 && is(ctx, MAGENTA_ONLY, MAGENTA_RGB));

        // ---- Set Widget on this side: shown in place of what the reference names until unwired
        s.step("hand cyan a yellow panel of its size", ctx -> hud(ctx, CYAN)
                        .setWidget(panel(40, 30, 60, 40, 0xFF000000 | YELLOW_RGB)))
                .timeoutMs(5_000)
                .waitUntil("the handed-in panel is drawn", ctx -> is(ctx, CYAN_ONLY, YELLOW_RGB))
                .check("Get User Widget Object answers", ctx -> hud(ctx, CYAN).userWidget() != null)
                .step("unwire it", ctx -> hud(ctx, CYAN).setWidget(null))
                .timeoutMs(5_000)
                .waitUntil("cyan's own is back", ctx -> is(ctx, CYAN_ONLY, CYAN_RGB));

        // ---- an interface that throws while drawn: put aside, and the HUDs drawn after it are untouched (its pose,
        // scissor and depth do not leak into them)
        s.step("hand magenta an interface that throws", ctx -> hud(ctx, MAGENTA).setWidget(throwing()))
                .timeoutMs(5_000)
                .waitUntil("it is put aside", ctx -> hud(ctx, MAGENTA).userWidget() == null)
                .check(
                        "cyan, drawn after it in the same layer, and the strip are drawn as ever",
                        ctx -> is(ctx, CYAN_ONLY, CYAN_RGB) && is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .check("and magenta is not on the screen", ctx -> !hud(ctx, MAGENTA)
                        .isWidgetVisible())
                .step("unwire it", ctx -> hud(ctx, MAGENTA).setWidget(null))
                .timeoutMs(5_000)
                .waitUntil("magenta's own is built and drawn again", ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB));

        // ---- a screen over the game: drawn under it as the hotbar is, unless the HUD says not to be
        s.step("open a screen that leaves the game in view", ctx -> ctx.mc().setScreen(new ClearScreen()))
                .timeoutMs(5_000)
                .waitUntil(
                        "all three are drawn under it",
                        ctx -> ctx.mc().screen instanceof ClearScreen
                                && is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && is(ctx, CYAN_ONLY, CYAN_RGB)
                                && is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .step("magenta hides the hotbar, and is not drawn under screens", ctx -> {
                    HUDComponent magenta = hud(ctx, MAGENTA);
                    magenta.setGuiLayerHidden("minecraft:hotbar", true);
                    magenta.setShowUnderScreens(false);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "magenta is gone while the screen is open, cyan is not, and the hotbar is drawn",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && is(ctx, CYAN_ONLY, CYAN_RGB)
                                && !is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .check("Is Widget Visible says it is not on the screen", ctx -> !hud(ctx, MAGENTA)
                        .isWidgetVisible())
                .step("close the screen", ctx -> ctx.mc().setScreen(null))
                .timeoutMs(5_000)
                .waitUntil(
                        "magenta is back, and the hotbar hidden again",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && is(ctx, hotbarMiddle(ctx), YELLOW_RGB))
                .step("magenta under screens again, the hotbar drawn", ctx -> {
                    HUDComponent magenta = hud(ctx, MAGENTA);
                    magenta.setShowUnderScreens(true);
                    magenta.setGuiLayerHidden("minecraft:hotbar", false);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "back where it started",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, hotbarMiddle(ctx), YELLOW_RGB));

        // ---- the GUI hidden — by F1, or by anything else that hides it — takes them off, as it does vanilla's HUD
        s.step("hide the GUI, as F1 does", ctx -> ctx.mc().options.hideGui = true)
                .timeoutMs(5_000)
                .waitUntil(
                        "none of the three is drawn",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && !is(ctx, CYAN_ONLY, CYAN_RGB)
                                && !is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .step("show it again", ctx -> ctx.mc().options.hideGui = false)
                .timeoutMs(5_000)
                .waitUntil(
                        "all three are back",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && is(ctx, bottomLeft(ctx), YELLOW_RGB));

        // ---- the HUDs' key, a key mapping. A real key goes through vanilla's KeyboardHandler, which clicks the
        // mappings
        // on it in game; the run's input gate drops real keys, so they are clicked here as KeyboardHandler would. On
        // F1,
        // its default, it is vanilla's F1 and adds no switch of its own: one would fall out of step with vanilla's
        s.step("click it on F1", ctx -> click(GLFW.GLFW_KEY_F1))
                // ticks enough for a click to have been taken
                .waitMs(300)
                .check(
                        "nothing of its own changes: on F1 the HUDs go with vanilla's GUI",
                        ctx -> !HUDs.hidden() && is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                // bound to a key of its own in Controls, it takes the HUDs alone off
                .step("bind it to keypad 0", ctx -> bindToggle(GLFW.GLFW_KEY_KP_0))
                .step("keypad 0", ctx -> click(GLFW.GLFW_KEY_KP_0))
                .timeoutMs(5_000)
                .waitUntil(
                        "the HUDs are off, vanilla's GUI is not",
                        ctx -> HUDs.hidden()
                                && !ctx.mc().options.hideGui
                                && !is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && !is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .step("keypad 0 again", ctx -> click(GLFW.GLFW_KEY_KP_0))
                .timeoutMs(5_000)
                .waitUntil(
                        "all three are back",
                        ctx -> is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .step("hide the GUI", ctx -> ctx.mc().options.hideGui = true)
                .timeoutMs(5_000)
                .waitUntil(
                        "a hidden GUI still hides them",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .step("show it again", ctx -> ctx.mc().options.hideGui = false)
                // in game only, as vanilla's F1
                .step("open a screen, then keypad 0", ctx -> {
                    ctx.mc().setScreen(new ClearScreen());
                    click(GLFW.GLFW_KEY_KP_0);
                })
                .waitMs(300)
                .check(
                        "under a screen the key does nothing",
                        ctx -> !HUDs.hidden() && is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("close the screen; keypad 0 takes them off", ctx -> {
                    ctx.mc().setScreen(null);
                    click(GLFW.GLFW_KEY_KP_0);
                })
                .timeoutMs(5_000)
                .waitUntil("off", ctx -> HUDs.hidden() && !is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("bind it back to F1", ctx -> bindToggle(GLFW.GLFW_KEY_F1))
                .timeoutMs(5_000)
                .waitUntil(
                        "back on F1 it is vanilla's F1 again, and the HUDs are back",
                        ctx -> !HUDs.hidden() && is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("bind it to keypad 0 and take the HUDs off", ctx -> {
                    bindToggle(GLFW.GLFW_KEY_KP_0);
                    click(GLFW.GLFW_KEY_KP_0);
                })
                .timeoutMs(5_000)
                .waitUntil("off", ctx -> HUDs.hidden() && !is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("unbind it", ctx -> {
                    HUDs.TOGGLE_KEY.setKey(InputConstants.UNKNOWN);
                    KeyMapping.resetMapping();
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "unbound, nothing could switch them back on: they are on",
                        ctx -> !HUDs.hidden() && is(ctx, MAGENTA_ONLY, MAGENTA_RGB))
                .step("the key back on F1", ctx -> bindToggle(GLFW.GLFW_KEY_F1));

        // ---- the root is the screen whatever a template gives it, min and max sizes too
        s.step("hand the strip a root at most 50 by 50", ctx -> hud(ctx, STRIP).setWidget(clampedStrip()))
                .timeoutMs(5_000)
                .waitUntil(
                        "the strip still reaches both bottom corners",
                        ctx -> is(ctx, bottomLeft(ctx), YELLOW_RGB) && is(ctx, bottomRight(ctx), YELLOW_RGB))
                .step("unwire it", ctx -> hud(ctx, STRIP).setWidget(null));

        // ---- another gui scale: the same interfaces laid out again over the new screen
        s.step("note magenta's interface, then gui scale 3", ctx -> {
                    ctx.put(MAGENTA_UI, hud(ctx, MAGENTA).userWidget());
                    setGuiScale(ctx, 3);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "the strip still reaches both bottom corners",
                        ctx -> is(ctx, bottomLeft(ctx), YELLOW_RGB) && is(ctx, bottomRight(ctx), YELLOW_RGB))
                .check(
                        "laid out again, not built again: the same interface",
                        ctx -> ctx.get(MAGENTA_UI) != null && hud(ctx, MAGENTA).userWidget() == ctx.get(MAGENTA_UI))
                .step("gui scale 2", ctx -> setGuiScale(ctx, 2));

        // ---- let go of with the mount
        s.server("take the HUDs off", sc -> run(sc, "es unmount @s " + MOUNT))
                .timeoutMs(5_000)
                .waitUntil("every interface is let go of", ctx -> HUDs.liveCount() == 0)
                .check(
                        "and nothing of them is on the screen",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, bottomLeft(ctx), YELLOW_RGB));

        // ---- a template from the library is a HUD as readily as a factory: the example's crosshair and frame.
        // Looking down at the ground, which holds still, so the frame is measured against the same pixel without it.
        s.server("look straight down", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 90f);
                })
                .waitMs(500)
                .step("note the edge of the screen without the frame", ctx -> ctx.put(EDGE_BARE, edge(ctx)))
                .step(
                        "build the HUD example into the library",
                        ctx -> ctx.put(EXAMPLE, HUDExample.install(EXAMPLE_NAME)))
                .server("wear the example", sc -> {
                    HUDExample.Built built = sc.get(EXAMPLE);
                    run(sc, "es mount @s " + MOUNT + " " + built.prefab() + " additive");
                })
                .timeoutMs(20_000)
                .waitUntil(
                        "the crosshair template is drawn on the middle of the screen",
                        ctx -> isAt(ctx, guiWidth(ctx) / 2.0, guiHeight(ctx) / 2.0, WHITE_RGB))
                .check("and the frame template darkens the edge of the screen", ctx -> {
                    int bare = brightness(ctx.get(EDGE_BARE));
                    int framed = brightness(edge(ctx));
                    ctx.log("edge brightness: bare " + bare + ", framed " + framed);
                    // half-transparent black: about half; a quarter off is far from either the frame missing or not
                    return bare > 20 && framed < bare * 0.75;
                })
                // what the editor's save does; the HUD's re-check reads the library without rescanning its folders
                .step("save the frame's template over the crosshair's, through the library", ctx -> {
                    var library = ResourceFolders.library(UIResource.INSTANCE);
                    ctx.require("the UI library", library != null);
                    UITemplate frame = library.getResource(library.createSubPath(EXAMPLE_NAME + "Frame"));
                    ctx.require("the frame's template", frame != null);
                    library.addResource(library.createSubPath(EXAMPLE_NAME + "Crosshair"), frame);
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "the HUD takes the re-saved template: no crosshair in the middle",
                        ctx -> !isAt(ctx, guiWidth(ctx) / 2.0, guiHeight(ctx) / 2.0, WHITE_RGB))
                .server("take the example off", sc -> run(sc, "es unmount @s " + MOUNT))
                .timeoutMs(5_000)
                .waitUntil("its interfaces are let go of", ctx -> HUDs.liveCount() == 0);

        // ---- a number only the server counts, on a HUD: the replication example. The server's Seconds reaches this
        // client through the replicated variable, and its On Rep Notify writes the label; this copy counts nothing.
        s.step(
                        "build the replication example into the library",
                        ctx -> ctx.put(REPLICATION, ReplicationExample.install(REPLICATION_NAME)))
                .server("wear it", sc -> {
                    ReplicationExample.Built built = sc.get(REPLICATION);
                    run(sc, "es mount @s " + MOUNT + " " + built.prefab() + " additive");
                })
                .timeoutMs(20_000)
                .waitUntil("the label shows the server's count, two seconds in", ctx -> {
                    String text = secondsLabel(ctx);
                    return text != null && text.matches("Server seconds: ([2-9]|\\d\\d+)");
                })
                .check("this copy never counted: its Timer was never set", ctx -> {
                    ScriptComponent script = ESEntityRuntime.find(ctx.mc().player, ScriptComponent.class);
                    return script != null
                            && script.runner() != null
                            && script.runner().variable("Timer") == null;
                })
                .server("take it off", sc -> run(sc, "es unmount @s " + MOUNT))
                .timeoutMs(5_000)
                .waitUntil("its interface is let go of", ctx -> HUDs.liveCount() == 0);

        // ---- whose screen: the body the camera is on
        s.setGameMode(GameType.SPECTATOR)
                .server("a villager wearing the HUDs, in front of the camera", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    run(sc, "kill @e[type=minecraft:villager]");
                    run(sc, "summon minecraft:villager ~ ~ ~3 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
                })
                .serverTicks(5)
                .server(
                        "mount the HUDs on the villager",
                        sc -> run(sc, "es mount @e[type=minecraft:villager,limit=1] " + MOUNT + " " + PREFAB))
                .timeoutMs(20_000)
                .waitUntil("the villager's HUDs reach this client", ctx -> villagerHuds(ctx) == 3)
                // frames enough for anything that was going to draw them to have done so
                .waitMs(500)
                .check(
                        "they are not on this screen: the camera is not on the villager",
                        ctx -> !is(ctx, MAGENTA_ONLY, MAGENTA_RGB) && !is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .check("and not even built on this machine", ctx -> HUDs.liveCount() == 0)
                .check("nor for a script asking for its interface, or handing it one", ctx -> {
                    HUDComponent hud = villagerHud(ctx);
                    return hud != null
                            && hud.userWidget() == null
                            && !hud.setWidget(panel(0, 0, 10, 10, 0xFF000000 | YELLOW_RGB))
                            && HUDs.liveCount() == 0;
                })
                .server("spectate the villager", sc -> run(sc, "spectate @e[type=minecraft:villager,limit=1]"))
                .timeoutMs(10_000)
                .waitUntil(
                        "looking through the villager, its HUDs are on the screen",
                        ctx -> ctx.mc().getCameraEntity() instanceof Villager
                                && is(ctx, MAGENTA_ONLY, MAGENTA_RGB)
                                && is(ctx, bottomLeft(ctx), YELLOW_RGB))
                .check("and a script asking for one's interface is given it", ctx -> {
                    HUDComponent hud = villagerHud(ctx);
                    return hud != null && hud.userWidget() != null;
                })
                .server("stop spectating", sc -> run(sc, "spectate"))
                .timeoutMs(10_000)
                .waitUntil(
                        "back in the player's own view, they are gone",
                        ctx -> ctx.mc().getCameraEntity() == ctx.mc().player && !is(ctx, MAGENTA_ONLY, MAGENTA_RGB));
    }

    /** Everything put back, red or green: the GUI hidden again, the camera, the gui scale, the game mode, the view. */
    private static void teardown(ScenarioBuilder s) {
        s.teardownServer("take the HUDs and the villager away, and the player's game mode and view back", sc -> {
                    run(sc, "spectate");
                    run(sc, "es unmount @s " + MOUNT);
                    run(sc, "kill @e[type=minecraft:villager]");
                    Home home = sc.get(HOME);
                    if (home != null) {
                        sc.player().setGameMode(home.gameMode());
                        var player = sc.player();
                        player.connection.teleport(
                                player.getX(), player.getY(), player.getZ(), home.yaw(), home.pitch());
                    }
                })
                .teardown("take the example's templates and prefab back out of the library", ctx -> {
                    HUDExample.Built built = ctx.get(EXAMPLE);
                    if (built == null) {
                        return;
                    }
                    var library = ResourceFolders.library(UIResource.INSTANCE);
                    if (library != null) {
                        library.removeResource(library.createSubPath(EXAMPLE_NAME + "Crosshair"));
                        library.removeResource(library.createSubPath(EXAMPLE_NAME + "Frame"));
                    }
                    EsFixtures.deletePrefab(ctx, built.prefab());
                })
                .teardown("and the replication example's panel, script and prefab", ctx -> {
                    ReplicationExample.Built built = ctx.get(REPLICATION);
                    if (built == null) {
                        return;
                    }
                    var panels = ResourceFolders.library(UIResource.INSTANCE);
                    if (panels != null) {
                        panels.removeResource(panels.createSubPath(REPLICATION_NAME + "Panel"));
                    }
                    var scripts = ResourceFolders.library(ScriptResource.INSTANCE);
                    if (scripts != null) {
                        scripts.removeResource(scripts.createSubPath(REPLICATION_NAME + "Script"));
                    }
                    EsFixtures.deletePrefab(ctx, built.prefab());
                })
                .teardown("no screen left open, the HUDs on, their key as it was", ctx -> {
                    if (ctx.mc().screen != null) {
                        ctx.mc().setScreen(null);
                    }
                    if (HUDs.hidden()) {
                        // taken on the next tick, in game — no screen is open now: a click on the key bound elsewhere
                        // switches them back on, and a key back on F1 drops its own switch there anyway
                        KeyMapping.click(HUDs.TOGGLE_KEY.getKey());
                    }
                    InputConstants.Key binding = ctx.get(TOGGLE_BINDING);
                    if (binding != null) {
                        HUDs.TOGGLE_KEY.setKey(binding);
                        KeyMapping.resetMapping();
                    }
                })
                .teardown("hide the GUI again, and the camera and the gui scale as they were", ctx -> {
                    ctx.mc().options.hideGui = true;
                    CameraType camera = ctx.get(CAMERA_TYPE);
                    if (camera != null) {
                        ctx.mc().options.setCameraType(camera);
                    }
                    Integer scale = ctx.get(GUI_SCALE);
                    if (scale != null) {
                        setGuiScale(ctx, scale);
                    }
                });
    }

    /** The three HUDs and the prefab wearing them. Idempotent: both registries keep the first registration. */
    static void register() {
        UIProviders.register(MAGENTA, component -> panel(10, 10, 60, 40, 0xFF000000 | MAGENTA_RGB));
        UIProviders.register(CYAN, component -> panel(40, 30, 60, 40, 0xFF000000 | CYAN_RGB));
        UIProviders.register(STRIP, component -> strip(STRIP_HEIGHT, 0xFF000000 | YELLOW_RGB));
        BuiltInPrefabs.register(PREFAB, () -> {
            ESObject root = new ESObject("UitestHud");
            // the tree's order is magenta, cyan, strip: cyan over magenta is Z Order's doing, not the order of the
            // tree, because raising magenta's puts it on top with the tree unchanged
            root.addComponent(hud(MAGENTA, 0, HUDLayer.ABOVE_VANILLA));
            root.addComponent(hud(CYAN, 5, HUDLayer.ABOVE_VANILLA));
            root.addComponent(hud(STRIP, 0, HUDLayer.BELOW_VANILLA));
            return root;
        });
    }

    private static HUDComponent hud(ResourceLocation ui, int zOrder, HUDLayer layer) {
        HUDComponent hud = new HUDComponent();
        hud.setTemplate(AssetRef.of(ui.toString()));
        hud.setZOrder(zOrder);
        hud.setLayer(layer);
        return hud;
    }

    /** A flat panel at a gui-pixel rectangle on a root with no size of its own — the HUD gives it the screen. */
    public static UI panel(int left, int top, int width, int height, int argb) {
        UIElement root = new UIElement();
        UIElement panel = new UIElement();
        panel.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(left);
            layout.top(top);
            layout.width(width);
            layout.height(height);
        });
        panel.style(style -> style.backgroundTexture(new ColorRectTexture(argb)));
        root.addChild(panel);
        return UI.of(root);
    }

    private static UI throwing() {
        UIElement root = new UIElement();
        UIElement element = new UIElement() {
            @Override
            public void drawBackgroundAdditional(GUIContext guiContext) {
                throw new IllegalStateException("es_hud: an interface that fails to draw, on purpose");
            }
        };
        element.layout(layout -> {
            layout.width(20);
            layout.height(20);
        });
        root.addChild(element);
        return UI.of(root);
    }

    /** {@link #strip} on a root that may be no bigger than 50 by 50. */
    private static UI clampedStrip() {
        UI ui = strip(STRIP_HEIGHT, 0xFF000000 | YELLOW_RGB);
        ui.rootElement.layout(layout -> {
            layout.maxWidth(50);
            layout.maxHeight(50);
        });
        return ui;
    }

    /** A strip pinned to the root's bottom edge, the root's width — on screen only if the root is the screen. */
    private static UI strip(int height, int argb) {
        UIElement root = new UIElement();
        UIElement strip = new UIElement();
        strip.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(0);
            layout.bottom(0);
            layout.widthPercent(100);
            layout.height(height);
        });
        strip.style(style -> style.backgroundTexture(new ColorRectTexture(argb)));
        root.addChild(strip);
        return UI.of(root);
    }

    /** What the replication example's label says on this client, or null before its interface is built. */
    @Nullable
    private static String secondsLabel(TestContext ctx) {
        PrefabInstance tree = ctx.mc().player == null ? null : ESEntityRuntime.instance(ctx.mc().player, MOUNT);
        HUDComponent hud = tree == null ? null : tree.root().getComponentInChildren(HUDComponent.class);
        ModularUI ui = hud == null ? null : hud.userWidget();
        UIElement found = ui == null ? null : byId(ui.ui.rootElement, ReplicationExample.LABEL);
        return found instanceof Label label && label.getValue() != null
                ? label.getValue().getString()
                : null;
    }

    @Nullable
    private static UIElement byId(UIElement element, String id) {
        if (id.equals(element.getId())) {
            return element;
        }
        for (UIElement child : element.getChildren()) {
            UIElement found = byId(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The client's copy of the HUD showing {@code ui}, on the player's mount. */
    static HUDComponent hud(TestContext ctx, ResourceLocation ui) {
        PrefabInstance tree = ctx.mc().player == null ? null : ESEntityRuntime.instance(ctx.mc().player, MOUNT);
        ctx.require("the player wears the HUDs on this client", tree != null);
        List<HUDComponent> huds = tree.root().getComponentsInChildren(HUDComponent.class, new ArrayList<>());
        for (HUDComponent hud : huds) {
            if (hud.template().ref().equals(ui.toString())) {
                return hud;
            }
        }
        ctx.require("the HUD showing " + ui + " is on the player", false);
        return huds.getFirst();
    }

    /** How many HUDs the villager wears on this client's copy of it — 0 until its mount arrives. */
    private static int villagerHuds(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return 0;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Villager) {
                PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
                return tree == null
                        ? 0
                        : tree.root()
                                .getComponentsInChildren(HUDComponent.class, new ArrayList<>())
                                .size();
            }
        }
        return 0;
    }

    @Nullable
    private static HUDComponent villagerHud(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Villager) {
                PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
                return tree == null ? null : tree.root().getComponentInChildren(HUDComponent.class);
            }
        }
        return null;
    }

    static int[] bottomLeft(TestContext ctx) {
        return new int[] {4, guiHeight(ctx) - 4};
    }

    private static int[] bottomRight(TestContext ctx) {
        return new int[] {guiWidth(ctx) - 4, guiHeight(ctx) - 4};
    }

    /** The middle of the hotbar: 182 by 22 gui pixels, centred on the bottom edge. */
    static int[] hotbarMiddle(TestContext ctx) {
        return new int[] {guiWidth(ctx) / 2, guiHeight(ctx) - 11};
    }

    private static int guiWidth(TestContext ctx) {
        return ctx.mc().getWindow().getGuiScaledWidth();
    }

    private static int guiHeight(TestContext ctx) {
        return ctx.mc().getWindow().getGuiScaledHeight();
    }

    /**
     * Whether the frame at a gui-pixel point is this colour, give or take the framebuffer's rounding. A flat colour
     * drawn by the GUI comes out exact; anything blended over it, or under it, does not.
     */
    static boolean is(TestContext ctx, int[] gui, int rgb) {
        return isAt(ctx, gui[0] + 0.5, gui[1] + 0.5, rgb);
    }

    private static boolean isAt(TestContext ctx, double guiX, double guiY, int rgb) {
        int[] pixel = pixelAt(ctx, guiX, guiY);
        return Math.abs(pixel[0] - ((rgb >> 16) & 0xFF)) <= 8
                && Math.abs(pixel[1] - ((rgb >> 8) & 0xFF)) <= 8
                && Math.abs(pixel[2] - (rgb & 0xFF)) <= 8;
    }

    /** The frame's pixel at a gui-scaled point, as {@code {r, g, b}}. */
    private static int[] pixelAt(TestContext ctx, double guiX, double guiY) {
        double scale = ctx.mc().getWindow().getGuiScale();
        try (NativeImage frame = FrameCapture.grab()) {
            if (frame == null) {
                return new int[] {0, 0, 0};
            }
            int x = Math.min(frame.getWidth() - 1, (int) (guiX * scale));
            int y = Math.min(frame.getHeight() - 1, (int) (guiY * scale));
            // ABGR, as EsUiTest#pixelSnapshot documents
            int abgr = frame.getPixelRGBA(x, y);
            return new int[] {abgr & 0xFF, (abgr >> 8) & 0xFF, (abgr >> 16) & 0xFF};
        }
    }

    /** Inside the example frame's band, half way down the left edge. */
    private static int[] edge(TestContext ctx) {
        return pixelAt(ctx, 3, guiHeight(ctx) / 2.0);
    }

    private static int brightness(int[] rgb) {
        return (rgb[0] + rgb[1] + rgb[2]) / 3;
    }

    /**
     * A key pressed and let go of, for the key mappings on it — what {@code KeyboardHandler} does with a key in game.
     * Only the mappings active now are clicked: an in-game one not while a screen is open.
     */
    private static void click(int key) {
        InputConstants.Key pressed = InputConstants.Type.KEYSYM.getOrCreate(key);
        KeyMapping.set(pressed, true);
        KeyMapping.click(pressed);
        KeyMapping.set(pressed, false);
    }

    /** Binds the HUDs' key as Controls does. */
    private static void bindToggle(int key) {
        HUDs.TOGGLE_KEY.setKey(InputConstants.Type.KEYSYM.getOrCreate(key));
        KeyMapping.resetMapping();
    }

    /** A screen that draws nothing, not even the blur behind a menu, and pauses nothing: the game stays in view. */
    private static final class ClearScreen extends Screen {

        ClearScreen() {
            super(Component.empty());
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    private static void setGuiScale(TestContext ctx, int scale) {
        Minecraft minecraft = ctx.mc();
        minecraft.options.guiScale().set(scale);
        minecraft.resizeDisplay();
    }

    static void run(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}

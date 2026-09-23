package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.BuiltInWorldUIs;
import com.lowdragmc.entitystudio.client.prefab.WorldUIProviders;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.gui.editor.configurator.UIRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>A world UI in the editor's preview</b> — the half {@code es_world_ui} cannot reach, because
 * the level pass and the preview disagree about where the camera is.
 *
 * <h2>⚠️ What it pins</h2>
 *
 * <p>The drawer used to take its orientation from {@code EntityRenderDispatcher.cameraOrientation()}
 * — the game's camera — and LDLib2's preview has a camera of its own that the dispatcher never hears
 * about. So in the editor a billboard turned to face wherever the player happened to be looking
 * behind the editor, and every world scenario stayed green, because in the world those are the same
 * camera. Here they are not: a <b>one-sided</b> billboard is put in the preview and the <i>game</i>
 * camera is turned round behind it. Facing the preview camera, the picture does not change; facing
 * the game camera, it turns its back and is culled. That part is measured on a panel that is red
 * all over ({@link #SOLID_RED}), so the count depends on nothing but which way it faces.
 *
 * <p>It also pins the two things that make a world UI usable in the editor at all: the preview has
 * no entity, so the built-in bar reads the local player's health ({@code VanillaDrawing.hostFor}) —
 * without which it is an empty track — and the Inspector's UI row is the one that offers interfaces
 * built in code.
 */
@LDLRegisterClient(name = "es_world_ui_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIEditorScenario implements UIScenario {

    private static final String PREVIEW_OBJECT = "es.world_ui_editor.object";
    private static final String FACING_GAME = "es.world_ui_editor.facing_game";
    private static final String GAME_HEADING = "es.world_ui_editor.game_heading";
    private static final String LIVE_WITH_EDITOR = "es.world_ui_editor.live_with_editor";
    private static final int TOLERANCE = 24;

    /**
     * A test-only interface: bar red, the whole canvas.
     *
     * <p>⚠️ What the camera check measures, instead of the health bar. The bar's fill is the local
     * player's health, which nothing here controls: in a parallel sweep, after a scenario that left
     * the player somewhere it gets hurt, the fill went from 13/20 to 6/20 between the two captures
     * and read as a billboard turning away — while both screenshots showed it facing the preview
     * camera exactly.
     */
    private static final ResourceLocation SOLID_RED =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_solid_red");

    /** How the game camera was pointing before this scenario turned it. */
    private record Heading(float yaw, float pitch) {
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "ui").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.server("remember where the game camera was looking, and look along +z", sc -> {
            var player = sc.player();
            sc.put(GAME_HEADING, new Heading(player.getYRot(), player.getXRot()));
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
        });
        EsUiTest.openEditorWithProject(s);

        s.settleMs(600).step("put a one-sided health bar in the open document", ctx -> {
            var editor = EsUiTest.editor(ctx);
            ESObject root = editor.prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject anchor = new ESObject("PreviewUI");
            anchor.transform().localPosition().set(0f, 1f, 0f);
            WorldUIComponent ui = new WorldUIComponent();
            ui.setTemplate(AssetRef.of(BuiltInWorldUIs.HEALTH_BAR.toString()));
            ui.setDrawSize(64, 20);
            ui.setPivot(0.5f, 0.5f);
            ui.setFacing(WorldUIFacing.BILLBOARD);
            // One-sided, so facing the wrong camera is not a slanted bar but no bar at all.
            ui.setTwoSided(false);
            ui.setDepthTest(false);
            anchor.addComponent(ui);
            root.addChild(anchor);
            ctx.put(PREVIEW_OBJECT, anchor);
            editor.onObjectSelected(anchor);
        }).settleMs(1200)
                .screenshot("world_ui_editor_preview")
                .check("the preview draws it, filled from the player's health", ctx -> {
                    float health = ctx.mc().player == null ? 0f : ctx.mc().player.getHealth();
                    int red = previewRed(ctx);
                    ctx.log("bar pixels in the preview: " + red + ", player health " + health);
                    // An empty bar is the right picture of a dead player and proves nothing, so say
                    // which it is. In a sweep this has been a player that fell out of the world
                    // during the scenario before — not something a world UI can be blamed for.
                    ctx.require("the local player is alive, so there is health to read", health > 0f);
                    return red > 20;
                })
                .check("the Inspector's UI row also offers the interfaces built in code", ctx -> {
                    boolean row = findRow(EsUiTest.editor(ctx).rootWindow) != null;
                    boolean listed = WorldUIProviders.ids().contains(BuiltInWorldUIs.HEALTH_BAR);
                    ctx.log("UIRefConfigurator in the Inspector: " + row + ", health bar offered: " + listed);
                    return row && listed;
                });

        s.step("swap in a panel that is red all over", ctx -> {
                    WorldUIProviders.register(SOLID_RED, component -> solidRedPanel());
                    ESObject anchor = ctx.get(PREVIEW_OBJECT);
                    WorldUIComponent ui = anchor == null ? null : anchor.getComponent(WorldUIComponent.class);
                    ctx.require("the preview object still carries its world UI", ui != null);
                    ui.setTemplate(AssetRef.of(SOLID_RED.toString()));
                }).settleMs(800)
                .step("measure it with the game camera along +z", ctx ->
                        ctx.put(FACING_GAME, previewRed(ctx)))
                .check("the panel is in the preview", ctx -> ctx.<Integer>get(FACING_GAME) > 20);

        s.server("turn the game camera round behind the editor", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
                })
                .serverTicks(5)
                .settleMs(800)
                .screenshot("world_ui_editor_game_camera_turned")
                .check("the preview's billboard follows the preview's camera, not the game's", ctx -> {
                    int before = ctx.<Integer>get(FACING_GAME);
                    int after = previewRed(ctx);
                    ctx.log("panel pixels in the preview: game camera +z=" + before + " turned round=" + after);
                    double ratio = before == 0 ? 0 : (double) after / before;
                    return ratio > 0.9 && ratio < 1.1;
                });

        // ---- and closing the editor lets go of the framebuffer
        // ⚠️ Closed with the object still in the document: taking it out first would stop the
        // component and free it that way, which is the path es_world_ui already covers. Closing the
        // editor does not destroy its document, so nothing stops this component — it is exactly the
        // case where an interface outlives everything that could draw it. And DISABLED, the mode that
        // keeps its picture however long nobody looks, so no timer meant for the world frees it.
        s.step("keep the panel however long nobody looks at it", ctx -> {
                    ESObject anchor = ctx.get(PREVIEW_OBJECT);
                    WorldUIComponent ui = anchor == null ? null : anchor.getComponent(WorldUIComponent.class);
                    ctx.require("the preview object still carries its world UI", ui != null);
                    ui.setTickMode(WorldUITickMode.DISABLED);
                    ctx.put(LIVE_WITH_EDITOR, WorldUIs.liveCount());
                })
                .step("close the editor with the panel still in the document", ctx -> ctx.mc().setScreen(null))
                .timeoutMs(8_000)
                .waitUntil("the panel's interface is released once nothing can draw it", ctx ->
                        WorldUIs.liveCount() < ctx.<Integer>get(LIVE_WITH_EDITOR));

        s.teardown("take the preview object back out", ctx -> {
            ESObject anchor = ctx.get(PREVIEW_OBJECT);
            if (anchor != null) {
                anchor.setParent(null, false);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardownServer("give the game camera its heading back", sc -> {
            Heading heading = sc.get(GAME_HEADING);
            if (heading != null) {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                        heading.yaw(), heading.pitch());
            }
        });
    }

    private static UI solidRedPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(ColorPattern.RED.color)));
        return UI.of(root);
    }

    /** Bar-red pixels inside the preview pane — the rest of the editor is not the subject. */
    private static int previewRed(TestContext ctx) {
        return EsUiTest.countPixels(EsUiTest.editor(ctx).sceneView, ColorPattern.RED.color, TOLERANCE);
    }

    /** The Inspector's UI row, if it is the one that lists built-ins. */
    private static UIRefConfigurator findRow(UIElement element) {
        if (element instanceof UIRefConfigurator row) {
            return row;
        }
        for (UIElement child : element.getChildren()) {
            UIRefConfigurator found = findRow(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}

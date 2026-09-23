package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.BuiltInWorldUIs;
import com.lowdragmc.entitystudio.client.prefab.WorldUIProviders;
import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.gui.editor.configurator.UIRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.WorldUIGizmo;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometries;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.Arrays;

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
 *
 * <p>And the gizmo ({@code WorldUIGizmo}), which is what answers "what does Draw Width change, and
 * where is this thing": its outline is held edge for edge to the red panel's, through a change of
 * pivot, of Draw Width, of the object's scale and of geometry — each of which moves both or neither.
 */
@LDLRegisterClient(name = "es_world_ui_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIEditorScenario implements UIScenario {

    private static final String PREVIEW_OBJECT = "es.world_ui_editor.object";
    private static final String FACING_GAME = "es.world_ui_editor.facing_game";
    private static final String GAME_HEADING = "es.world_ui_editor.game_heading";
    private static final String LIVE_WITH_EDITOR = "es.world_ui_editor.live_with_editor";
    private static final String OUTLINE = "es.world_ui_editor.outline";
    private static final int TOLERANCE = 24;
    /** Framebuffer pixels an outline's edge may sit off the panel's: its own line width, and rounding. */
    private static final int EDGE_SLACK = 6;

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

        // ---- the gizmo: where the canvas is, and what Draw Width and the object's scale do to it
        // ⚠️ Off-centre on purpose. At the default pivot (0.5, 0.5) the panel is symmetric about its
        // origin, and an outline drawn upside down or mirrored would sit exactly where the right one
        // does. At (0.25, 0.75) either mistake moves it by half the panel.
        s.step("pin the panel's origin off-centre", ctx -> panelOf(ctx).setPivot(0.25f, 0.75f))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_editor_outline")
                .check("the selected World UI is outlined exactly round the panel it draws", ctx -> {
                    int[] outline = outlineRoundPanel(ctx);
                    ctx.put(OUTLINE, outline);
                    return outline != null;
                })
                // ⚠️ The bounds above are satisfied by fragments, and the first build drew fragments:
                // vanilla sized every line against the window while LDLib2 drew the scene into a
                // narrow viewport of it, so upright lines were 0.8 px and the left edge and the
                // cross's upright came out as nothing — and the check above passed. Fixed in LDLib2
                // (ShaderInstanceMixin); this one walks the edges.
                .check("drawn whole: four unbroken edges, and both arms of the pivot's cross", ctx ->
                        outlineWhole(ctx));
        s.step("halve Draw Width", ctx -> panelOf(ctx).setDrawSize(32, 20))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("the outline follows: half as wide, as tall, and still round the panel", ctx ->
                        followed(ctx, 0.5));
        // ⚠️ A billboard used to ignore its object's scale — its facing cleared the whole 3x3 — while
        // a panel facing along its object grew with it. Turned as well: a billboard ignores its
        // object's turn, and the outline has to, down to its normals (see
        // WorldUIDrawer.keepPositionAndScale) or its lines are widened along themselves.
        s.step("double the object's scale, and turn it a quarter round", ctx -> {
                    var transform = ctx.<ESObject>get(PREVIEW_OBJECT).transform();
                    transform.localScale(2f, 2f, 2f);
                    transform.localRotation(new Quaternionf().rotationY((float) Math.toRadians(90)));
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_editor_outline_scaled")
                .check("a billboard grows with its object, and the outline with it", ctx ->
                        followed(ctx, 2.0))
                .check("and the outline is still drawn whole", ctx -> outlineWhole(ctx));
        // Bent: the outline is the rim of the quads the picture is drawn with, so it bends with it. And
        // the arc row is the cylinder's own field, so the Inspector has it only under a cylinder.
        s.step("bend it round a cylinder, and inspect it again", ctx -> {
                    panelOf(ctx).setGeometry(new WorldUIGeometry.Cylinder(120f));
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(PREVIEW_OBJECT));
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_editor_outline_cylinder")
                .check("the outline bends with the panel", ctx -> outlineRoundPanel(ctx) != null)
                .check("and the Inspector offers the arc", ctx -> inspectorSays(ctx, "es.ui.cylinder_arc"))
                .step("flatten it, and inspect it again", ctx -> {
                    panelOf(ctx).setGeometry(new WorldUIGeometry.Plane());
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(PREVIEW_OBJECT));
                })
                .settleMs(400)
                .step("let the Inspector settle", ctx -> {})
                .check("a flat panel has no arc to set", ctx -> !inspectorSays(ctx, "es.ui.cylinder_arc"))
                .check("and still has its mode to choose", ctx -> inspectorSays(ctx, "es.ui.geometry_mode"))
                .check("flat again, and outlined", ctx -> {
                    int[] outline = outlineRoundPanel(ctx);
                    ctx.put(OUTLINE, outline);
                    return outline != null;
                });
        // ⭐ A mod's shape: registered here, from Java, and nothing more. The drawer, the outline, the
        // pick box and the Inspector all have to take it from the registry and the quads it emits.
        s.step("register a folded shape from Java, and put the panel on it", ctx -> {
                    WorldUIGeometries.register(Fold.ID, Fold::new);
                    panelOf(ctx).setGeometry(WorldUIGeometries.create(Fold.ID));
                    EsUiTest.editor(ctx).onObjectSelected(ctx.get(PREVIEW_OBJECT));
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_editor_outline_fold")
                .check("the picture folds, and the outline follows the fold", ctx -> {
                    int[] flat = ctx.get(OUTLINE);
                    int[] folded = outlineRoundPanel(ctx);
                    if (flat == null || folded == null) {
                        return false;
                    }
                    double width = (double) (folded[2] - folded[0]) / (flat[2] - flat[0]);
                    ctx.log("folded width x" + width + " (half the canvas turned 60 degrees away: about 0.75)");
                    return width > 0.6 && width < 0.9;
                })
                .check("and the Inspector lists it by its id", ctx -> inspectorSays(ctx, Fold.ID))
                .step("flatten it again", ctx -> panelOf(ctx).setGeometry(new WorldUIGeometry.Plane()));
        // The control: everything above is measured in the gizmo's colour, so it has to be the
        // gizmo's pixels and not something else in the scene that happens to share it.
        s.step("switch the World UI gizmo off", ctx -> ComponentGizmos.setShown(WorldUIGizmo.KIND, false))
                .settleMs(400)
                .step("let it draw", ctx -> {})
                .check("and the outline is gone", ctx -> {
                    int[] outline = EsUiTest.pixelBounds(EsUiTest.editor(ctx).sceneView,
                            WorldUIGizmo.SELECTED, TOLERANCE);
                    ctx.log("outline with its kind off: " + Arrays.toString(outline));
                    return outline == null;
                })
                .step("switch it back on", ctx -> ComponentGizmos.setShown(WorldUIGizmo.KIND, true));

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
        // an editor preference, which outlives the scenario
        s.teardown("leave the World UI gizmo on", ctx -> ComponentGizmos.setShown(WorldUIGizmo.KIND, true));
        s.teardownServer("give the game camera its heading back", sc -> {
            Heading heading = sc.get(GAME_HEADING);
            if (heading != null) {
                var player = sc.player();
                player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                        heading.yaw(), heading.pitch());
            }
        });
    }

    /** A shape a mod might register: the canvas folded down the middle, its right half turned 60° away. */
    private static final class Fold extends WorldUIGeometry {
        static final String ID = "entitystudio:uitest_fold";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void emit(Canvas canvas, Sink sink) {
            float middle = (canvas.left() + canvas.right()) * 0.5f;
            float half = canvas.right() - middle;
            float away = (float) Math.toRadians(60);
            strip(sink, canvas.left(), 0f, middle, 0f, canvas.top(), canvas.bottom(), 0f, 0.5f);
            strip(sink, middle, 0f, middle + half * (float) Math.cos(away), -half * (float) Math.sin(away),
                    canvas.top(), canvas.bottom(), 0.5f, 1f);
        }
    }

    private static WorldUIComponent panelOf(TestContext ctx) {
        ESObject anchor = ctx.get(PREVIEW_OBJECT);
        WorldUIComponent ui = anchor == null ? null : anchor.getComponent(WorldUIComponent.class);
        ctx.require("the preview object still carries its world UI", ui != null);
        return ui;
    }

    /**
     * The outline's bounds in the preview, if its four edges are where the panel's are — null if
     * either is missing or they disagree.
     *
     * <p>Compared edge by edge rather than by size, so an outline of the right size in the wrong
     * place — flipped, mirrored, off by the pivot — fails as surely as one of the wrong size.
     */
    @Nullable
    private static int[] outlineRoundPanel(TestContext ctx) {
        var view = EsUiTest.editor(ctx).sceneView;
        int[] outline = EsUiTest.pixelBounds(view, WorldUIGizmo.SELECTED, TOLERANCE);
        int[] panel = EsUiTest.pixelBounds(view, ColorPattern.RED.color, TOLERANCE);
        ctx.log("outline " + Arrays.toString(outline) + ", panel " + Arrays.toString(panel));
        if (outline == null || panel == null) {
            return null;
        }
        for (int edge = 0; edge < 4; edge++) {
            if (Math.abs(outline[edge] - panel[edge]) > EDGE_SLACK) {
                return null;
            }
        }
        return outline;
    }

    /**
     * Whether the last outline measured is unbroken along all four edges, and has a cross at the pivot
     * (0.25, 0.75) reaching both ways on both axes.
     */
    private static boolean outlineWhole(TestContext ctx) {
        int[] box = ctx.get(OUTLINE);
        if (box == null) {
            return false;
        }
        int[][] rows = EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView);
        int minX = box[0], minY = box[1], maxX = box[2], maxY = box[3];
        int top = 0, bottom = 0, left = 0, right = 0;
        for (int x = minX + EDGE_SLACK; x <= maxX - EDGE_SLACK; x++) {
            top += outlineAt(rows, x, x, minY, minY + EDGE_SLACK) ? 0 : 1;
            bottom += outlineAt(rows, x, x, maxY - EDGE_SLACK, maxY) ? 0 : 1;
        }
        for (int y = minY + EDGE_SLACK; y <= maxY - EDGE_SLACK; y++) {
            left += outlineAt(rows, minX, minX + EDGE_SLACK, y, y) ? 0 : 1;
            right += outlineAt(rows, maxX - EDGE_SLACK, maxX, y, y) ? 0 : 1;
        }
        // The arms are 0.08 of a block each way, on a panel 0.5 tall and 1.6 wide: a tenth of the
        // height and a thirty-second of the width are both inside them.
        int cx = minX + (maxX - minX) / 4;
        int cy = minY + (maxY - minY) * 3 / 4;
        int up = (maxY - minY) / 10;
        int across = (maxX - minX) / 32;
        boolean upright = outlineAt(rows, cx - 3, cx + 3, cy - up, cy - up)
                && outlineAt(rows, cx - 3, cx + 3, cy + up, cy + up);
        boolean level = outlineAt(rows, cx - across, cx - across, cy - 3, cy + 3)
                && outlineAt(rows, cx + across, cx + across, cy - 3, cy + 3);
        ctx.log("columns/rows without outline: top=" + top + " bottom=" + bottom + " left=" + left
                + " right=" + right + "; cross upright=" + upright + " level=" + level);
        return top == 0 && bottom == 0 && left == 0 && right == 0 && upright && level;
    }

    /** Whether any pixel of the outline's colour is in this rectangle of the preview. */
    private static boolean outlineAt(int[][] rows, int x0, int x1, int y0, int y1) {
        for (int y = Math.max(0, y0); y <= Math.min(rows.length - 1, y1); y++) {
            for (int x = Math.max(0, x0); x <= Math.min(rows[y].length - 1, x1); x++) {
                if (EsUiTest.near(rows[y][x], WorldUIGizmo.SELECTED, TOLERANCE)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the outline is still round the panel, and its width changed by {@code widthFactor}
     * from the last one measured — and its height by as much as the object's scale changed.
     */
    private static boolean followed(TestContext ctx, double widthFactor) {
        int[] before = ctx.get(OUTLINE);
        int[] after = outlineRoundPanel(ctx);
        if (before == null || after == null) {
            return false;
        }
        ctx.put(OUTLINE, after);
        double width = (double) (after[2] - after[0]) / (before[2] - before[0]);
        double height = (double) (after[3] - after[1]) / (before[3] - before[1]);
        // halving the width leaves the height alone; doubling the scale doubles both
        double heightFactor = widthFactor < 1 ? 1.0 : widthFactor;
        ctx.log("outline width x" + width + " (want " + widthFactor + "), height x" + height
                + " (want " + heightFactor + ")");
        return Math.abs(width / widthFactor - 1) < 0.15 && Math.abs(height / heightFactor - 1) < 0.15;
    }

    /** Whether a row labelled with this lang key is anywhere in the Inspector. */
    private static boolean inspectorSays(TestContext ctx, String langKey) {
        String label = Component.translatable(langKey).getString();
        boolean found = EsUiTest.textOf(EsUiTest.editor(ctx).inspectorView).contains(label);
        ctx.log("Inspector has '" + label + "': " + found);
        return found;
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

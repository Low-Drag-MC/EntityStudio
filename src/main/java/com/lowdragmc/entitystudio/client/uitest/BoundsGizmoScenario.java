package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The editor draws what a body's box and a renderer's culling mean</b> (doc 62 §7), and the one drawn is the one the
 * Inspector has the author working on: a body shape's box and its eye height — the standing one until a row of its Boxes
 * by Tag is clicked into, then that row's (the crouch's), still that row's once it is dragged to the top of the list, and
 * the standing one again once the list is shut — and a block
 * renderer's culling box and the sphere its Max Draw Distance ends at,
 * only while its Bounds &amp; Culling is open, with the block itself gone from the preview past that distance from the
 * editor's camera, as in the game.
 *
 * <p>All read off the frame: the eye height is the gizmo's red, and where its pixels sit is how high the eyes are drawn —
 * the same wherever the body's object is moved and turned to, the box being the entity's; the culling box's blue sits
 * where the block's own pixels are.
 */
@LDLRegisterClient(
        name = "es_bounds_gizmos",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BoundsGizmoScenario implements UIScenario {

    private static final String BODY = "es.bounds_gizmos.body";
    private static final String BLOCK = "es.bounds_gizmos.block";
    private static final String EYES = "es.bounds_gizmos.eyes";
    private static final String EYES_X = "es.bounds_gizmos.eyes_x";
    private static final String CROUCH_EYES = "es.bounds_gizmos.crouch_eyes";
    private static final String INSPECTOR = "es.bounds_gizmos.inspector";
    private static final String WITH_BLOCK = "es.bounds_gizmos.with_block";
    private static final String BOX_AT = "es.bounds_gizmos.box_at";
    private static final String FRAMES = "es.bounds_gizmos.frames";

    /** The gizmos' colours: the eye height's red, the culling box's blue, the far draw distance's orange */
    private static final int RED = 0xFFFF4040;

    private static final int BLUE = 0xFF4FD3FF;
    private static final int ORANGE = 0xFFFF9F3F;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "gizmo").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("a body, and a stone block beside it", ctx -> {
            var editor = EsUiTest.editor(ctx);
            ESObject root = editor.prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject body = new ESObject("GizmoBody");
            BodyShapeComponent shape = body.addComponent(new BodyShapeComponent());
            root.addChild(body);
            ESObject block = new ESObject("GizmoBlock");
            block.transform().localPosition().set(2f, 0.5f, 0f);
            BlockRendererComponent look = block.addComponent(new BlockRendererComponent());
            look.setBlockState(Blocks.STONE.defaultBlockState());
            root.addChild(block);
            // their groups open, as a click on their bars leaves them
            ESObjectInspector.unfold(shape);
            ESObjectInspector.unfold(look);
            ctx.put(BODY, body);
            ctx.put(BLOCK, block);
            EsUiTest.prefab(ctx).select(body);
            ctx.put(FRAMES, 0);
        });

        // the body's box, standing: its eye height drawn red
        s.timeoutMs(10_000).waitUntil("the standing eye height drawn", ctx -> {
            double[] red = rows(ctx, RED);
            if (red[1] < 20 || frames(ctx) < 5) {
                return false;
            }
            ctx.put(EYES, red[0]);
            ctx.put(EYES_X, red[2]);
            ctx.log("eye height drawn over " + (int) red[1] + " pixels, at row " + red[0] + ", column " + red[2]);
            return true;
        });
        s.screenshot("bounds_gizmo_standing");
        // the box is the entity's, about where it stands, whichever object the component is on and however it is placed
        s.step("the body's object moved and turned", ctx -> {
            ESObject body = ctx.get(BODY);
            body.transform().localPosition().set(1.5f, 0f, 0.5f);
            body.transform().localRotation().rotationY((float) Math.toRadians(45));
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("its box drawn just where it was", ctx -> {
            if (frames(ctx) < 5) {
                return false;
            }
            double[] red = rows(ctx, RED);
            ctx.log("eye height now at row " + red[0] + ", column " + red[2]);
            return red[1] >= 20
                    && Math.abs(red[0] - ctx.<Double>get(EYES)) < 2
                    && Math.abs(red[2] - ctx.<Double>get(EYES_X)) < 2;
        });
        // the boxes by tag: the row clicked into is the box drawn
        s.check("Boxes by Tag shut, as it starts", ctx -> field(ctx, BODY, BodyShapeComponent.class, "shapes")
                .isCollapse());
        EsUiTest.clickPoint(
                s, "open Boxes by Tag", ctx -> centre(field(ctx, BODY, BodyShapeComponent.class, "shapes")));
        s.timeoutMs(5_000).waitUntil("its rows shown", ctx -> crouchRow(ctx).isDisplayed());
        s.check("no row has an empty title bar above it", ctx -> rowsOf(ctx).stream()
                .allMatch(row -> row.inner instanceof ConfiguratorGroup box && !box.lineContainer.isDisplayed()));
        s.step("count the frames from here", ctx -> ctx.put(FRAMES, 0));
        s.timeoutMs(5_000).waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("opened, with no row clicked: still the standing box", ctx -> {
            double[] red = rows(ctx, RED);
            return red[1] >= 20 && Math.abs(red[0] - ctx.<Double>get(EYES)) < 2;
        });
        EsUiTest.clickPoint(s, "click into the crouching row", ctx -> centre(heightIn(crouchRow(ctx))));
        s.timeoutMs(5_000).waitUntil("the crouching eye height drawn, lower", ctx -> {
            double[] red = rows(ctx, RED);
            if (red[1] < 20 || red[0] <= ctx.<Double>get(EYES) + 4) {
                return false;
            }
            ctx.put(CROUCH_EYES, red[0]);
            return true;
        });
        s.screenshot("bounds_gizmo_crouching");
        // the row dragged to the top of the list is still the one drawn, not the one now where it was clicked
        EsUiTest.drag(s, "drag the crouching row to the top", ctx -> centre(crouchRow(ctx).label), ctx -> {
            var first = ElementBounds.of(rowsOf(ctx).getFirst());
            return new float[] {ElementBounds.of(crouchRow(ctx).label).centerX(), first.y() + 2};
        });
        s.timeoutMs(5_000).waitUntil("the crouching row on top, and still its box drawn", ctx -> {
            var shape = ctx.<ESObject>get(BODY).getComponent(BodyShapeComponent.class);
            double[] red = rows(ctx, RED);
            return shape.shapes().indexOf(shape.rowOf(MoverTags.IS_CROUCHING)) == 0
                    && red[1] >= 20
                    && Math.abs(red[0] - ctx.<Double>get(CROUCH_EYES)) < 2;
        });
        // the Inspector built anew (a refresh, an undo): the row is picked again and still the one drawn
        s.step("the Inspector rebuilt", ctx -> {
            ctx.put(INSPECTOR, EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable());
            InspectorRefresh.request();
        });
        s.timeoutMs(5_000).waitUntil("a new Inspector, its crouching row picked again, still drawn", ctx -> {
            if (EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable() == ctx.get(INSPECTOR)) {
                return false;
            }
            var list = (ArrayConfiguratorGroup<?>) field(ctx, BODY, BodyShapeComponent.class, "shapes");
            double[] red = rows(ctx, RED);
            return !list.isCollapse()
                    && list.getSelected() == crouchRow(ctx)
                    && red[1] >= 20
                    && Math.abs(red[0] - ctx.<Double>get(CROUCH_EYES)) < 2;
        });
        EsUiTest.clickPoint(
                s, "shut Boxes by Tag", ctx -> centre(field(ctx, BODY, BodyShapeComponent.class, "shapes")));
        s.timeoutMs(5_000).waitUntil("the standing eye height again", ctx -> {
            double[] red = rows(ctx, RED);
            return red[1] >= 20 && Math.abs(red[0] - ctx.<Double>get(EYES)) < 2;
        });

        // the block: its culling only while its Bounds & Culling is open
        s.step("select the block", ctx -> {
            EsUiTest.prefab(ctx).select(ctx.get(BLOCK));
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("no culling box while its Bounds & Culling is shut", ctx -> rows(ctx, BLUE)[1] == 0);
        EsUiTest.clickPoint(
                s, "open Bounds & Culling", ctx -> centre(field(ctx, BLOCK, BlockRendererComponent.class, "bounds")));
        s.timeoutMs(5_000).waitUntil("the culling box drawn", ctx -> rows(ctx, BLUE)[1] >= 20);
        // round the block: the frame with it and the frame without differ where it is drawn
        s.step("the frame with the block", ctx -> {
            ctx.put(WITH_BLOCK, EsUiTest.pixelRows(EsUiTest.prefab(ctx).sceneView));
            ctx.put(BOX_AT, rows(ctx, BLUE));
            renderer(ctx).setBlockState(null);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("the frame without it", ctx -> frames(ctx) >= 5);
        s.check("the culling box drawn round the block", ctx -> {
            double[] block = changed(ctx.get(WITH_BLOCK), EsUiTest.pixelRows(EsUiTest.prefab(ctx).sceneView));
            double[] box = ctx.get(BOX_AT);
            ctx.log("the block's pixels about row " + block[0] + ", column " + block[2] + " (" + (int) block[1]
                    + "); the box's about row " + box[0] + ", column " + box[2]);
            return block[1] > 100 && Math.abs(block[0] - box[0]) < 25 && Math.abs(block[2] - box[2]) < 25;
        });
        s.step("the block back", ctx -> renderer(ctx).setBlockState(Blocks.STONE.defaultBlockState()));
        // past it from the camera, inside it from the scene's middle: which of the two it is measured from decides it
        s.check("the editor's camera further off the block than three blocks and its box's reach", ctx -> {
            var renderer = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
            ctx.require("the scene has a camera", renderer != null);
            double away = new Vector3f(renderer.getEyePos()).distance(2f, 0.5f, 0f);
            ctx.log("the camera " + away + " blocks off the block");
            return away > 5;
        });
        s.step("its Max Draw Distance three blocks", ctx -> {
            renderer(ctx).boundsSettings().maxDrawDistance = 3f;
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("the sphere it ends at drawn", ctx -> rows(ctx, ORANGE)[1] >= 20);
        s.screenshot("bounds_gizmo_draw_distance");
        s.timeoutMs(5_000).waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("and the block not drawn in the preview: past it from the camera, if not from the middle", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drewStone();
        });
        s.step("no Max Draw Distance", ctx -> {
            renderer(ctx).boundsSettings().maxDrawDistance = 0f;
            VanillaDrawing.recordDraws(true);
        });
        s.timeoutMs(5_000)
                .waitUntil("the block drawn again, and no sphere", ctx -> drewStone() && rows(ctx, ORANGE)[1] == 0);

        // a click on the model itself selects it: the block has no gizmo it can be clicked on, only its box
        s.step("select the root", ctx -> EsUiTest.prefab(ctx)
                .select(EsUiTest.editor(ctx).prefabRoot()));
        s.check("the block not selected", ctx -> EsUiTest.prefab(ctx).selected() != ctx.get(BLOCK));
        EsUiTest.clickPoint(s, "click the block in the viewport", ctx -> {
            RenderBox box = new RenderBox();
            ctx.require("the block has a box", RenderBounds.boxOf(renderer(ctx), box) && !box.isEmpty());
            return project(
                    ctx,
                    new Vector3f(
                            (box.minX() + box.maxX()) / 2,
                            (box.minY() + box.maxY()) / 2,
                            (box.minZ() + box.maxZ()) / 2));
        });
        s.timeoutMs(3_000)
                .waitUntil("the block selected", ctx -> EsUiTest.prefab(ctx).selected() == ctx.get(BLOCK));

        s.teardown("stop recording", ctx -> VanillaDrawing.recordDraws(false));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static boolean drewStone() {
        return VanillaDrawing.recordedDraws().stream().anyMatch(line -> line.startsWith("block minecraft:stone"));
    }

    /** Where a point of the scene is on screen, from the viewport's camera. */
    private static float[] project(TestContext ctx, Vector3f world) {
        var scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
        var camera = scene.getRenderer();
        ctx.require("the viewport has a renderer", camera != null);
        Vector3f eye = camera.getEyePos();
        Vector3f forward = new Vector3f(camera.getLookAt()).sub(eye).normalize();
        Vector3f right = new Vector3f(forward).cross(camera.getWorldUp()).normalize();
        Vector3f up = new Vector3f(right).cross(forward).normalize();
        Vector3f offset = new Vector3f(world).sub(eye);
        float width = scene.getContentWidth(), height = scene.getPaddingHeight();
        float depth = offset.dot(forward);
        ctx.require("the point is in front of the camera", depth > 1e-4f);
        float tan = (float) Math.tan(Math.toRadians(camera.getFov() * 0.5));
        float x = offset.dot(right) / (depth * tan * (width / height));
        float y = offset.dot(up) / (depth * tan);
        ctx.require("the point is inside the viewport", Math.abs(x) <= 1 && Math.abs(y) <= 1);
        return new float[] {
            scene.getContentX() + (x * 0.5f + 0.5f) * width, scene.getContentY() + (0.5f - y * 0.5f) * height
        };
    }

    private static BlockRendererComponent renderer(TestContext ctx) {
        return ctx.<ESObject>get(BLOCK).getComponent(BlockRendererComponent.class);
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    /** The mean row of the scene view's pixels of {@code argb}, how many there are, and their mean column. */
    private static double[] rows(TestContext ctx, int argb) {
        int[][] pixels = EsUiTest.pixelRows(EsUiTest.prefab(ctx).sceneView);
        int wantR = (argb >> 16) & 0xFF, wantG = (argb >> 8) & 0xFF, wantB = argb & 0xFF;
        long sumY = 0, sumX = 0;
        int count = 0;
        for (int y = 0; y < pixels.length; y++) {
            for (int x = 0; x < pixels[y].length; x++) {
                int abgr = pixels[y][x];
                if (Math.abs((abgr & 0xFF) - wantR) <= 30
                        && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= 30
                        && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= 30) {
                    sumY += y;
                    sumX += x;
                    count++;
                }
            }
        }
        return count == 0
                ? new double[] {-1, 0, -1}
                : new double[] {(double) sumY / count, count, (double) sumX / count};
    }

    /** Where two frames differ: the mean row, how many pixels, the mean column. */
    private static double[] changed(int[][] a, int[][] b) {
        long sumY = 0, sumX = 0;
        int count = 0;
        for (int y = 0; y < Math.min(a.length, b.length); y++) {
            for (int x = 0; x < Math.min(a[y].length, b[y].length); x++) {
                int p = a[y][x], q = b[y][x];
                if (Math.abs((p & 0xFF) - (q & 0xFF)) > 30
                        || Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)) > 30
                        || Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > 30) {
                    sumY += y;
                    sumX += x;
                    count++;
                }
            }
        }
        return count == 0
                ? new double[] {-1, 0, -1}
                : new double[] {(double) sumY / count, count, (double) sumX / count};
    }

    /** The Inspector's group for one field of a component on the object put under {@code key}. */
    private static ConfiguratorGroup field(
            TestContext ctx, String key, Class<? extends ESComponent> type, String name) {
        var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
        ctx.require("the Inspector shows the object", shown instanceof ESObjectInspector);
        ESComponent component = ctx.<ESObject>get(key).getComponent(type);
        ConfiguratorGroup found = find(((ESObjectInspector) shown).groupOf(component), name);
        ctx.require("the component has a '" + name + "' group", found != null);
        return found;
    }

    @Nullable
    private static ConfiguratorGroup find(@Nullable ConfiguratorGroup group, String name) {
        if (group == null) {
            return null;
        }
        for (Configurator child : group.getConfigurators()) {
            if (child instanceof ConfiguratorGroup sub) {
                if (sub.getSourceField() != null
                        && sub.getSourceField().getName().equals(name)) {
                    return sub;
                }
                ConfiguratorGroup deeper = find(sub, name);
                if (deeper != null) {
                    return deeper;
                }
            }
        }
        return null;
    }

    private static ArrayConfiguratorGroup<?>.ItemConfigurator crouchRow(TestContext ctx) {
        var shape = ctx.<ESObject>get(BODY).getComponent(BodyShapeComponent.class);
        int row = shape.shapes().indexOf(shape.rowOf(MoverTags.IS_CROUCHING));
        var rows = rowsOf(ctx);
        ctx.require("the body has a crouching row", row >= 0 && row < rows.size());
        return rows.get(row);
    }

    /** The rows of the body's Boxes by Tag, top to bottom. */
    private static List<ArrayConfiguratorGroup<?>.ItemConfigurator> rowsOf(TestContext ctx) {
        return field(ctx, BODY, BodyShapeComponent.class, "shapes").getConfigurators().stream()
                .filter(ArrayConfiguratorGroup.ItemConfigurator.class::isInstance)
                .<ArrayConfiguratorGroup<?>.ItemConfigurator>map(
                        item -> (ArrayConfiguratorGroup<?>.ItemConfigurator) item)
                .toList();
    }

    /** A row's Height, by its label — a click on it changes nothing. */
    private static UIElement heightIn(ArrayConfiguratorGroup<?>.ItemConfigurator row) {
        if (row.inner instanceof ConfiguratorGroup box) {
            for (Configurator child : box.getConfigurators()) {
                if (child.getSourceField() != null
                        && child.getSourceField().getName().equals("height")) {
                    return child.label;
                }
            }
        }
        throw new IllegalStateException("the row has no Height");
    }

    private static float[] centre(ConfiguratorGroup group) {
        return centre(group.lineContainer);
    }

    private static float[] centre(UIElement element) {
        var bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }
}

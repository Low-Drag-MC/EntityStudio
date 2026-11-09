package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The editor draws what a body's box and a renderer's culling mean</b> (doc 62 §7), and the one drawn is the one the
 * Inspector has the author working on: a body shape's box and its eye height — the crouching one while its group is open,
 * the standing one again once it is shut — and a block renderer's culling box and the sphere its Max Draw Distance ends at,
 * only while its Bounds &amp; Culling is open, with the block itself gone from the preview past that distance from the
 * editor's camera, as in the game.
 *
 * <p>All read off the frame: the eye height is the gizmo's red, and where its pixels sit is how high the eyes are drawn —
 * the same wherever the body's object is moved and turned to, the box being the entity's; the culling box's blue sits
 * where the block's own pixels are.
 */
@LDLRegisterClient(name = "es_bounds_gizmos", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BoundsGizmoScenario implements UIScenario {

    private static final String BODY = "es.bounds_gizmos.body";
    private static final String BLOCK = "es.bounds_gizmos.block";
    private static final String EYES = "es.bounds_gizmos.eyes";
    private static final String EYES_X = "es.bounds_gizmos.eyes_x";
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
            editor.onObjectSelected(body);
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
            return red[1] >= 20 && Math.abs(red[0] - ctx.<Double>get(EYES)) < 2
                    && Math.abs(red[2] - ctx.<Double>get(EYES_X)) < 2;
        });
        EsUiTest.clickPoint(s, "open the crouching group", ctx -> centre(field(ctx, BODY, BodyShapeComponent.class, "crouching")));
        s.timeoutMs(5_000).waitUntil("the crouching eye height drawn, lower", ctx -> {
            double[] red = rows(ctx, RED);
            return red[1] >= 20 && red[0] > ctx.<Double>get(EYES) + 4;
        });
        s.screenshot("bounds_gizmo_crouching");
        EsUiTest.clickPoint(s, "shut it", ctx -> centre(field(ctx, BODY, BodyShapeComponent.class, "crouching")));
        s.timeoutMs(5_000).waitUntil("the standing eye height again", ctx -> {
            double[] red = rows(ctx, RED);
            return red[1] >= 20 && Math.abs(red[0] - ctx.<Double>get(EYES)) < 2;
        });

        // the block: its culling only while its Bounds & Culling is open
        s.step("select the block", ctx -> {
            EsUiTest.editor(ctx).onObjectSelected(ctx.get(BLOCK));
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("no culling box while its Bounds & Culling is shut", ctx -> rows(ctx, BLUE)[1] == 0);
        EsUiTest.clickPoint(s, "open Bounds & Culling", ctx -> centre(field(ctx, BLOCK, BlockRendererComponent.class, "bounds")));
        s.timeoutMs(5_000).waitUntil("the culling box drawn", ctx -> rows(ctx, BLUE)[1] >= 20);
        // round the block: the frame with it and the frame without differ where it is drawn
        s.step("the frame with the block", ctx -> {
            ctx.put(WITH_BLOCK, EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView));
            ctx.put(BOX_AT, rows(ctx, BLUE));
            renderer(ctx).setBlockState(null);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("the frame without it", ctx -> frames(ctx) >= 5);
        s.check("the culling box drawn round the block", ctx -> {
            double[] block = changed(ctx.get(WITH_BLOCK), EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView));
            double[] box = ctx.get(BOX_AT);
            ctx.log("the block's pixels about row " + block[0] + ", column " + block[2] + " (" + (int) block[1]
                    + "); the box's about row " + box[0] + ", column " + box[2]);
            return block[1] > 100 && Math.abs(block[0] - box[0]) < 25 && Math.abs(block[2] - box[2]) < 25;
        });
        s.step("the block back", ctx -> renderer(ctx).setBlockState(Blocks.STONE.defaultBlockState()));
        // past it from the camera, inside it from the scene's middle: which of the two it is measured from decides it
        s.check("the editor's camera further off the block than three blocks and its box's reach", ctx -> {
            var renderer = EsUiTest.editor(ctx).sceneView.sceneEditor.scene.getRenderer();
            ctx.require("the scene has a camera", renderer != null);
            double away = new org.joml.Vector3f(renderer.getEyePos()).distance(2f, 0.5f, 0f);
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
        s.timeoutMs(5_000).waitUntil("the block drawn again, and no sphere", ctx ->
                drewStone() && rows(ctx, ORANGE)[1] == 0);

        s.teardown("stop recording", ctx -> VanillaDrawing.recordDraws(false));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static boolean drewStone() {
        return VanillaDrawing.recordedDraws().stream().anyMatch(line -> line.startsWith("block minecraft:stone"));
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
        int[][] pixels = EsUiTest.pixelRows(EsUiTest.editor(ctx).sceneView);
        int wantR = (argb >> 16) & 0xFF, wantG = (argb >> 8) & 0xFF, wantB = argb & 0xFF;
        long sumY = 0, sumX = 0;
        int count = 0;
        for (int y = 0; y < pixels.length; y++) {
            for (int x = 0; x < pixels[y].length; x++) {
                int abgr = pixels[y][x];
                if (Math.abs((abgr & 0xFF) - wantR) <= 30 && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= 30
                        && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= 30) {
                    sumY += y;
                    sumX += x;
                    count++;
                }
            }
        }
        return count == 0 ? new double[]{-1, 0, -1}
                : new double[]{(double) sumY / count, count, (double) sumX / count};
    }

    /** Where two frames differ: the mean row, how many pixels, the mean column. */
    private static double[] changed(int[][] a, int[][] b) {
        long sumY = 0, sumX = 0;
        int count = 0;
        for (int y = 0; y < Math.min(a.length, b.length); y++) {
            for (int x = 0; x < Math.min(a[y].length, b[y].length); x++) {
                int p = a[y][x], q = b[y][x];
                if (Math.abs((p & 0xFF) - (q & 0xFF)) > 30 || Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)) > 30
                        || Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > 30) {
                    sumY += y;
                    sumX += x;
                    count++;
                }
            }
        }
        return count == 0 ? new double[]{-1, 0, -1}
                : new double[]{(double) sumY / count, count, (double) sumX / count};
    }

    /** The Inspector's group for one field of a component on the object put under {@code key}. */
    private static ConfiguratorGroup field(TestContext ctx, String key, Class<? extends ESComponent> type, String name) {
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
                if (sub.getSourceField() != null && sub.getSourceField().getName().equals(name)) {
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

    private static float[] centre(ConfiguratorGroup group) {
        var bounds = ElementBounds.of(group.lineContainer);
        return new float[]{bounds.centerX(), bounds.centerY()};
    }
}

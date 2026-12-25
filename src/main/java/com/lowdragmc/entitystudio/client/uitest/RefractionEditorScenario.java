package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.Refraction;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Lens;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Shift;
import com.lowdragmc.entitystudio.client.uitest.RefractionScenes.Strength;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A surface that refracts does so in the editor's viewport, and nowhere outside of it</b>: there the scene is a
 * rectangle of the screen among the panels, with gizmos drawn over it. Compared with the same viewport while the
 * surfaces are set to bend nothing: what is behind them moves as far as it should for the viewport's own height, the
 * gizmo over one stays, so do the panels, and a surface over the whole viewport brings nothing in from beyond its edge.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_refraction_editor verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_refraction_editor",
        group = "entitystudio_editor",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RefractionEditorScenario implements UIScenario {

    private static final String PLACED = "es.refraction_editor.placed";
    private static final String STILL = "es.refraction_editor.still";

    private static final String BALL = "Ball";
    private static final String LEANING = "Leaning";
    private static final String PANE = "Pane";
    private static final Vector3f BALL_AT = new Vector3f(1.2f, 0.3f, RefractionScenes.BACK);
    private static final Vector3f LEANING_AT = new Vector3f(-1.4f, -0.4f, RefractionScenes.BACK);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "render", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the graphs gone", ctx -> RefractionScenes.unregisterGraphs());
        EsUiTest.openEditorWithProject(s);
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.settleMs(600)
                .step("the viewport in front", ctx -> ESEditor.bringForward(EsUiTest.prefab(ctx).sceneView))
                .settleMs(400)
                .step("a wall, and before it surfaces that bend nothing yet", RefractionEditorScenario::place)
                .settleMs(800)
                .step("the ball under the gizmo", ctx -> {
                    EsUiTest.prefab(ctx).select(object(ctx, BALL));
                    EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.TRANSLATE);
                });
        frames(s, "drawn for a while")
                .step("photograph the screen", ctx -> ctx.put(STILL, EsUiTest.screenSnapshot()))
                .step("two of them bend", ctx -> {
                    bend(ctx, BALL, RefractionScenes.IOR);
                    bend(ctx, LEANING, RefractionScenes.LEANING_STRENGTH);
                });
        frames(s, "a few frames of it")
                .screenshot("10_in_the_viewport")
                .check("one picture bent, the viewport's", ctx -> {
                    ctx.log(Refraction.bendsLastFrame() + " bent");
                    return Refraction.bendsLastFrame() == 1;
                })
                .check("each moves what is behind it as far as it should", RefractionEditorScenario::eachMoved)
                .check("the panels are as they were", RefractionEditorScenario::panelsStay)
                .check("the gizmo over the ball is as it was", RefractionEditorScenario::gizmoStays);

        s.step("one over the whole viewport, instead of them", ctx -> {
            bend(ctx, BALL, 1f);
            bend(ctx, LEANING, 1f);
            bend(ctx, PANE, RefractionScenes.LEANING_STRENGTH);
        });
        frames(s, "a few frames of that")
                .screenshot("20_over_the_whole_viewport")
                .check("the panels are as they were with that", RefractionEditorScenario::panelsStay)
                .check("at the edge it would read over, the edge is seen", RefractionEditorScenario::keepsWithin);
    }

    private static ScenarioBuilder frames(ScenarioBuilder s, String what) {
        return s.timeoutMs(20_000).waitUntil(what, ctx -> ctx.attempt() > 20 && ctx.elapsedMs() > 400);
    }

    private static void place(TestContext ctx) {
        RefractionScenes.registerGraphs();
        var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
        ctx.require("the viewport has a camera", camera != null);
        Vector3f away = new Vector3f(camera.getLookAt()).sub(camera.getEyePos()).normalize();
        Vector3f left = new Vector3f(camera.getWorldUp()).cross(away).normalize();
        Vector3f up = new Vector3f(away).cross(left);
        ESObject tree = RefractionScenes.stage(ctx)
                .wall(RefractionScenes.patches(BuiltinShaders.UNLIT_ID))
                .ball(
                        BALL,
                        BALL_AT.x,
                        BALL_AT.y,
                        BALL_AT.z,
                        RefractionScenes.BALL,
                        RefractionScenes.lens(RefractionScenes.UNLIT_LENS, 0f, 1f))
                .glass(
                        LEANING,
                        LEANING_AT.x,
                        LEANING_AT.y,
                        LEANING_AT.z,
                        2f,
                        2f,
                        RefractionScenes.lens(RefractionScenes.LEANING, 0f, 1f))
                .glass(
                        PANE,
                        0f,
                        0f,
                        RefractionScenes.BACK + 1.5f,
                        20f,
                        12f,
                        RefractionScenes.lens(RefractionScenes.LEANING, 0f, 1f))
                .tree();
        tree.transform().localPosition(new Vector3f(camera.getEyePos()));
        tree.transform().localRotation(new Quaternionf().setFromNormalized(new Matrix3f(left, up, away)));
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ctx.require("the project has a root", root != null);
        root.addChild(tree);
        ctx.put(PLACED, tree);
    }

    private static ESObject object(TestContext ctx, String name) {
        return ctx.<ESObject>get(PLACED).findByName(name);
    }

    private static void bend(TestContext ctx, String name, float by) {
        object(ctx, name)
                .getComponentInChildren(MeshRendererComponent.class, renderer -> true)
                .setScalarParameterValueOnMaterials(RefractionScenes.BEND, by);
    }

    // ---- the viewport's rectangle of the screen

    /** In pixels, its rows run down. */
    private record Rectangle(int x, int y, int width, int height, int across) {

        static Rectangle of(TestContext ctx) {
            var scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
            double scale = ctx.mc().getWindow().getGuiScale();
            int left = (int) Math.round(scene.getContentX() * scale);
            int top = (int) Math.round(scene.getContentY() * scale);
            return new Rectangle(
                    left,
                    top,
                    (int) Math.round((scene.getContentX() + scene.getContentWidth()) * scale) - left,
                    (int) Math.round((scene.getContentY() + scene.getContentHeight()) * scale) - top,
                    ctx.mc().getMainRenderTarget().width);
        }

        int[] of(int[] screen) {
            int[] part = new int[width * height];
            for (int row = 0; row < height; row++) {
                System.arraycopy(screen, (y + row) * across + x, part, row * width, width);
            }
            return part;
        }

        boolean has(int i) {
            int column = i % across - x;
            int row = i / across - y;
            return column >= 0 && row >= 0 && column < width && row < height;
        }
    }

    private static boolean eachMoved(TestContext ctx) {
        Rectangle viewport = Rectangle.of(ctx);
        int[] still = viewport.of(ctx.<int[]>get(STILL));
        int[] now = viewport.of(EsUiTest.screenSnapshot());
        float fov =
                EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer().getFov();
        Lens lens =
                new Lens(viewport.width, viewport.height, viewport.height / 2.0 / Math.tan(Math.toRadians(fov) / 2));
        Shift shift = RefractionScenes.shift(
                still,
                now,
                lens,
                lens.x(LEANING_AT),
                lens.y(LEANING_AT),
                lens.pixels(0.5, LEANING_AT.z),
                0.08 * viewport.height);
        double right = RefractionScenes.leaning(lens);
        Strength strength =
                RefractionScenes.strength(still, now, lens, BALL_AT, RefractionScenes.BALL, RefractionScenes.IOR);
        ctx.log(String.format(
                Locale.ROOT,
                "%s, field of view %.0f: flat, moved %s, worked out (%.1f, 0.0); the ball %s",
                viewport,
                fov,
                shift,
                right,
                strength));
        return shift.is(right, 0, 1) && strength.right(0.05, 0.4);
    }

    private static boolean panelsStay(TestContext ctx) {
        Rectangle viewport = Rectangle.of(ctx);
        int[] still = ctx.get(STILL);
        int[] now = EsUiTest.screenSnapshot();
        int inside = 0;
        int outside = 0;
        for (int i = 0; i < still.length; i++) {
            if (still[i] != now[i]) {
                if (viewport.has(i)) {
                    inside++;
                } else {
                    outside++;
                }
            }
        }
        ctx.log(inside + " pixels changed in the viewport, " + outside + " outside of it");
        return outside == 0 && inside > viewport.width * viewport.height / 50;
    }

    /**
     * Told by its pure colours, which nothing of the wall has, nor the paler axes of the floor's grid, that is of the
     * scene and bent with it: none of them gone, none anywhere else.
     */
    private static boolean gizmoStays(TestContext ctx) {
        Rectangle viewport = Rectangle.of(ctx);
        int[] still = viewport.of(ctx.<int[]>get(STILL));
        int[] now = viewport.of(EsUiTest.screenSnapshot());
        int coloured = 0;
        int changed = 0;
        for (int i = 0; i < still.length; i++) {
            if (coloured(still[i]) || coloured(now[i])) {
                coloured++;
                changed += still[i] == now[i] ? 0 : 1;
            }
        }
        ctx.log("of " + coloured + " pixels of the gizmo's colours " + changed + " changed");
        return coloured > 500 && changed == 0;
    }

    private static boolean coloured(int abgr) {
        int red = PackScenes.red(abgr);
        int green = PackScenes.green(abgr);
        int blue = PackScenes.blue(abgr);
        return Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue)) > 180;
    }

    /** It reads to the left, by so many columns: as many at the left edge read past it, and show the first. */
    private static boolean keepsWithin(TestContext ctx) {
        Rectangle viewport = Rectangle.of(ctx);
        int[] still = viewport.of(ctx.<int[]>get(STILL));
        int[] now = viewport.of(EsUiTest.screenSnapshot());
        int columns = viewport.height / 40;
        int same = 0;
        int rows = 0;
        // between the tools over the viewport's corner and the floor's grid
        for (int row = viewport.height * 11 / 50; row < viewport.height * 21 / 50; row++) {
            rows++;
            boolean all = true;
            for (int column = 1; column < columns; column++) {
                // the filter's rounding
                all &= Math.abs(PackScenes.luminance(now[row * viewport.width + column])
                                - PackScenes.luminance(still[row * viewport.width]))
                        <= 2;
            }
            same += all ? 1 : 0;
        }
        ctx.log("in " + same + " of " + rows + " rows the first " + columns + " columns show the edge");
        return same == rows;
    }
}

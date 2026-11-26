package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceType;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The prefab editor shows where a wind source is and which way it blows</b> (doc 72 §10.10): selected, a directional
 * one has its mark and an arrow down its object's forward — on the other side of the mark once the object is turned
 * round — and a point one its mark and the sphere of its radius; not selected, nothing (the gizmo menu's Show All is
 * off). Its Inspector notes a directional wind once the prefab is a body's (a movement component on it), and not on a
 * prop's prefab or for a point wind.
 *
 * <p>Read off the frame: the gizmo's own colour, counted over the viewport against how much of it was there before the
 * source was, and where those pixels sit.
 */
@LDLRegisterClient(
        name = "es_wind_gizmo",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WindGizmoScenario implements UIScenario {

    private static final String WIND = "es.wind_gizmo.wind";
    private static final String BASELINE = "es.wind_gizmo.baseline";
    private static final String ARROW = "es.wind_gizmo.arrow";
    private static final String FRAMES = "es.wind_gizmo.frames";
    private static final String NOTED = "es.wind_gizmo.noted";

    /** The selected wind source's colour (WindSourceGizmo's) */
    private static final int SELECTED = 0xFF96C8FF;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "gizmo", "cloth").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("count the wind colour with no wind source", ctx -> {
            ctx.require("the project has a root", EsUiTest.editor(ctx).prefabRoot() != null);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("a few frames drawn", ctx -> frames(ctx) >= 5);
        s.step("the baseline", ctx -> {
            ctx.put(BASELINE, pixels(ctx)[1]);
            ctx.log("the wind colour before any wind source: " + ctx.get(BASELINE) + " pixels");
        });
        s.step("a directional wind source, selected", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ESObject wind = new ESObject("GizmoWind");
            wind.transform().localPosition().set(0f, 1f, 0f);
            // its group open, as a click on its bar leaves it
            ESObjectInspector.unfold(wind.addComponent(new WindSourceComponent()));
            root.addChild(wind);
            ctx.put(WIND, wind);
            EsUiTest.prefab(ctx).select(wind);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("⭐ the Inspector names its type in words", ctx -> {
            String shown = inspectorText(ctx);
            ctx.log("the wind source's group says: " + shown);
            return shown.contains("Directional") && !shown.contains("DIRECTIONAL");
        });
        // ---- the note on a directional wind on a body's prefab: none here, the prefab a prop's ----
        s.step("watch the note on a prefab that does not move by itself", ctx -> {
            ctx.require("the note row is there to show", note(ctx) != null);
            ctx.put(FRAMES, 0);
            ctx.put(NOTED, false);
        });
        s.timeoutMs(5_000).waitUntil("thirty frames of it", ctx -> {
            if (noteShown(ctx)) {
                ctx.put(NOTED, true);
            }
            return frames(ctx) >= 30;
        });
        s.step("⭐ a directional wind on a prop's prefab: no note", ctx -> {
            ctx.require("never shown in those frames", !ctx.<Boolean>get(NOTED));
            // the prefab made a body: it moves by itself now
            EsUiTest.editor(ctx).prefabRoot().addComponent(new CharacterMovementComponent());
        });
        s.timeoutMs(5_000).waitUntil("⭐ on a body's prefab, the note says it blows the whole world", ctx -> {
            String note = I18n.get("es.wind_source.on_a_body");
            WindSourceComponent wind = ctx.<ESObject>get(WIND).getComponent(WindSourceComponent.class);
            ctx.log("the note shown: " + noteShown(ctx) + ", on a body: " + wind.isDirectionalOnABody());
            return noteShown(ctx) && inspectorText(ctx).contains(note);
        });
        s.timeoutMs(10_000).waitUntil("⭐ its mark and its arrow drawn", ctx -> {
            double[] drawn = pixels(ctx);
            if (frames(ctx) < 5 || drawn[1] < baseline(ctx) + 20) {
                return false;
            }
            ctx.put(ARROW, drawn);
            ctx.log("drawn over " + (int) drawn[1] + " pixels about row " + drawn[0] + ", column " + drawn[2]);
            return true;
        });
        s.screenshot("wind_gizmo_directional");
        s.step("the object turned round", ctx -> {
            ctx.<ESObject>get(WIND).transform().localRotation().rotationY((float) Math.PI);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("⭐ the arrow drawn the other way from the mark", ctx -> {
            if (frames(ctx) < 5) {
                return false;
            }
            double[] before = ctx.get(ARROW), now = pixels(ctx);
            double moved = Math.hypot(now[0] - before[0], now[2] - before[2]);
            ctx.log("now about row " + now[0] + ", column " + now[2] + " (" + (int) now[1] + " pixels): moved "
                    + moved);
            return now[1] >= baseline(ctx) + 20 && moved > 6;
        });
        s.step("a point wind of radius 1.5", ctx -> {
            WindSourceComponent wind = ctx.<ESObject>get(WIND).getComponent(WindSourceComponent.class);
            wind.setWindType(WindSourceType.POINT);
            wind.setRadius(1.5f);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("⭐ the sphere of its reach drawn, the arrow gone", ctx -> {
            if (frames(ctx) < 5) {
                return false;
            }
            double[] arrow = ctx.get(ARROW), now = pixels(ctx);
            ctx.log("a point wind over " + (int) now[1] + " pixels, the directional one " + (int) arrow[1]);
            return now[1] - baseline(ctx) > 3 * (arrow[1] - baseline(ctx));
        });
        s.timeoutMs(5_000).waitUntil("and the Inspector says Point", ctx -> {
            String shown = inspectorText(ctx);
            ctx.log("the wind source's group says: " + shown);
            return shown.contains("Point") && !shown.contains("POINT");
        });
        s.timeoutMs(5_000).waitUntil("⭐ a point wind on the body's prefab: no note", ctx -> !noteShown(ctx));
        s.step("the prefab a prop's again", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            root.removeComponent(root.getComponent(CharacterMovementComponent.class));
            ctx.put(FRAMES, 0);
        });
        s.screenshot("wind_gizmo_point");
        s.step("select the root instead", ctx -> {
            EsUiTest.prefab(ctx).select(EsUiTest.editor(ctx).prefabRoot());
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil("not selected, nothing of it drawn", ctx -> {
            if (frames(ctx) < 5) {
                return false;
            }
            double[] now = pixels(ctx);
            ctx.log("not selected: " + (int) now[1] + " pixels, " + baseline(ctx) + " before it");
            return now[1] <= baseline(ctx) + 5;
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /** Every word the Inspector's group for the wind source holds, shown or not. */
    private static String inspectorText(TestContext ctx) {
        return EsUiTest.textOf(group(ctx));
    }

    private static UIElement group(TestContext ctx) {
        var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
        ctx.require("the Inspector shows the object", shown instanceof ESObjectInspector);
        WindSourceComponent wind = ctx.<ESObject>get(WIND).getComponent(WindSourceComponent.class);
        return ((ESObjectInspector) shown).groupOf(wind);
    }

    /** The wind source group's line about a body's prefab, shown or not; null when there is none. */
    @Nullable
    private static UIElement note(TestContext ctx) {
        return find(group(ctx), I18n.get("es.wind_source.on_a_body"));
    }

    @Nullable
    private static UIElement find(UIElement element, String text) {
        if (element instanceof TextElement words && words.getText().getString().equals(text)) {
            return element;
        }
        for (UIElement child : element.getChildren()) {
            UIElement found = find(child, text);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Whether the note is shown: it and everything up to the group displayed, as the last layout had it. */
    private static boolean noteShown(TestContext ctx) {
        UIElement group = group(ctx);
        UIElement note = note(ctx);
        if (note == null) {
            return false;
        }
        for (UIElement at = note; at != null && at != group; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    private static double baseline(TestContext ctx) {
        return ctx.<Double>get(BASELINE);
    }

    /** The mean row of the scene view's pixels of the selected wind colour, how many there are, and their mean column. */
    private static double[] pixels(TestContext ctx) {
        int[][] rows = EsUiTest.pixelRows(EsUiTest.prefab(ctx).sceneView);
        int wantR = (SELECTED >> 16) & 0xFF, wantG = (SELECTED >> 8) & 0xFF, wantB = SELECTED & 0xFF;
        long sumY = 0, sumX = 0;
        int count = 0;
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length; x++) {
                int abgr = rows[y][x];
                if (Math.abs((abgr & 0xFF) - wantR) <= 20
                        && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= 20
                        && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= 20) {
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
}

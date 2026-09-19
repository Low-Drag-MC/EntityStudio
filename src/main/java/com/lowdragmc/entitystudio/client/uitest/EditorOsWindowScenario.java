package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.client.window.OsWindowManager;
import com.lowdragmc.lowdraglib2.editor.settings.AppearanceSettings;
import com.lowdragmc.lowdraglib2.editor.ui.EditorOsWindow;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SplitView;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.UISurface;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import com.mojang.blaze3d.platform.NativeImage;

import java.util.Arrays;

/**
 * The editor in an operating-system window of its own.
 *
 * <p>The assertion this exists for is one line: <b>no screen is open</b> while the editor is up. A
 * screen holds the keyboard and the pointer, so an editor in one is an editor you close before you
 * can move. The rest is about the move being lossless, and about the window still being usable —
 * panes resize, tooltips stay inside it.
 */
@LDLRegisterClient(name = "es_editor_window", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorOsWindowScenario implements UIScenario {

    private static final String EDITOR_BEFORE = "editor_before";
    private static final String PROJECT_BEFORE = "project_before";
    private static final String SPLIT_BEFORE = "split_before";
    private static final String SPLIT_AIM = "split_aim";
    private static final String TOOLTIP_BASELINE = "tooltip_baseline";

    /** The top-right corner sampled for the tooltip check, in framebuffer pixels. */
    private static final int CORNER_WIDTH = 420;
    private static final int CORNER_HEIGHT = 120;
    /** Rows off the top that must stay untouched; anything drawn in row 0 has overflowed. */
    private static final int TOP_ROWS = 3;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "window").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        // Named rather than left to cascade: everything below fails in a confusing way when the
        // platform simply has no second window to give — native fullscreen, or a headless run
        // without a real GLFW platform — and this says so in one line instead of five red steps.
        s.check("a second window can be opened at all", ctx -> OsWindowManager.isAvailable())

                .group("the title bar offers the move", g -> g
                        // A fresh instance, not this editor's: its own preference has been written by
                        // earlier runs, and what is pinned here is the out-of-the-box default.
                        .check("an editor asks for a screen until the toggle says otherwise",
                                ctx -> !new AppearanceSettings().isPreferOsWindow())
                        .check("the host toggle is there", ctx ->
                                ctx.query("#" + EditorWindow.HOST_TOGGLE_ID).count() == 1)
                        .screenshot("01_editor_docked_in_the_game_window"))

                .group("popping out", g -> g
                        .step("remember what is open", ctx -> {
                            ctx.put(EDITOR_BEFORE, EsUiTest.editor(ctx));
                            ctx.put(PROJECT_BEFORE, EsUiTest.editor(ctx).getCurrentProject());
                        })
                        .step("move the editor into a window of its own", ctx ->
                                ctx.check("it reported success", editorWindow(ctx).popOutToOsWindow()))
                        // The window's UI lays out on its first frame and the scene rebuilds its cache
                        // over several more; a capture before that is a capture of a blank target.
                        .frames(60)

                        // ⭐ The point of the whole feature.
                        .check("no screen is open, so the game is playable", ctx -> ctx.mc().screen == null)
                        .check("the editor is in a window of its own", ctx -> editorWindow(ctx).isInOsWindow())

                        // Moved, not rebuilt: a "pop out" that quietly builds a second editor would
                        // pass every check above and lose the open document.
                        .check("it is the same editor instance",
                                ctx -> EsUiTest.editor(ctx) == ctx.get(EDITOR_BEFORE))
                        .check("with the same project still open",
                                ctx -> EsUiTest.editor(ctx).getCurrentProject() == ctx.get(PROJECT_BEFORE))
                        .check("and its elements now belong to the window's UI",
                                ctx -> EsUiTest.editor(ctx).getModularUI()
                                        == editorWindow(ctx).getOsWindow().getModularUI())

                        .step("the preview scene drew into the window's own framebuffer", ctx -> {
                            var window = editorWindow(ctx).getOsWindow();
                            ctx.require("the editor has a window", window != null);
                            var surface = window.surface();
                            ctx.require("the window has a surface", surface != null);
                            var image = FrameCapture.grab(surface.target());
                            try {
                                var out = ctx.outDir().resolve("screenshots").resolve("es_editor_window")
                                        .resolve("02_editor_window_contents.png");
                                FrameCapture.write(image, out);
                                ctx.attach("editor_window_capture", out.toString());
                                ctx.check("the viewport is not a flat colour", !isRegionUniform(
                                        image, EsUiTest.editor(ctx).sceneView.sceneEditor, surface.guiScale()));
                            } catch (java.io.IOException e) {
                                throw new IllegalStateException("could not write the editor window capture", e);
                            } finally {
                                FrameCapture.closeQuietly(image);
                            }
                        })
                        // The game's own frame, which should now be the world - no editor over it.
                        .screenshot("03_game_window_while_editing"))

                // Splitters are driven by DRAG_SOURCE_UPDATE, which only arrives from mouseDragged —
                // a different input path from the clicks above, so nothing already asserted covers it.
                .group("the panes can still be resized", g -> g
                        .step("aim at the widest splitter's divider", ctx -> {
                            var split = widestSplitter(ctx);
                            ctx.put(SPLIT_BEFORE, split.getPercentage());
                            var divider = split.getPositionX() + split.first.getSizeWidth()
                                    - split.getBorderSize() / 2f;
                            var middle = split.getPositionY() + split.getSizeHeight() / 2f;
                            ctx.put(SPLIT_AIM, new float[]{divider, middle});
                            ctx.input(requireWindow(ctx)).moveTo(divider, middle);
                        })
                        // ⚠️ Posted events drain on the NEXT frame: a hover read in the same step is
                        // the hover from before the aim. The two checks below localise a failure to
                        // the hit test, the press, or the drag update.
                        .frames(2)
                        .check("the divider is what the pointer found", ctx -> {
                            var hovered = requireWindow(ctx).getModularUI().getLastHoveredElement();
                            ctx.log("hovered: " + (hovered == null ? "<none>" : hovered.getElementName()));
                            for (var e = hovered; e != null; e = e.getParent()) {
                                if (e instanceof SplitView) return true;
                            }
                            return false;
                        })
                        .step("press", ctx -> ctx.input(requireWindow(ctx)).mouseDown(Keys.MOUSE_LEFT))
                        .frames(2)
                        .check("the press started a drag",
                                ctx -> requireWindow(ctx).getModularUI().getDragHandler().isDragging())
                        .step("pull it right", ctx -> {
                            float[] aim = ctx.get(SPLIT_AIM);
                            ctx.input(requireWindow(ctx)).moveTo(aim[0] + 40f, aim[1]);
                        })
                        .frames(2)
                        .step("release", ctx -> ctx.input(requireWindow(ctx)).mouseUp(Keys.MOUSE_LEFT))
                        .frames(10)
                        .check("the split moved", ctx ->
                                Math.abs(widestSplitter(ctx).getPercentage() - (float) ctx.get(SPLIT_BEFORE)) > 0.5f)
                        .screenshotSurface("05_panes_resized", EditorOsWindowScenario::requireSurface))

                .group("a tooltip stays inside the window", g -> g
                        .step("record the corner with nothing hovered",
                                ctx -> ctx.put(TOOLTIP_BASELINE, cornerPixels(ctx)))
                        .step("hover the host toggle", ctx -> ctx.input(requireWindow(ctx))
                                .moveTo(ctx.in(requireWindow(ctx).getModularUI(),
                                        "#" + EditorWindow.HOST_TOGGLE_ID).one().element()))
                        // Waited for rather than asserted after a fixed count: the pointer has to be
                        // drained, the hover resolved and a frame drawn, and "ten frames is surely
                        // enough" is how this went red one run in three.
                        .waitUntil("the toggle is hovered", ctx -> {
                            var hovered = requireWindow(ctx).getModularUI().getLastHoveredElement();
                            for (var e = hovered; e != null; e = e.getParent()) {
                                if (EditorWindow.HOST_TOGGLE_ID.equals(e.getId())) return true;
                            }
                            return false;
                        })
                        .waitUntil("its tooltip is up", ctx ->
                                !Arrays.equals(ctx.get(TOOLTIP_BASELINE), cornerPixels(ctx)))
                        .step("it did not overflow the top", ctx -> {
                            var image = FrameCapture.grab(requireSurface(ctx).target());
                            try {
                                var out = ctx.outDir().resolve("screenshots").resolve("es_editor_window")
                                        .resolve("06_toggle_tooltip.png");
                                FrameCapture.write(image, out);
                                ctx.attach("tooltip_capture", out.toString());
                            } catch (java.io.IOException e) {
                                throw new IllegalStateException("could not write the tooltip capture", e);
                            } finally {
                                FrameCapture.closeQuietly(image);
                            }
                            // The wait above already proved a tooltip is on screen, so this alone is
                            // the claim: none of it landed in the rows off the top edge.
                            ctx.check("the topmost rows are untouched",
                                    sameRows(ctx.get(TOOLTIP_BASELINE), cornerPixels(ctx),
                                            CORNER_WIDTH, TOP_ROWS));
                        }))

                .group("docking back", g -> g
                        .step("put it back in the game window", ctx ->
                                ctx.check("it reported success", editorWindow(ctx).dockIntoGameWindow()))
                        .frames(20)
                        .check("a screen is open again", ctx -> ctx.mc().screen instanceof ModularUIScreen)
                        .check("the window closed", ctx -> !OsWindowManager.hasWindows())
                        .check("still the same editor", ctx -> EsUiTest.editor(ctx) == ctx.get(EDITOR_BEFORE))
                        .check("still the same project",
                                ctx -> EsUiTest.editor(ctx).getCurrentProject() == ctx.get(PROJECT_BEFORE))
                        .screenshot("04_editor_docked_again"))

                // The editor is a screen unless the title bar toggle asked otherwise, and docking back
                // is that toggle being taken away again.
                .group("re-opening honours the docked choice", g -> g
                        .check("it no longer asks for a window",
                                ctx -> !editorWindow(ctx).prefersOsWindow())
                        .step("open it again the way the command does", ctx -> editorWindow(ctx).show())
                        .frames(10)
                        .check("it came back as a screen", ctx -> ctx.mc().screen instanceof ModularUIScreen)
                        .check("and opened no window", ctx -> !OsWindowManager.hasWindows()))

                // The same choice from the Settings page rather than the title bar button: it is one
                // value, so a settings row that only takes effect on the next open would be a row
                // that appears to do nothing.
                .group("the settings row moves the editor too", g -> g
                        .step("ask for a window in the settings", ctx -> applyHostSetting(ctx, true))
                        .frames(20)
                        .check("it went to one", ctx -> editorWindow(ctx).isInOsWindow())
                        .step("ask for a screen again", ctx -> applyHostSetting(ctx, false))
                        .frames(20)
                        .check("it came back", ctx -> !editorWindow(ctx).isInOsWindow())
                        .check("and a screen is open", ctx -> ctx.mc().screen instanceof ModularUIScreen))

                .check("no window host ever threw while being driven",
                        ctx -> OsWindowManager.totalFailures() == 0)

                .teardown("close any window the run left behind", ctx -> {
                    for (var host : OsWindowManager.hosts()) {
                        OsWindowManager.close(host);
                    }
                })
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /** Writes the host preference the way the Settings page does, and applies it. */
    private static void applyHostSetting(TestContext ctx, boolean preferOsWindow) {
        var editor = EsUiTest.editor(ctx);
        editor.editorSettings.getSettings(AppearanceSettings.ID).ifPresent(settings -> {
            if (settings instanceof AppearanceSettings appearance) {
                appearance.setPreferOsWindow(preferOsWindow);
            }
        });
        editor.editorSettings.applyCurrentSettings();
    }

    private static EditorOsWindow requireWindow(TestContext ctx) {
        var window = editorWindow(ctx).getOsWindow();
        if (window == null) {
            throw new IllegalStateException("the editor is not in a window of its own");
        }
        return window;
    }

    private static UISurface requireSurface(TestContext ctx) {
        var surface = requireWindow(ctx).surface();
        if (surface == null) {
            throw new IllegalStateException("the window has no surface");
        }
        return surface;
    }

    /**
     * The editor's main left/right splitter. Widest rather than first: the editor nests several, and
     * "first" is registry order, which moves to a different splitter the next time a pane is added.
     */
    private static SplitView.Horizontal widestSplitter(TestContext ctx) {
        SplitView.Horizontal widest = null;
        for (var ref : ctx.in(requireWindow(ctx).getModularUI()).type(SplitView.Horizontal.class).list()) {
            if (ref.element() instanceof SplitView.Horizontal split
                    && split.isDisplayed() && split.getSizeWidth() > 0
                    && (widest == null || split.getSizeWidth() > widest.getSizeWidth())) {
                widest = split;
            }
        }
        if (widest == null) {
            throw new IllegalStateException("no horizontal splitter in the editor window");
        }
        return widest;
    }

    /** The window's top-right corner as raw pixels — where the toggle and its tooltip are. */
    private static int[] cornerPixels(TestContext ctx) {
        var image = FrameCapture.grab(requireSurface(ctx).target());
        try {
            int x0 = Math.max(0, image.getWidth() - CORNER_WIDTH);
            int height = Math.min(CORNER_HEIGHT, image.getHeight());
            var pixels = new int[CORNER_WIDTH * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < CORNER_WIDTH; x++) {
                    int sx = x0 + x;
                    pixels[y * CORNER_WIDTH + x] =
                            sx < image.getWidth() ? image.getPixelRGBA(sx, y) : 0;
                }
            }
            return pixels;
        } finally {
            FrameCapture.closeQuietly(image);
        }
    }

    /** Whether the first {@code rows} rows of two same-shaped pixel blocks are identical. */
    private static boolean sameRows(int[] before, int[] after, int width, int rows) {
        int end = Math.min(width * rows, Math.min(before.length, after.length));
        for (int i = 0; i < end; i++) {
            if (before[i] != after[i]) return false;
        }
        return true;
    }

    private static EditorWindow editorWindow(TestContext ctx) {
        var window = EsUiTest.editor(ctx).getWindow();
        if (window == null) {
            throw new IllegalStateException("the editor is not in an EditorWindow");
        }
        return window;
    }

    /**
     * Whether {@code element}'s own rectangle is a single flat colour. Its bounds, not the whole
     * image: the chrome draws regardless and would answer for a blank viewport. Sampled on a grid.
     */
    private static boolean isRegionUniform(NativeImage image, UIElement element, double guiScale) {
        int x0 = Math.max(0, (int) (element.getPositionX() * guiScale));
        int y0 = Math.max(0, (int) (element.getPositionY() * guiScale));
        int x1 = Math.min(image.getWidth(), (int) ((element.getPositionX() + element.getSizeWidth()) * guiScale));
        int y1 = Math.min(image.getHeight(), (int) ((element.getPositionY() + element.getSizeHeight()) * guiScale));
        if (x1 - x0 < 2 || y1 - y0 < 2) return true;
        int first = image.getPixelRGBA(x0, y0);
        int stepX = Math.max(1, (x1 - x0) / 48);
        int stepY = Math.max(1, (y1 - y0) / 48);
        for (int y = y0; y < y1; y += stepY) {
            for (int x = x0; x < x1; x += stepX) {
                if (image.getPixelRGBA(x, y) != first) return false;
            }
        }
        return true;
    }
}

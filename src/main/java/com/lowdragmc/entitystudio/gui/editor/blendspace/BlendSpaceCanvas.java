package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.lowdragmc.entitystudio.core.clip.BlendSpaceTriangulation;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimAssetNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The blend space's sample layout — Persona's blend space grid: samples are draggable points, and
 * a crosshair you drag around drives the preview so you can feel the blend instead of guessing at
 * numbers.
 *
 * <p><b>A plain element, not a pan/zoom canvas.</b> This started on the same {@code GraphView} the
 * state machine uses, which was the wrong base: a blend space has fixed extents, so there is
 * nothing to pan to and nothing to zoom into — Unreal's does neither. Everything that base class
 * bought had to be fought instead. Auto-fitting a world rect raced the layout (framing computed
 * from a half-laid-out pane, then latched); its left-drag pan claimed the press before the edit
 * gestures could; and chrome drawn in world units swelled with the zoom. Mapping the axis ranges
 * straight onto the content rect deletes all of it: the layout engine handles resizing, and screen
 * pixels are the only unit in play.
 */
public class BlendSpaceCanvas extends UIElement {

    /** Inset from the pane edge, leaving room for the rulers. */
    private static final float PAD_LEFT = 34f;
    private static final float PAD_RIGHT = 12f;
    private static final float PAD_TOP = 16f;
    private static final float PAD_BOTTOM = 14f;

    private static final float SAMPLE_RADIUS = 4f;
    private static final float GRID_LINE = 1f;
    private static final float FRAME_LINE = 1.5f;
    private static final float CURSOR_ARM = 7f;
    private static final float TEXT_SCALE = 0.6f;
    private static final float LABEL_MAX_WIDTH = 70f;

    private static final int FRAME_COLOR = 0xFF9A9A9A;
    private static final int GRID_COLOR = 0xFF3A3A3A;
    private static final int MESH_COLOR = 0xFF5A5A5A;
    private static final int SAMPLE_FILL = 0xFFDCDCDC;
    private static final int SAMPLE_BORDER = 0xFF2A2A2A;
    private static final int SELECTED_COLOR = 0xFFFF8800;
    private static final int CURSOR_COLOR = 0xFF50C878;
    /** The cursor's colour scaled by 0.7, alpha included, as Unreal draws its filtered position. */
    private static final int FILTERED_COLOR = 0xB3388C54;
    private static final float FILTERED_RADIUS = 3f;
    private static final int TEXT_COLOR = 0xFFAAAAAA;

    private record SampleDrag(BlendSpaceDocument.Sample sample) {
    }

    private static final Object CURSOR_DRAG = new Object();

    private final BlendSpaceDocument document;
    private final SDFRectTexture dot = new SDFRectTexture();
    private final SDFRectTexture frame = new SDFRectTexture();
    /** Called when the LAYOUT changed (a sample moved or was added/removed) — rebinds the preview. */
    private final Runnable onLayoutChanged;
    /** Called when only the crosshair moved — cheap, just writes the preview's X/Y parameters. */
    private final Consumer<Vector2f> onCursorMoved;
    private final Consumer<BlendSpaceDocument.Sample> onSampleSelected;
    /** Called when samples were ADDED or REMOVED, so the details pane can re-list them. */
    private Runnable onSamplesChanged = () -> {
    };
    /** Fired while a sample is being dragged, so the details panel's numbers keep up. */
    private Consumer<BlendSpaceDocument.Sample> onSampleMoved = sample -> {
    };
    /** Where the preview is actually sampling the space, or null while nothing is running. */
    private Supplier<float[]> filteredPosition = () -> null;

    @Nullable
    private BlendSpaceDocument.Sample selected;
    /** Crosshair position in axis units. */
    private float cursorX, cursorY;

    public BlendSpaceCanvas(BlendSpaceDocument document, Runnable onLayoutChanged,
                            Consumer<Vector2f> onCursorMoved,
                            Consumer<BlendSpaceDocument.Sample> onSampleSelected) {
        this.document = document;
        this.onLayoutChanged = onLayoutChanged;
        this.onCursorMoved = onCursorMoved;
        this.onSampleSelected = onSampleSelected;
        addClass("es-blendspace-canvas");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).flex(1));

        cursorX = document.axisX().min();
        cursorY = document.isTwoDimensional() ? (document.axisY().min() + document.axisY().max()) / 2f : 0f;

        addEventListener(UIEvents.MOUSE_DOWN, this::onCanvasMouseDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onDragEnd);
        addEventListener(UIEvents.DRAG_PERFORM, this::onDropClip);
        addEventListener(UIEvents.MOUSE_UP, this::onMouseUp);
    }

    public BlendSpaceCanvas setOnSampleMoved(Consumer<BlendSpaceDocument.Sample> callback) {
        this.onSampleMoved = callback;
        return this;
    }

    public BlendSpaceCanvas setOnSamplesChanged(Runnable callback) {
        this.onSamplesChanged = callback;
        return this;
    }

    /**
     * Where to draw the second marker: the point the running preview is actually sampling, in axis
     * units — see {@link #filteredPosition()}.
     */
    public BlendSpaceCanvas setFilteredPosition(Supplier<float[]> source) {
        this.filteredPosition = source;
        return this;
    }

    /**
     * The point the preview is actually sampling: the crosshair after the axes' smoothing, clamped
     * or wrapped onto them. Unreal's blend space editor draws it under the preview point, dimmer
     * ({@code SAnimationBlendSpaceGridWidget.cpp:675-680}), and it is the only thing on screen that
     * shows what Smoothing Time and Wrap Input do: with smoothing on it trails the crosshair, and on
     * a wrapping axis it goes round through the edge instead of back across the grid.
     *
     * @return {@code {x, y}} in axis units, or null while there is no preview running
     */
    @Nullable
    public float[] filteredPosition() {
        return filteredPosition.get();
    }

    public float cursorX() {
        return cursorX;
    }

    public float cursorY() {
        return cursorY;
    }

    @Nullable
    public BlendSpaceDocument.Sample selected() {
        return selected;
    }

    public void selectSample(@Nullable BlendSpaceDocument.Sample sample) {
        this.selected = sample;
    }

    /** Drops the crosshair on a point, as if it had been dragged there. */
    public void setCursor(float x, float y) {
        cursorX = clampX(x);
        cursorY = document.isTwoDimensional() ? clampY(y) : 0f;
        onCursorMoved.accept(new Vector2f(cursorX, cursorY));
    }

    // ---- axis units <-> screen pixels
    //
    // The plot rectangle is the content box minus the ruler margins. Both directions are simple
    // affine maps, so there is no transform to keep in sync and nothing to re-fit on resize.

    private float plotLeft() {
        return getContentX() + PAD_LEFT;
    }

    private float plotTop() {
        return getContentY() + PAD_TOP;
    }

    private float plotWidth() {
        return Math.max(1f, getContentWidth() - PAD_LEFT - PAD_RIGHT);
    }

    private float plotHeight() {
        return Math.max(1f, getContentHeight() - PAD_TOP - PAD_BOTTOM);
    }

    /** Screen x for an axis value. */
    public float plotX(float axisValue) {
        return plotLeft() + normalize(axisValue, document.axisX().min(), document.axisX().max()) * plotWidth();
    }

    /** Screen y for an axis value; +Y reads upward, like every other 2D chart. */
    public float plotY(float axisValue) {
        if (!document.isTwoDimensional()) {
            return plotTop() + plotHeight() / 2f;
        }
        return plotTop() + (1f - normalize(axisValue, document.axisY().min(), document.axisY().max())) * plotHeight();
    }

    private float axisXAt(float screenX) {
        float t = (screenX - plotLeft()) / plotWidth();
        return document.axisX().min() + t * (document.axisX().max() - document.axisX().min());
    }

    private float axisYAt(float screenY) {
        float t = (screenY - plotTop()) / plotHeight();
        return document.axisY().min() + (1f - t) * (document.axisY().max() - document.axisY().min());
    }

    private static float normalize(float value, float min, float max) {
        return max - min < 1e-6f ? 0f : (value - min) / (max - min);
    }

    /**
     * Screen position of a point given in AXIS units — for tooling and the screenshot harness, so
     * a gesture can aim at "Speed 480" rather than at a fraction of the pane.
     */
    public Vector2f axisToScreen(float axisValueX, float axisValueY) {
        return new Vector2f(plotX(axisValueX), plotY(axisValueY));
    }

    /**
     * A screen point that scrubs the crosshair to {@code axisValueX} without landing on a sample.
     *
     * <p>In a 1D space every sample sits on the line you want to scrub, and pressing on one grabs
     * the sample instead (the intended interaction), so this aims well clear of that row.
     */
    public Vector2f scrubPoint(float axisValueX, float axisValueY) {
        if (document.isTwoDimensional()) {
            return axisToScreen(axisValueX, axisValueY);
        }
        return new Vector2f(plotX(axisValueX), plotTop() + plotHeight() * 0.82f);
    }

    // ---- interaction

    private void onCanvasMouseDown(UIEvent event) {
        if (event.button != 0) {
            return;
        }
        // Dragging anywhere scrubs the preview point; dragging ON a sample moves that sample
        // instead, and Ctrl overrides that so a dense layout still has somewhere to scrub from
        BlendSpaceDocument.Sample hit = net.minecraft.client.gui.screens.Screen.hasControlDown()
                ? null : sampleAt(event.x, event.y);
        if (hit != null) {
            selected = hit;
            onSampleSelected.accept(hit);
            startDrag(new SampleDrag(hit), null);
        } else {
            moveCursorTo(event.x, event.y);
            startDrag(CURSOR_DRAG, null);
        }
        event.stopPropagation();
    }

    private void onDragUpdate(UIEvent event) {
        Object dragging = event.dragHandler == null ? null : event.dragHandler.getDraggingObject();
        if (dragging instanceof SampleDrag drag) {
            drag.sample.x = document.snapX(axisXAt(event.x));
            drag.sample.y = document.snapY(axisYAt(event.y));
            onSampleMoved.accept(drag.sample);
        } else if (dragging == CURSOR_DRAG) {
            moveCursorTo(event.x, event.y);
        }
    }

    private void onDragEnd(UIEvent event) {
        if (event.dragHandler != null && event.dragHandler.getDraggingObject() instanceof SampleDrag) {
            // rebinding re-triangulates and re-resolves clips, so it happens on release rather
            // than every frame of the drag; the crosshair keeps updating live throughout
            onLayoutChanged.run();
        }
    }

    /** Dropping a clip creates a sample where it landed — the fast way to build a locomotion set. */
    private void onDropClip(UIEvent event) {
        if (event.dragHandler == null) {
            return;
        }
        String clipRef = AnimAssetNodes.clipRefOf(event.dragHandler.getDraggingObject());
        if (clipRef == null) {
            return;
        }
        selected = document.addSample(clipRef, document.snapX(axisXAt(event.x)),
                document.snapY(axisYAt(event.y)));
        onSampleSelected.accept(selected);
        onLayoutChanged.run();
        onSamplesChanged.run();
        event.stopPropagation();
    }

    private void onMouseUp(UIEvent event) {
        if (event.button != 1) {
            return;
        }
        BlendSpaceDocument.Sample hit = sampleAt(event.x, event.y);
        if (hit == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf("es.blendspace.delete_sample", () -> {
            document.removeSample(hit);
            if (selected == hit) {
                selected = null;
            }
            onLayoutChanged.run();
            onSamplesChanged.run();
        });
        var mui = getModularUI();
        if (mui != null) {
            var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
            var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                    .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                    .setOnNodeClicked(TreeBuilder.Menu::handle);
            contextMenu.addClass("__node-graph-view_context-menu__");
            Style.importantPipeline(contextMenu.getLayout(), l -> l.left(offset.x).top(offset.y));
            mui.ui.rootElement.addChild(contextMenu);
        }
        event.stopPropagation();
    }

    private void moveCursorTo(float screenX, float screenY) {
        cursorX = clampX(axisXAt(screenX));
        cursorY = document.isTwoDimensional() ? clampY(axisYAt(screenY)) : 0f;
        onCursorMoved.accept(new Vector2f(cursorX, cursorY));
    }

    private float clampX(float value) {
        return Math.max(document.axisX().min(), Math.min(document.axisX().max(), value));
    }

    private float clampY(float value) {
        return Math.max(document.axisY().min(), Math.min(document.axisY().max(), value));
    }

    @Nullable
    private BlendSpaceDocument.Sample sampleAt(float screenX, float screenY) {
        float reach = SAMPLE_RADIUS + 3f;
        List<BlendSpaceDocument.Sample> samples = document.samples();
        for (int i = samples.size() - 1; i >= 0; i--) {
            BlendSpaceDocument.Sample sample = samples.get(i);
            float dx = plotX(sample.x) - screenX;
            float dy = plotY(sample.y) - screenY;
            if (dx * dx + dy * dy <= reach * reach) {
                return sample;
            }
        }
        return null;
    }

    // ---- drawing

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        GuiGraphics graphics = guiContext.graphics;
        drawGrid(graphics);
        drawMesh(graphics);
        drawFrame(graphics);
        for (BlendSpaceDocument.Sample sample : document.samples()) {
            drawSample(graphics, sample);
        }
        drawCursor(graphics);
        drawRulers(graphics);
        // the hint has to state the gesture that actually exists: the old one advertised Ctrl as
        // the way to set the preview point, when plain dragging already does it
        text(graphics, "Drag: preview point  |  Drag a sample: move it  |  Ctrl: scrub over a sample",
                getContentX() + 3, getContentY() + 3);
    }

    /** Interior division lines only — the border is drawn on top, as one closed loop. */
    private void drawGrid(GuiGraphics graphics) {
        int divX = document.axisX().divisions();
        int divY = document.isTwoDimensional() ? document.axisY().divisions() : 1;
        float left = plotLeft(), top = plotTop(), right = left + plotWidth(), bottom = top + plotHeight();
        for (int i = 1; i < divX; i++) {
            float x = left + plotWidth() * i / divX;
            line(graphics, x, top, x, bottom, GRID_COLOR, GRID_LINE);
        }
        for (int i = 1; i < divY; i++) {
            float y = top + plotHeight() * i / divY;
            line(graphics, left, y, right, y, GRID_COLOR, GRID_LINE);
        }
    }

    /**
     * The plot border: a stroked rect with no fill.
     *
     * <p>Drawn as one rect rather than four line segments, which left the corners visibly open —
     * a stroked line covers its own length, not the mitre where two of them meet.
     */
    private void drawFrame(GuiGraphics graphics) {
        frame.setColor(0).setBorderColor(FRAME_COLOR).setStroke(FRAME_LINE).setRadius(0f);
        frame.draw(graphics, 0, 0, plotLeft(), plotTop(), plotWidth(), plotHeight(), 0);
    }

    /**
     * The blend mesh: which samples actually blend with which.
     *
     * <p>Unreal draws this for a reason — the triangulation is the only thing that explains why a
     * point blends the samples it does, and a badly placed sample shows up here as a sliver
     * triangle long before it shows up as a bad pose.
     */
    private void drawMesh(GuiGraphics graphics) {
        List<BlendSpaceDocument.Sample> samples = document.samples();
        if (samples.size() < 2) {
            return;
        }
        BlendSpaceTriangulation triangulation = BlendSpaceTriangulation.of(document.toAsset());
        List<Vector2f> segment = new ArrayList<>(2);
        if (triangulation.isOneDimensional()) {
            int[] order = triangulation.lineOrder();
            for (int i = 1; i < order.length; i++) {
                meshEdge(graphics, segment, samples.get(order[i - 1]), samples.get(order[i]));
            }
            return;
        }
        for (int t = 0; t < triangulation.triangleCount(); t++) {
            for (int corner = 0; corner < 3; corner++) {
                meshEdge(graphics, segment, samples.get(triangulation.triangleVertex(t, corner)),
                        samples.get(triangulation.triangleVertex(t, (corner + 1) % 3)));
            }
        }
    }

    private void meshEdge(GuiGraphics graphics, List<Vector2f> scratch,
                          BlendSpaceDocument.Sample a, BlendSpaceDocument.Sample b) {
        scratch.clear();
        scratch.add(new Vector2f(plotX(a.x), plotY(a.y)));
        scratch.add(new Vector2f(plotX(b.x), plotY(b.y)));
        DrawerHelper.drawLines(graphics, scratch, MESH_COLOR, MESH_COLOR, GRID_LINE);
    }

    private void drawSample(GuiGraphics graphics, BlendSpaceDocument.Sample sample) {
        float cx = plotX(sample.x);
        float cy = plotY(sample.y);
        if (sample == selected) {
            circle(graphics, cx, cy, SAMPLE_RADIUS + 2.5f, SELECTED_COLOR, 0, 0f);
        }
        circle(graphics, cx, cy, SAMPLE_RADIUS, SAMPLE_FILL, SAMPLE_BORDER, 1f);
        String label = AssetLookup.displayName(sample.clipRef);
        if (!label.isEmpty()) {
            // under the dot, centred and elided: hanging the name off to the right runs it out of
            // the frame for any sample sitting at the top end of an axis
            elidedText(graphics, label, cx, cy + SAMPLE_RADIUS + 2);
        }
    }

    /** The crosshair — where the preview is asked to be — over where it actually is. */
    private void drawCursor(GuiGraphics graphics) {
        float[] filtered = filteredPosition();
        if (filtered != null) {
            circle(graphics, plotX(filtered[0]), plotY(filtered[1]), FILTERED_RADIUS, FILTERED_COLOR, 0, 0f);
        }
        float cx = plotX(cursorX);
        float cy = plotY(cursorY);
        line(graphics, cx - CURSOR_ARM, cy, cx + CURSOR_ARM, cy, CURSOR_COLOR, 1.5f);
        line(graphics, cx, cy - CURSOR_ARM, cx, cy + CURSOR_ARM, CURSOR_COLOR, 1.5f);
        circle(graphics, cx, cy, 2f, CURSOR_COLOR, 0, 0f);
    }

    /** Min/max at the ends and the axis name with direction arrows, like Persona's rulers. */
    private void drawRulers(GuiGraphics graphics) {
        float left = plotLeft(), top = plotTop();
        float right = left + plotWidth(), bottom = top + plotHeight();
        text(graphics, format(document.axisX().min()), left, bottom + 3);
        rightText(graphics, format(document.axisX().max()), right, bottom + 3);
        centeredText(graphics, "<- " + document.axisX().name() + " ->", (left + right) / 2f, bottom + 3);
        if (document.isTwoDimensional()) {
            rightText(graphics, format(document.axisY().max()), left - 4, top);
            rightText(graphics, format(document.axisY().min()), left - 4, bottom - 6);
            // pinned to the pane edge, not the plot edge: at the plot edge it collides with the
            // label of any sample sitting mid-axis
            text(graphics, document.axisY().name(), getContentX() + 2, (top + bottom) / 2f - 3);
        }
    }

    private static String format(float value) {
        return Math.abs(value - Math.round(value)) < 0.01f
                ? String.valueOf(Math.round(value)) : String.format("%.2f", value);
    }

    private static void line(GuiGraphics graphics, float x1, float y1, float x2, float y2,
                             int color, float width) {
        DrawerHelper.drawLines(graphics, List.of(new Vector2f(x1, y1), new Vector2f(x2, y2)),
                color, color, width);
    }

    private void circle(GuiGraphics graphics, float centerX, float centerY, float radius,
                        int fill, int border, float stroke) {
        dot.setColor(fill).setBorderColor(border).setStroke(stroke).setRadius(radius);
        dot.draw(graphics, 0, 0, centerX - radius, centerY - radius, radius * 2, radius * 2, 0);
    }

    private static void text(GuiGraphics graphics, String text, float x, float y) {
        DrawerHelper.drawText(graphics, text, x, y, TEXT_SCALE, TEXT_COLOR, false);
    }

    private static void rightText(GuiGraphics graphics, String text, float right, float top) {
        text(graphics, text, right - textWidth(text), top);
    }

    private static void centeredText(GuiGraphics graphics, String text, float centerX, float top) {
        text(graphics, text, centerX - textWidth(text) / 2f, top);
    }

    private static float textWidth(String text) {
        return Minecraft.getInstance().font.width(text) * TEXT_SCALE;
    }

    /** Centred on {@code centerX}, truncated with an ellipsis past {@link #LABEL_MAX_WIDTH}. */
    private static void elidedText(GuiGraphics graphics, String text, float centerX, float top) {
        var font = Minecraft.getInstance().font;
        String shown = text;
        if (font.width(shown) * TEXT_SCALE > LABEL_MAX_WIDTH) {
            int budget = (int) (LABEL_MAX_WIDTH / TEXT_SCALE) - font.width("...");
            shown = font.plainSubstrByWidth(shown, Math.max(0, budget)) + "...";
        }
        text(graphics, shown, centerX - font.width(shown) * TEXT_SCALE / 2f, top);
    }
}

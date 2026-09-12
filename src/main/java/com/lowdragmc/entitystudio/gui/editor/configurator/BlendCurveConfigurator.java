package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.montage.BlendCurve;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A row that draws a {@link BlendCurve} and lets its two handles be dragged — the shape of a blend,
 * authored by pulling it rather than by typing four numbers.
 *
 * <p>The plot is the unit square: {@code alpha} left to right, blended alpha bottom to top, with the
 * two end points pinned at its corners. Handles stay inside it because the result is clamped to
 * {@code [0, 1]} anyway (as Unreal clamps it), so a handle dragged outside would describe a piece of
 * curve that can never be seen.
 *
 * <p>LDLib2 has no curve configurator and Photon's is a client-side editor over its own
 * {@code NumberFunction} — neither can be pointed at four floats living on a two-sided asset, which
 * is what a transition's blend mode is (see {@link BlendCurve} for why the shape is two handles).
 */
public class BlendCurveConfigurator extends Configurator {

    public final Plot plot;

    public BlendCurveConfigurator(String name, Supplier<BlendCurve> getter,
                                  Consumer<BlendCurve> setter) {
        super(name);
        plot = new Plot(getter, setter);
        addInlineChild(plot);
    }

    /** The square itself, public so a test can aim a drag at a handle rather than at a fraction. */
    public static class Plot extends UIElement {

        private static final float SIZE_X = 78f;
        private static final float SIZE_Y = 54f;
        /** Inset so a handle sitting on a corner is drawn whole rather than half outside. */
        private static final float PAD = 5f;
        private static final float HANDLE_RADIUS = 2.5f;
        private static final float GRAB_REACH = 5f;
        private static final int SEGMENTS = 24;

        private static final int FRAME_COLOR = 0xFF9A9A9A;
        private static final int GRID_COLOR = 0xFF3A3A3A;
        private static final int CURVE_COLOR = 0xFFFFB000;
        private static final int HANDLE_LINE_COLOR = 0xFF6A6A6A;
        private static final int HANDLE_COLOR = 0xFFDCDCDC;
        private static final int HANDLE_BORDER = 0xFF2A2A2A;

        private final Supplier<BlendCurve> getter;
        private final Consumer<BlendCurve> setter;
        private final SDFRectTexture dot = new SDFRectTexture();
        private final SDFRectTexture frame = new SDFRectTexture();

        public Plot(Supplier<BlendCurve> getter, Consumer<BlendCurve> setter) {
            this.getter = getter;
            this.setter = setter;
            layout(layout -> layout.width(SIZE_X).height(SIZE_Y));
            addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
            addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        }

        public BlendCurve curve() {
            BlendCurve curve = getter.get();
            return curve == null ? BlendCurve.LINEAR : curve;
        }

        /** Screen position of handle {@code index} (0 or 1) — what a drag gesture has to aim at. */
        public Vector2f handleScreen(int index) {
            BlendCurve curve = curve();
            return screenFor(curve.handleX(index), curve.handleY(index));
        }

        /**
         * Screen position of a point given in CURVE units — so a gesture can aim at "0.85, 0.02"
         * rather than at a fraction of the box.
         */
        public Vector2f screenFor(float x, float y) {
            return new Vector2f(plotX(x), plotY(y));
        }

        /** Moves a handle as if it had been dragged there, in curve units. */
        public void moveHandle(int index, float x, float y) {
            setter.accept(curve().withHandle(index, clamp01(x), clamp01(y)));
        }

        // ---- curve units <-> screen pixels

        private float plotLeft() {
            return getContentX() + PAD;
        }

        private float plotTop() {
            return getContentY() + PAD;
        }

        private float plotWidth() {
            return Math.max(1f, getContentWidth() - PAD * 2f);
        }

        private float plotHeight() {
            return Math.max(1f, getContentHeight() - PAD * 2f);
        }

        private float plotX(float value) {
            return plotLeft() + clamp01(value) * plotWidth();
        }

        /** +Y reads upward: a blend that arrives sooner draws higher, like every other chart. */
        private float plotY(float value) {
            return plotTop() + (1f - clamp01(value)) * plotHeight();
        }

        private float curveXAt(float screenX) {
            return (screenX - plotLeft()) / plotWidth();
        }

        private float curveYAt(float screenY) {
            return 1f - (screenY - plotTop()) / plotHeight();
        }

        // ---- interaction

        private void onMouseDown(UIEvent event) {
            if (event.button != 0) {
                return;
            }
            Integer handle = handleAt(event.x, event.y);
            if (handle == null) {
                return;   // not a grab: let the row's own menu/selection handling have the press
            }
            moveHandle(handle, curveXAt(event.x), curveYAt(event.y));
            startDrag(new HandleDrag(handle), null);
            event.stopPropagation();
        }

        private void onDragUpdate(UIEvent event) {
            Object dragging = event.dragHandler == null ? null : event.dragHandler.getDraggingObject();
            if (dragging instanceof HandleDrag drag) {
                moveHandle(drag.index(), curveXAt(event.x), curveYAt(event.y));
            }
        }

        private record HandleDrag(int index) {
        }

        @Nullable
        private Integer handleAt(float screenX, float screenY) {
            // second handle first: with both stacked, the one drawn on top is the one grabbed
            for (int index = 1; index >= 0; index--) {
                Vector2f at = handleScreen(index);
                float dx = at.x - screenX;
                float dy = at.y - screenY;
                if (dx * dx + dy * dy <= GRAB_REACH * GRAB_REACH) {
                    return index;
                }
            }
            return null;
        }

        // ---- drawing

        @Override
        public void drawBackgroundAdditional(GUIContext guiContext) {
            super.drawBackgroundAdditional(guiContext);
            GuiGraphics graphics = guiContext.graphics;
            BlendCurve curve = curve();
            drawGrid(graphics);
            drawFrame(graphics);
            drawHandleLines(graphics, curve);
            drawCurve(graphics, curve);
            for (int index = 0; index < 2; index++) {
                Vector2f at = handleScreen(index);
                circle(graphics, at.x, at.y, HANDLE_RADIUS, HANDLE_COLOR, HANDLE_BORDER, 1f);
            }
        }

        /** The diagonal: what linear would look like, so a drawn curve is read against something. */
        private void drawGrid(GuiGraphics graphics) {
            line(graphics, plotX(0f), plotY(0f), plotX(1f), plotY(1f), GRID_COLOR, 1f);
        }

        private void drawFrame(GuiGraphics graphics) {
            frame.setColor(0).setBorderColor(FRAME_COLOR).setStroke(1f).setRadius(0f);
            frame.draw(graphics, 0, 0, plotLeft(), plotTop(), plotWidth(), plotHeight(), 0);
        }

        private void drawHandleLines(GuiGraphics graphics, BlendCurve curve) {
            line(graphics, plotX(0f), plotY(0f), plotX(curve.x1()), plotY(curve.y1()),
                    HANDLE_LINE_COLOR, 1f);
            line(graphics, plotX(1f), plotY(1f), plotX(curve.x2()), plotY(curve.y2()),
                    HANDLE_LINE_COLOR, 1f);
        }

        /**
         * Sampled through {@link BlendCurve#apply} rather than as a parametric bezier, so what is
         * drawn is the function the blend actually reads — including the x solve and the clamp.
         */
        private void drawCurve(GuiGraphics graphics, BlendCurve curve) {
            List<Vector2f> points = new java.util.ArrayList<>(SEGMENTS + 1);
            for (int i = 0; i <= SEGMENTS; i++) {
                float x = (float) i / SEGMENTS;
                points.add(new Vector2f(plotX(x), plotY(curve.apply(x))));
            }
            DrawerHelper.drawLines(graphics, points, CURVE_COLOR, CURVE_COLOR, 1f);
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

        private static float clamp01(float value) {
            return value < 0f ? 0f : value > 1f ? 1f : value;
        }
    }
}

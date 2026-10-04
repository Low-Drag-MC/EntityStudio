package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A row that draws a blend's shape over its progress, and — when the shape is a
 * {@link BlendCurve} the author owns — lets the keys be dragged, added and deleted.
 *
 * <p>Two jobs, because they are the same picture. A built-in easing gets a <b>read-only</b> plot,
 * which is the only way to know what "Circular In Out" looks like without playing it; a Custom
 * blend gets the same plot with its keys as handles. Left to right is the blend's progress, bottom
 * to top is how much of the target is showing, and the grey diagonal is what linear looks like.
 *
 * <p>LDLib2 has no curve configurator, and Photon's is a client-side editor over its own
 * {@code NumberFunction} — neither can be pointed at a two-sided asset's packed curve, which is
 * what a transition's blend mode is (see {@link BlendCurve}).
 */
public class BlendCurveConfigurator extends Configurator {

    public final Plot plot;
    /** The Interpolation row, when {@link #withInterpolation} gave it one. */
    @Nullable
    public SelectorConfigurator<Interpolation> interpolation;

    /**
     * The plot goes <b>below</b> the label rather than beside it, and takes the row's whole width.
     *
     * <p>⚠️⚠️ Not a matter of taste. A configurator's line is
     * {@code [label][inline content][14x14 tip]} in a row, and the inline slot in a 150-wide panel
     * is narrower than a plot worth dragging in — so a fixed-width plot <b>overflowed its slot and
     * the help icon was laid out on top of it</b>. The top quarter of the box then belonged to the
     * icon: the hit test found the icon, keys up there could not be grabbed, and a gesture aimed
     * into them fell through to whatever was behind the panel. Nothing about it looked wrong.
     */
    public BlendCurveConfigurator(String name, Supplier<BlendCurve> getter,
                                  Consumer<BlendCurve> setter) {
        super(name);
        plot = new Plot(getter, setter);
        plot.layout(layout -> layout.widthPercent(100).height(Plot.SIZE_Y));
        addChild(plot);
    }

    /**
     * With the curve's {@link #interpolationRow Interpolation} above the plot — for a curve drawn under a blend's
     * Custom, where Linear, Step and Cubic are the author's to pick as they are on a transition's.
     */
    public BlendCurveConfigurator withInterpolation() {
        interpolation = interpolationRow(plot.getter, plot.setter);
        interpolation.layout(layout -> layout.widthPercent(100));
        addChildAt(interpolation, getChildren().indexOf(plot));
        return this;
    }

    /**
     * How a drawn curve reads between its keys, as a row — one for every place a blend's curve is drawn: a transition's,
     * a blend list's, a montage's blend in and out.
     *
     * <p>⚠️ Wide enough for the longest mode name (the selector sizes itself to its slot, and in a narrow pane that
     * clipped "LINEAR" to "L"), and the tip on the WIDGET rather than the row: a configurator's help icon is laid out
     * after the inline content, which in a pane this narrow lands on top of it.
     */
    public static SelectorConfigurator<Interpolation> interpolationRow(Supplier<BlendCurve> getter,
                                                                       Consumer<BlendCurve> setter) {
        var interp = new SelectorConfigurator<Interpolation>("es.transition.curve_interp",
                () -> getter.get().interp(),
                mode -> setter.accept(getter.get().withInterp(mode)),
                Interpolation.LINEAR, false, List.of(Interpolation.values()), EnumAccessor::getEnumDisplayKey);
        interp.selector.layout(layout -> layout.minWidth(54))
                .style(style -> style.tooltips(Component.translatable("es.transition.curve_interp.tips")));
        return interp;
    }

    /** The shape of a blend, as a function of its 0..1 progress. */
    public interface Sampler {
        float valueAt(float alpha);
    }

    /**
     * <b>A blend's shape as one row</b> — Unreal's Blend Mode / Blend Type / Blend Option, wherever a blend is set: a
     * transition, a blend list, a montage's blend in and out, a Bool alpha's Blend Settings. One dropdown, each entry
     * and the closed row drawn as a {@link Swatch}; under it the rows only {@code Custom} reads — the drawn curve and
     * its Interpolation — and nothing under a built-in shape, where a curve editor would be a control that edits
     * something nothing reads.
     *
     * @param labelKey  the lang key of an option's name in this row
     * @param drawn     the curve as it is now — what Custom's swatch draws; null draws it straight
     * @param customRow the rows under {@code Custom}, made each time it is picked, ids and tips the caller's; null
     *                  for a blend with no curve to draw
     */
    public static ConfiguratorSelectorConfigurator<AlphaBlendOption> optionSelector(
            String name, Supplier<AlphaBlendOption> getter, Consumer<AlphaBlendOption> setter,
            AlphaBlendOption defaultValue, boolean forceUpdate, Function<AlphaBlendOption, String> labelKey,
            Supplier<BlendCurve> drawn, @Nullable Supplier<? extends Configurator> customRow) {
        var selector = new ConfiguratorSelectorConfigurator<AlphaBlendOption>(name, getter, setter, defaultValue,
                forceUpdate, List.of(AlphaBlendOption.values()), labelKey,
                (option, container) -> {
                    if (option == AlphaBlendOption.CUSTOM && customRow != null) {
                        container.addConfigurator(customRow.get());
                    }
                });
        // ⚠️ One provider does both: the dropdown's entries AND the row's own display are built from it, so the closed
        // row shows the shape it is set to without a second widget
        selector.selector.setCandidateUIProvider(option -> new Swatch(shapeOf(option, drawn),
                Component.translatable(option == null ? "---" : labelKey.apply(option))));
        return selector;
    }

    /** What a swatch draws for an option: its easing, or for Custom the curve as it is now — read once a drawing. */
    private static Supplier<Sampler> shapeOf(@Nullable AlphaBlendOption option, Supplier<BlendCurve> drawn) {
        if (option == null) {
            Sampler straight = alpha -> alpha;
            return () -> straight;
        }
        if (option != AlphaBlendOption.CUSTOM) {
            Sampler easing = option::apply;
            return () -> easing;
        }
        return () -> {
            BlendCurve curve = drawn.get();
            return alpha -> option.apply(alpha, curve);
        };
    }

    /**
     * A thumbnail of a shape with its name beside it, as tall as its slot allows up to ten pixels: a square box as high
     * as the row, and the name in what is left, clipped and rolled on hover when the panel is too narrow for it.
     *
     * <p>⚠️⚠️ Sized by its slot, not by itself. The first version drew a 22×12 box and a name at a fixed scale into a
     * 70×14 element — taller than the 10 a selector's display has, so the shape stuck out of the box, and wider than a
     * narrow Inspector, so the row overflowed on the right. Reported by the user, 2026-10-04.
     *
     * <p>⚠️ <b>The name is this element, the box drawn in its left padding</b> — not a box and a text element side by
     * side, as LDLib2's {@code UIElementProvider.iconText} lays them out. A selector puts its overlay button inside the
     * element its provider returns, and a text element rolls on hover only when it or a child is hovered: beside the
     * text, the button took every hover and a clipped name in the open list never rolled.
     */
    public static class Swatch extends TextElement {

        private static final int SEGMENTS = 12;
        private static final float HEIGHT = 10f;
        private static final float GAP = 2f;

        private final Supplier<Sampler> sampler;
        private final SDFRectTexture frame = new SDFRectTexture();

        public Swatch(Supplier<Sampler> sampler, Component label) {
            this.sampler = sampler;
            textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
            setText(label);
            layout(layout -> {
                // ⚠️ at most its slot: a configurator row's selector shows 8 pixels, not 10 (measured, es_abp_pin), and
                // a dropdown entry, whose height is its content's, takes the 10
                layout.height(HEIGHT);
                layout.maxHeightPercent(100);
                layout.paddingLeft(HEIGHT + GAP);
            });
            setOverflowVisible(false);
        }

        /** The height the shape is drawn at, {@code alpha} of the way along — public so a test can read the drawing. */
        public float valueAt(float alpha) {
            Sampler shape = sampler.get();
            return shape == null ? alpha : shape.valueAt(alpha);
        }

        /**
         * ⚠️ With the background, not with the text: a hidden overflow scissors the contents to the content box, and
         * the box sits in the padding beside it — drawn there, it was cut away whole.
         */
        @Override
        public void drawBackgroundTexture(GUIContext guiContext) {
            super.drawBackgroundTexture(guiContext);
            float side = getContentHeight();
            drawShape(guiContext.graphics, getContentX() - HEIGHT - GAP, getContentY(), side, side);
        }

        private void drawShape(GuiGraphics graphics, float x, float y, float width, float height) {
            frame.setColor(0).setBorderColor(Plot.FRAME_COLOR).setStroke(1f).setRadius(0f);
            frame.draw(graphics, 0, 0, x, y, width, height, 0);
            // inside the frame's stroke, so a shape that ends at 0 or 1 lies on it rather than past it
            float left = x + 1f;
            float top = y + 1f;
            float w = width - 2f;
            float h = height - 2f;
            Sampler shape = sampler.get();
            List<Vector2f> points = new ArrayList<>(SEGMENTS + 1);
            for (int i = 0; i <= SEGMENTS; i++) {
                float alpha = (float) i / SEGMENTS;
                float value = shape == null ? alpha : shape.valueAt(alpha);
                value = value < 0f ? 0f : value > 1f ? 1f : value;
                points.add(new Vector2f(left + alpha * w, top + (1f - value) * h));
            }
            DrawerHelper.drawLines(graphics, points, Plot.PREVIEW_COLOR, Plot.PREVIEW_COLOR, 1f);
        }
    }

    /** The box itself, public so a test can aim a drag at a key rather than at a fraction. */
    public static class Plot extends UIElement {

        static final float SIZE_Y = 54f;
        /** Inset so a key sitting on a corner is drawn whole rather than half outside. */
        private static final float PAD = 5f;
        private static final float KEY_RADIUS = 2.5f;
        private static final float GRAB_REACH = 5f;
        private static final int SEGMENTS = 32;

        static final int FRAME_COLOR = 0xFF9A9A9A;
        private static final int GRID_COLOR = 0xFF3A3A3A;
        private static final int CURVE_COLOR = 0xFFFFB000;
        static final int PREVIEW_COLOR = 0xFF8AC8FF;
        private static final int KEY_COLOR = 0xFFDCDCDC;
        private static final int KEY_BORDER = 0xFF2A2A2A;

        private final Supplier<BlendCurve> getter;
        private final Consumer<BlendCurve> setter;
        private final SDFRectTexture dot = new SDFRectTexture();
        private final SDFRectTexture frame = new SDFRectTexture();

        public Plot(Supplier<BlendCurve> getter, Consumer<BlendCurve> setter) {
            this.getter = getter;
            this.setter = setter;
            layout(layout -> layout.height(SIZE_Y));
            addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
            addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
            addEventListener(UIEvents.DOUBLE_CLICK, this::onDoubleClick);
        }

        public BlendCurve curve() {
            BlendCurve curve = getter.get();
            return curve == null ? BlendCurve.LINEAR : curve;
        }

        /** Screen position of key {@code index} — what a drag gesture has to aim at. */
        public Vector2f keyScreen(int index) {
            BlendCurve curve = curve();
            return screenFor(curve.keyTime(index), curve.keyValue(index));
        }

        /**
         * Screen position of a point given in CURVE units — so a gesture can aim at "0.85, 0.2"
         * rather than at a fraction of the box.
         */
        public Vector2f screenFor(float x, float y) {
            return new Vector2f(plotX(x), plotY(y));
        }

        /**
         * Moves a key as if it had been dragged there, in curve units.
         *
         * <p>⚠️⚠️ <b>The first and last key keep their x.</b> {@link BlendCurve#apply} maps the
         * alpha onto the key span, so moving an end key sideways cannot change the blend at all —
         * but it does move the dot, and then the dots no longer sit on the drawn curve: the plot
         * draws {@code (alpha, apply(alpha))} across the whole box while a key is drawn at its own
         * x. Pinning the ends is what keeps the picture and the playback the same thing; the
         * alternative is a control that only lies.
         */
        public void moveKey(int index, float x, float y) {
            BlendCurve curve = curve();
            boolean end = index == 0 || index == curve.keyCount() - 1;
            write(curve.withKeyMoved(index, end ? curve.keyTime(index) : clamp01(x), clamp01(y)));
        }

        private void write(BlendCurve curve) {
            setter.accept(curve);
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
            // ⚠️ a read-only panel (the debugger's Details) shows the curve and takes no edit of it — as
            // LDLib2's own value widgets refuse inside an inactive element
            if (!isActiveInHierarchy()) {
                return;
            }
            Integer key = keyAt(event.x, event.y);
            if (event.button == 1) {
                // right-click a key deletes it; the curve refuses below two, so there is always one
                if (key != null) {
                    write(curve().withKeyRemoved(key));
                    event.stopPropagation();
                }
                return;
            }
            if (event.button != 0 || key == null) {
                return;   // not a grab: leave the press to the row
            }
            // ⚠️ The press only takes hold of the key; the first DRAG_SOURCE_UPDATE moves it.
            // Moving it here made a plain click within the grab radius snap the key to the cursor —
            // up to a twentieth of the curve away — and write an edit nobody asked for.
            startDrag(new KeyDrag(key), null);
            event.stopPropagation();
        }

        /**
         * Double-click adds a key where it landed — Photon's and Unity's gesture. Plain click would
         * mean an author who missed a key by two pixels gets a new one instead of moving it.
         */
        private void onDoubleClick(UIEvent event) {
            if (!isActiveInHierarchy() || event.button != 0 || keyAt(event.x, event.y) != null) {
                return;
            }
            write(curve().withKeyAdded(clamp01(curveXAt(event.x)), clamp01(curveYAt(event.y))));
            event.stopPropagation();
        }

        private void onDragUpdate(UIEvent event) {
            Object dragging = event.dragHandler == null ? null : event.dragHandler.getDraggingObject();
            if (isActiveInHierarchy() && dragging instanceof KeyDrag drag && drag.index() < curve().keyCount()) {
                moveKey(drag.index(), curveXAt(event.x), curveYAt(event.y));
            }
        }

        private record KeyDrag(int index) {
        }

        @Nullable
        private Integer keyAt(float screenX, float screenY) {
            // last first: with two keys stacked, the one drawn on top is the one grabbed
            for (int index = curve().keyCount() - 1; index >= 0; index--) {
                Vector2f at = keyScreen(index);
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
            drawGrid(graphics);
            drawFrame(graphics);
            drawShape(graphics);
            BlendCurve curve = curve();
            for (int index = 0; index < curve.keyCount(); index++) {
                Vector2f at = keyScreen(index);
                circle(graphics, at.x, at.y, KEY_RADIUS, KEY_COLOR, KEY_BORDER, 1f);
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

        /**
         * Sampled through {@link BlendCurve#apply} — what will actually be read at run time, so
         * what is drawn is the blend rather than a second idea of it.
         */
        private void drawShape(GuiGraphics graphics) {
            BlendCurve curve = curve();
            List<Vector2f> points = new ArrayList<>(SEGMENTS + 1);
            for (int i = 0; i <= SEGMENTS; i++) {
                float alpha = (float) i / SEGMENTS;
                points.add(new Vector2f(plotX(alpha), plotY(curve.apply(alpha))));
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

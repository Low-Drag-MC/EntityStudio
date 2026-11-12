package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveDrawing;
import com.lowdragmc.entitystudio.gui.editor.curve.HeldCurve;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A blend's shape as one row</b> — Unreal's Blend Mode / Blend Type / Blend Option, wherever a blend is set: a transition,
 * a blend list, a montage's blend in and out, a Bool alpha's Blend Settings, a motion warp's easing. One dropdown, each entry
 * and the closed row drawn as its shape ({@link Swatch}) — the only way to know what "Circular In Out" looks like without
 * playing it; under it, only for {@code Custom}, the blend's curve row (doc 53: the curve held there, edited in place), and
 * nothing under a built-in shape, where a curve editor would edit something nothing reads.
 *
 * <p>A curve of no keys plays linear ({@link AlphaBlendOption#apply(float, RichCurve)}), so it is shown and edited as the
 * Linear preset — what the row shows is what plays — and kept as no keys until it is drawn: picking Custom writes the mode
 * alone, one undo step, and leaves nothing behind under another mode.
 */
public final class BlendOptionSelector {

    private static final int FRAME_COLOR = 0xFF9A9A9A;
    private static final int PREVIEW_COLOR = 0xFF8AC8FF;

    private BlendOptionSelector() {}

    /**
     * @param labelKey  the lang key of an option's name in this row
     * @param curve     the blend's curve — what Custom's swatch draws and the row under Custom edits; null for a blend
     *                  with no curve, whose Custom runs straight and draws so
     * @param customRow the rows under {@code Custom}, made each time it is picked, ids and tips the caller's; null for a
     *                  blend with no curve
     */
    public static ConfiguratorSelectorConfigurator<AlphaBlendOption> create(
            String name,
            Supplier<AlphaBlendOption> getter,
            Consumer<AlphaBlendOption> setter,
            AlphaBlendOption defaultValue,
            boolean forceUpdate,
            Function<AlphaBlendOption, String> labelKey,
            @Nullable HeldCurve curve,
            @Nullable Supplier<? extends Configurator> customRow) {
        if (curve != null) {
            curve.showEmptyAs(CurvePresets::linear);
        }
        var selector = new ConfiguratorSelectorConfigurator<AlphaBlendOption>(
                name,
                getter,
                setter,
                defaultValue,
                forceUpdate,
                List.of(AlphaBlendOption.values()),
                labelKey,
                (option, container) -> {
                    if (option == AlphaBlendOption.CUSTOM && customRow != null) {
                        container.addConfigurator(customRow.get());
                    }
                });
        // ⚠️ One provider does both: the dropdown's entries AND the row's own display are built from it, so the closed
        // row shows the shape it is set to without a second widget
        selector.selector.setCandidateUIProvider(option -> new Swatch(
                shapeOf(option, curve), Component.translatable(option == null ? "---" : labelKey.apply(option))));
        return selector;
    }

    /** The shape of a blend, as a function of its 0..1 progress. */
    public interface Sampler {
        float valueAt(float alpha);
    }

    /** What a swatch draws for an option: its easing, or for Custom the curve as it is now — read once a drawing. */
    private static Supplier<Sampler> shapeOf(@Nullable AlphaBlendOption option, @Nullable HeldCurve curve) {
        if (option == null) {
            Sampler straight = alpha -> alpha;
            return () -> straight;
        }
        if (option != AlphaBlendOption.CUSTOM || curve == null) {
            Sampler easing = option::apply;
            return () -> easing;
        }
        return () -> {
            RichCurve drawn = curve.get();
            return alpha -> option.apply(alpha, drawn);
        };
    }

    /**
     * A thumbnail of a shape with its name beside it, as tall as its slot allows up to ten pixels: a square box as high as
     * the row, and the name in what is left, clipped and rolled on hover when the panel is too narrow for it.
     *
     * <p>⚠️⚠️ Sized by its slot, not by itself. The first version drew a 22×12 box and a name at a fixed scale into a 70×14
     * element — taller than the 10 a selector's display has, so the shape stuck out of the box, and wider than a narrow
     * Inspector, so the row overflowed on the right. Reported by the user, 2026-10-04.
     *
     * <p>⚠️ <b>The name is this element, the box drawn in its left padding</b> — not a box and a text element side by side,
     * as LDLib2's {@code UIElementProvider.iconText} lays them out. A selector puts its overlay button inside the element its
     * provider returns, and a text element rolls on hover only when it or a child is hovered: beside the text, the button
     * took every hover and a clipped name in the open list never rolled.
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
                // a
                // dropdown entry, whose height is its content's, takes the 10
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
         * ⚠️ With the background, not with the text: a hidden overflow scissors the contents to the content box, and the
         * box sits in the padding beside it — drawn there, it was cut away whole.
         */
        @Override
        public void drawBackgroundTexture(GUIContext guiContext) {
            super.drawBackgroundTexture(guiContext);
            float side = getContentHeight();
            drawShape(guiContext.graphics, getContentX() - HEIGHT - GAP, getContentY(), side, side);
        }

        private void drawShape(GuiGraphics graphics, float x, float y, float width, float height) {
            frame.setColor(0).setBorderColor(FRAME_COLOR).setStroke(1f).setRadius(0f);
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
            CurveDrawing.polyline(graphics, CurveDrawing.pixel(graphics), points, PREVIEW_COLOR, 1f);
        }
    }
}

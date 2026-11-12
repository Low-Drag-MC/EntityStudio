package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A curve's shape, small</b> (doc 53): the curve across its keys' time, its lowest value at the bottom and its highest at the
 * top, as one line — Photon's curve preview ({@code CurveTexture}). What a menu of presets and library curves shows beside each
 * name, and what a curve's cell in the Resources panel shows. Follows the curve as it is now.
 *
 * <p>Sampled again only when the curve changes (another object, or its hash) or the width asks for another sample count: a
 * Resources panel full of curves would otherwise spend milliseconds a frame on {@link RichCurve#valueRange()} and evals.
 */
public final class CurveThumbnail implements IGuiTexture {

    private static final int SEGMENTS = 24;
    private static final int MAX_SEGMENTS = 128;
    private static final int LINE_COLOR = 0xFFDDDDDD;

    private final Supplier<@Nullable RichCurve> curve;

    @Nullable
    private RichCurve sampledCurve;

    private int sampledHash;
    /** Per sample, evenly across the keys' time: 0 at the lowest value, 1 at the highest. */
    private float[] heights = new float[0];

    private final List<Vector2f> points = new ArrayList<>();

    public CurveThumbnail(Supplier<@Nullable RichCurve> curve) {
        this.curve = curve;
    }

    @Override
    public void draw(
            GuiGraphics graphics,
            float mouseX,
            float mouseY,
            float x,
            float y,
            float width,
            float height,
            float partialTicks) {
        RichCurve shown = curve.get();
        if (shown == null || width < 3 || height < 3) {
            return;
        }
        float left = x + 1;
        float top = y + 1;
        float w = width - 2;
        float h = height - 2;
        int samples = shown.isEmpty() ? 2 : Math.max(SEGMENTS, Math.min((int) w, MAX_SEGMENTS)) + 1;
        int hash = shown.hashCode();
        if (shown != sampledCurve || hash != sampledHash || heights.length != samples) {
            sample(shown, samples);
            sampledCurve = shown;
            sampledHash = hash;
        }
        for (int i = 0; i < samples; i++) {
            points.get(i).set(left + w * i / (samples - 1), top + h * (1 - heights[i]));
        }
        CurveDrawing.polyline(graphics, CurveDrawing.pixel(graphics), points, LINE_COLOR, 1f);
    }

    private void sample(RichCurve shown, int samples) {
        if (heights.length != samples) {
            heights = new float[samples];
            points.clear();
            for (int i = 0; i < samples; i++) {
                points.add(new Vector2f());
            }
        }
        if (shown.isEmpty()) {
            heights[0] = heights[1] = 0.5f;
            return;
        }
        float from = shown.firstKey().time;
        float to = shown.lastKey().time;
        if (to - from < 1e-6f) {
            from -= 0.5f;
            to += 0.5f;
        }
        RichCurve.Range values = shown.valueRange();
        float low = values.min();
        float high = values.max();
        if (high - low < 1e-6f) {
            low -= 0.5f;
            high += 0.5f;
        }
        for (int i = 0; i < samples; i++) {
            float t = from + (to - from) * i / (samples - 1);
            heights[i] = (shown.eval(t) - low) / (high - low);
        }
    }
}

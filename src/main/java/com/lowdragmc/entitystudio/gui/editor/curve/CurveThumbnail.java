package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * <b>A curve's shape, small</b> (doc 53): the curve across its keys' time, its lowest value at the bottom and its highest at the
 * top, as one line — Photon's curve preview ({@code CurveTexture}). What a menu of presets and library curves shows beside each
 * name. Drawn from the curve as it is now, each frame.
 */
public final class CurveThumbnail implements IGuiTexture {

    private static final int SEGMENTS = 24;
    private static final int LINE_COLOR = 0xFFDDDDDD;

    private final Supplier<@Nullable RichCurve> curve;

    public CurveThumbnail(Supplier<@Nullable RichCurve> curve) {
        this.curve = curve;
    }

    @Override
    public void draw(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float width, float height,
                     float partialTicks) {
        RichCurve shown = curve.get();
        if (shown == null || width < 3 || height < 3) {
            return;
        }
        float left = x + 1;
        float top = y + 1;
        float w = width - 2;
        float h = height - 2;
        List<Vector2f> points = new ArrayList<>(SEGMENTS + 1);
        if (shown.isEmpty()) {
            points.add(new Vector2f(left, top + h / 2));
            points.add(new Vector2f(left + w, top + h / 2));
        } else {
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
            for (int i = 0; i <= SEGMENTS; i++) {
                float t = from + (to - from) * i / SEGMENTS;
                float fraction = (shown.eval(t) - low) / (high - low);
                points.add(new Vector2f(left + w * i / SEGMENTS, top + h * (1 - fraction)));
            }
        }
        DrawerHelper.drawLines(graphics, points, LINE_COLOR, LINE_COLOR, 1f);
    }
}

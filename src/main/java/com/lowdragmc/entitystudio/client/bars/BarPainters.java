package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.runtime.combat.BarLooks;
import com.lowdragmc.entitystudio.runtime.combat.BarTrack;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.lowdraglib2.gui.texture.VanillaSpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * How each look of {@link BarLooks} is drawn inside a {@link StatBarElement}'s box, by its id: the built-in ones, and
 * what a mod registers. An id with no painter here is drawn as {@link BarLooks#BAR}.
 *
 * <p>Everything goes into the interface's buffers, none of it drawn at once, so LDLib2 draws a frame's bars together:
 * rectangles, LDLib2's sprite texture for icons, Minecraft's font for the digits.
 */
@OnlyIn(Dist.CLIENT)
public final class BarPainters {

    /** Where a look is drawn, in GUI pixels, and how: visible {@code 0..1}, filling from the right, the value written. */
    public record Box(int x, int y, int width, int height, float alpha, boolean mirrored, boolean numbers) {}

    @FunctionalInterface
    public interface Painter {
        void paint(GUIContext context, Font font, BarTrack bar, Box box);
    }

    /** What the extra on top of a value is drawn in: absorption, saturation. */
    static final int EXTRA_COLOR = 0xF0D060;

    /** Minecraft draws a text colour that is nearly clear as opaque: fainter text is not drawn. */
    private static final float MIN_TEXT_ALPHA = 0.05f;

    private static final int ICON = 9;
    /** Ten icons overlapping by a pixel, as vanilla's hearts. */
    private static final int ICON_STEP = 8;

    private static final int ICON_ROW = 9 * ICON_STEP + ICON;

    private static final Map<String, Painter> PAINTERS = new ConcurrentHashMap<>();
    /** One texture a sprite, tinted for each draw: the render thread's alone. */
    private static final Map<ResourceLocation, VanillaSpriteTexture> SPRITES = new HashMap<>();

    static {
        // the built-in looks are named in BarLooks already
        PAINTERS.put(BarLooks.BAR, BarPainters::bar);
        PAINTERS.put(BarLooks.CELLS, BarPainters::cells);
        PAINTERS.put(BarLooks.ICONS, BarPainters::icons);
        PAINTERS.put(BarLooks.LONG, BarPainters::longBar);
        PAINTERS.put(BarLooks.LINE, BarPainters::line);
        PAINTERS.put(BarLooks.ORB, BarPainters::orb);
        PAINTERS.put(BarLooks.ARC, BarPainters::arc);
        PAINTERS.put(BarLooks.SEGMENTED, BarPainters::segmented);
        PAINTERS.put(BarLooks.POSTURE, BarPainters::posture);
        PAINTERS.put(BarLooks.NUMBER, BarPainters::number);
    }

    private BarPainters() {}

    /** Draws the look {@code id}, and names it for the editor. */
    public static void register(String id, Painter painter) {
        PAINTERS.put(id, painter);
        BarLooks.register(id);
    }

    /**
     * In whole pixels, each edge rounded down: a box half a pixel over, at the middle of a screen an odd number of
     * pixels wide, lands where vanilla's hearts do ({@code guiWidth() / 2 - 91}).
     */
    static void paint(StatBarElement element, GUIContext context, BarTrack track) {
        int x = (int) Math.floor(element.getContentX());
        int y = (int) Math.floor(element.getContentY());
        Box box = new Box(
                x,
                y,
                (int) Math.floor(element.getContentX() + element.getContentWidth()) - x,
                (int) Math.floor(element.getContentY() + element.getContentHeight()) - y,
                element.fade(),
                element.isMirrored(),
                element.showsNumbers());
        if (box.width() <= 0 || box.height() <= 0 || box.alpha() <= 0f) {
            return;
        }
        Painter painter = PAINTERS.get(element.look());
        (painter != null ? painter : PAINTERS.get(BarLooks.BAR)).paint(context, context.mc.font, track, box);
    }

    private static void bar(GUIContext context, Font font, BarTrack bar, Box box) {
        int x = box.x() + 1;
        int y = box.y() + 1;
        int length = box.width() - 2;
        int tall = box.height() - 2;
        if (length <= 0 || tall <= 0) {
            return;
        }
        framed(context.graphics, x, y, length, tall, bar, box.alpha(), box.mirrored());
        if (box.numbers() && tall >= BarText.HEIGHT && box.alpha() >= MIN_TEXT_ALPHA) {
            String text = BarText.fraction(bar);
            BarText.draw(
                    context.graphics,
                    font,
                    text,
                    x + (length - BarText.width(font, text)) / 2,
                    y + (tall - BarText.HEIGHT) / 2,
                    argb(box.alpha(), 0xFFFFFF));
        }
    }

    private static void cells(GUIContext context, Font font, BarTrack bar, Box box) {
        GuiGraphics graphics = context.graphics;
        int cell = (box.width() - 1) / 10 - 1;
        int tall = box.height() - 2;
        if (cell <= 0 || tall <= 0) {
            return;
        }
        float alpha = box.alpha();
        boolean mirrored = box.mirrored();
        int x0 = box.x();
        int y = box.y() + 1;
        rect(graphics, x0, y - 1, x0 + 10 * (cell + 1) + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        int color = bar.bar().color();
        for (int i = 0; i < 10; i++) {
            int x = x0 + 1 + (mirrored ? 9 - i : i) * (cell + 1);
            int fill = Math.round(cell * clamp01(bar.fill() * 10f - i));
            int trail = Math.round(cell * clamp01(bar.trail() * 10f - i));
            rect(graphics, x, y, x + cell, y + tall, argb(0.6f * alpha, 0x2A2A2A));
            span(graphics, x, y, cell, tall, fill, trail, argb(alpha, trailColor(color)), mirrored);
            span(graphics, x, y, cell, tall, 0, fill, argb(alpha, color), mirrored);
            span(graphics, x, y, cell, 1, 0, fill, argb(alpha, mix(color, 0xFFFFFF, 0.4f)), mirrored);
        }
        extra(graphics, x0 + 1, y, 10 * (cell + 1) - 1, bar, alpha, mirrored);
    }

    private static void icons(GUIContext context, Font font, BarTrack bar, Box box) {
        StatBar.Icons icons = bar.bar().icons();
        if (icons == null) {
            cells(context, font, bar, box);
            return;
        }
        int x0 = box.x() + (box.width() - ICON_ROW) / 2;
        int top = box.y() + (box.height() - ICON) / 2;
        for (int i = 0; i < 10; i++) {
            int x = box.mirrored() ? x0 + ICON_ROW - ICON - i * ICON_STEP : x0 + i * ICON_STEP;
            sprite(context, icons.container(), x, top, box.alpha());
            float left = bar.fill() * 10f - i;
            if (left >= 1f - 1e-3f) {
                sprite(context, icons.full(), x, top, box.alpha());
            } else if (left >= 0.5f - 1e-3f) {
                sprite(context, icons.half(), x, top, box.alpha());
            }
        }
        extra(context.graphics, x0, top - 1, ICON_ROW, bar, box.alpha(), box.mirrored());
    }

    private static void sprite(GUIContext context, ResourceLocation sprite, int x, int y, float alpha) {
        VanillaSpriteTexture texture = SPRITES.computeIfAbsent(sprite, VanillaSpriteTexture::of);
        texture.setColor(argb(alpha, 0xFFFFFF));
        texture.draw(context, x, y, ICON, ICON);
    }

    private static void longBar(GUIContext context, Font font, BarTrack bar, Box box) {
        int tall = box.height() - 2;
        if (tall <= 0) {
            return;
        }
        boolean mirrored = box.mirrored();
        // the number past the end of the bar, inside the box
        int room = box.width() - 2 - (box.numbers() ? BarText.width(font, BarText.number(bar.max())) + 3 : 0);
        // as long as the ceiling is large: a body that grows sees its bar grow
        int length = Math.max(24, Math.min(room, Math.round(bar.max() * 4f)));
        int x = mirrored ? box.x() + box.width() - 1 - length : box.x() + 1;
        int y = box.y() + 1;
        framed(context.graphics, x, y, length, tall, bar, box.alpha(), mirrored);
        if (box.numbers() && box.alpha() >= MIN_TEXT_ALPHA) {
            String text = BarText.number(bar.value());
            int width = BarText.width(font, text);
            BarText.draw(
                    context.graphics,
                    font,
                    text,
                    mirrored ? x - 3 - width : x + length + 3,
                    y + (tall - BarText.HEIGHT) / 2,
                    argb(box.alpha(), 0xFFFFFF));
        }
    }

    private static void line(GUIContext context, Font font, BarTrack bar, Box box) {
        bare(context.graphics, box.x(), box.y(), box.width(), box.height(), bar, box.alpha(), box.mirrored());
    }

    private static void orb(GUIContext context, Font font, BarTrack bar, Box box) {
        // the ring a pixel outside the flask
        int radius = Math.min(box.width(), box.height()) / 2 - 1;
        if (radius <= 0) {
            return;
        }
        int cx = box.x() + box.width() / 2;
        int cy = box.y() + box.height() / 2;
        orb(context.graphics, cx, cy, radius, bar, box.alpha());
        if (box.numbers() && box.alpha() >= MIN_TEXT_ALPHA) {
            String text = BarText.number(bar.value());
            BarText.draw(
                    context.graphics,
                    font,
                    text,
                    cx - BarText.width(font, text) / 2,
                    cy - 2,
                    argb(box.alpha(), 0xFFFFFF));
        }
    }

    private static void orb(GuiGraphics graphics, int cx, int cy, int radius, BarTrack bar, float alpha) {
        int fillTop = cy + radius - Math.round(2 * radius * bar.fill());
        int trailTop = cy + radius - Math.round(2 * radius * bar.trail());
        int color = bar.bar().color();
        // the ring golden while there is an extra on top: an orb has no edge of its fill to draw it along
        int ring = bar.extra() > 0f ? argb(alpha, EXTRA_COLOR) : argb(0.88f * alpha, 0x000000);
        for (int y = cy - radius - 1; y < cy + radius + 1; y++) {
            double dy = y + 0.5 - cy;
            int outer = halfWidth(radius + 1, dy);
            if (outer < 0) {
                continue;
            }
            rect(graphics, cx - outer, y, cx + outer, y + 1, ring);
            int half = halfWidth(radius, dy);
            if (half <= 0) {
                continue;
            }
            int shade;
            if (y == fillTop && fillTop < cy + radius) {
                // the surface, lighter, so it reads as liquid rather than a cut disc
                shade = argb(alpha, mix(color, 0xFFFFFF, 0.35f));
            } else if (y >= fillTop) {
                shade = argb(alpha, color);
            } else if (y >= trailTop) {
                shade = argb(alpha, trailColor(color));
            } else {
                shade = argb(0.75f * alpha, 0x202020);
            }
            rect(graphics, cx - half, y, cx + half, y + 1, shade);
        }
    }

    private static int halfWidth(double radius, double dy) {
        double squared = radius * radius - dy * dy;
        return squared <= 0 ? -1 : (int) Math.round(Math.sqrt(squared));
    }

    /**
     * 140 degrees of a ring from below up, its centre the middle of the box's right edge — of its left edge when
     * mirrored, the arc then on the right of it — and the box's width its radius.
     */
    private static void arc(GUIContext context, Font font, BarTrack bar, Box box) {
        GuiGraphics graphics = context.graphics;
        int outer = box.width();
        int thick = Math.max(1, Math.round(outer / 6f));
        int inner = outer - thick;
        boolean left = !box.mirrored();
        int cx = left ? box.x() + box.width() : box.x();
        int cy = box.y() + box.height() / 2;
        int color = bar.bar().color();
        int filled = argb(box.alpha(), color);
        int trailed = argb(box.alpha(), trailColor(color));
        int empty = argb(0.5f * box.alpha(), 0x1E1E1E);
        int from = left ? cx - outer : cx;
        int to = left ? cx : cx + outer;
        for (int y = cy - outer; y < cy + outer; y++) {
            // a run of pixels of one shade is one rectangle
            int runStart = from;
            int runShade = 0;
            for (int x = from; x <= to; x++) {
                int shade = x < to
                        ? arcShade(x + 0.5 - cx, y + 0.5 - cy, inner, outer, left, bar, filled, trailed, empty)
                        : 0;
                if (shade != runShade) {
                    if (runShade != 0) {
                        rect(graphics, runStart, y, x, y + 1, runShade);
                    }
                    runStart = x;
                    runShade = shade;
                }
            }
        }
    }

    /** The colour of the arc at {@code dx, dy} from its centre, 0 off it. */
    private static int arcShade(
            double dx,
            double dy,
            int inner,
            int outer,
            boolean left,
            BarTrack bar,
            int filled,
            int trailed,
            int empty) {
        double distance = Math.sqrt(dx * dx + dy * dy);
        if (distance < inner || distance >= outer) {
            return 0;
        }
        double angle = Math.toDegrees(Math.atan2(dx, -dy));
        if (angle < 0) {
            angle += 360;
        }
        double along = (left ? angle - 200 : 160 - angle) / 140.0;
        if (along < 0 || along > 1) {
            return 0;
        }
        return along <= bar.fill() ? filled : along <= bar.trail() ? trailed : empty;
    }

    /** The digits and a pixel under them. */
    private static final int SEGMENTED_TEXT = BarText.HEIGHT + 1;

    /** With the numbers on and room for them, the value in the top 6 pixels, the bar under it. */
    private static void segmented(GUIContext context, Font font, BarTrack bar, Box box) {
        boolean text = box.numbers() && box.height() >= SEGMENTED_TEXT + 3;
        int barTop = text ? box.y() + SEGMENTED_TEXT : box.y();
        int x = box.x() + 1;
        int y = barTop + 1;
        int length = box.width() - 2;
        int tall = box.y() + box.height() - 1 - y;
        if (length <= 0 || tall <= 0) {
            return;
        }
        framed(context.graphics, x, y, length, tall, bar, box.alpha(), false);
        notches(context.graphics, x, y, length, tall, bar, box.alpha());
        if (text && box.alpha() >= MIN_TEXT_ALPHA) {
            String fraction = BarText.fraction(bar);
            BarText.draw(
                    context.graphics,
                    font,
                    fraction,
                    box.x() + (box.width() - BarText.width(font, fraction)) / 2,
                    box.y(),
                    argb(box.alpha(), 0xFFFFFF));
        }
    }

    private static void posture(GUIContext context, Font font, BarTrack bar, Box box) {
        GuiGraphics graphics = context.graphics;
        int x = box.x() + 1;
        int y = box.y() + 1;
        int length = box.width() - 2;
        int tall = box.height() - 2;
        if (length <= 0 || tall <= 0) {
            return;
        }
        float alpha = box.alpha();
        rect(graphics, x - 1, y - 1, x + length + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        rect(graphics, x, y, x + length, y + tall, argb(0.6f * alpha, 0x2A2A2A));
        int gone = Math.round(length * (1f - bar.fill()));
        if (gone > 0) {
            int color = bar.bar().color();
            int from = x + (length - gone) / 2;
            rect(graphics, from, y, from + gone, y + tall, argb(alpha, color));
            rect(graphics, from, y, from + gone, y + 1, argb(alpha, mix(color, 0xFFFFFF, 0.4f)));
        }
    }

    private static void number(GUIContext context, Font font, BarTrack bar, Box box) {
        if (box.alpha() < MIN_TEXT_ALPHA) {
            return;
        }
        String text = BarText.fraction(bar);
        int total = 4 + BarText.width(font, text);
        int x = box.x() + (box.width() - total) / 2;
        int top = box.y() + (box.height() - BarText.HEIGHT) / 2;
        rect(
                context.graphics,
                x,
                top + 1,
                x + 3,
                top + 4,
                argb(box.alpha(), bar.bar().color()));
        BarText.draw(context.graphics, font, text, x + 4, top, argb(box.alpha(), 0xFFFFFF));
    }

    // shared

    /** A frame round a track: the trail of a loss lighter, the fill with a light top and a darker bottom, the extra. */
    static void framed(
            GuiGraphics graphics, int x, int y, int length, int tall, BarTrack bar, float alpha, boolean mirrored) {
        rect(graphics, x - 1, y - 1, x + length + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        rect(graphics, x, y, x + length, y + tall, argb(0.6f * alpha, 0x2A2A2A));
        int color = bar.bar().color();
        int fill = Math.round(length * bar.fill());
        int trail = Math.round(length * bar.trail());
        span(graphics, x, y, length, tall, fill, trail, argb(alpha, trailColor(color)), mirrored);
        span(graphics, x, y, length, tall, 0, fill, argb(alpha, color), mirrored);
        if (tall >= 3) {
            span(graphics, x, y, length, 1, 0, fill, argb(alpha, mix(color, 0xFFFFFF, 0.35f)), mirrored);
        }
        if (tall >= 6) {
            span(graphics, x, y + tall - 1, length, 1, 0, fill, argb(alpha, mix(color, 0x000000, 0.25f)), mirrored);
        }
        extra(graphics, x, y, length, bar, alpha, mirrored);
    }

    /** A track with no frame. */
    static void bare(
            GuiGraphics graphics, int x, int y, int length, int tall, BarTrack bar, float alpha, boolean mirrored) {
        rect(graphics, x, y, x + length, y + tall, argb(0.35f * alpha, 0x000000));
        int color = bar.bar().color();
        int fill = Math.round(length * bar.fill());
        int trail = Math.round(length * bar.trail());
        span(graphics, x, y, length, tall, fill, trail, argb(alpha, trailColor(color)), mirrored);
        span(graphics, x, y, length, tall, 0, fill, argb(alpha, color), mirrored);
    }

    /** The extra on top of the value, a line along the top. */
    private static void extra(
            GuiGraphics graphics, int x, int y, int length, BarTrack bar, float alpha, boolean mirrored) {
        span(graphics, x, y, length, 1, 0, Math.round(length * bar.extra()), argb(alpha, EXTRA_COLOR), mirrored);
    }

    /** Pixels {@code from..to} along a track {@code length} long, counted from its right end when mirrored. */
    private static void span(
            GuiGraphics graphics, int x, int y, int length, int tall, int from, int to, int color, boolean mirrored) {
        if (to <= from) {
            return;
        }
        if (mirrored) {
            rect(graphics, x + length - to, y, x + length - from, y + tall, color);
        } else {
            rect(graphics, x + from, y, x + to, y + tall, color);
        }
    }

    /** A notch every so many points — 1, 2 or 5 times a power of ten — at most ten pieces. */
    private static void notches(GuiGraphics graphics, int x, int y, int length, int tall, BarTrack bar, float alpha) {
        float max = bar.max();
        if (max <= 0f) {
            return;
        }
        float step = notchStep(max);
        int color = argb(0.7f * alpha, 0x000000);
        for (float at = step; at < max - step * 0.01f; at += step) {
            int nx = x + Math.round(length * at / max);
            rect(graphics, nx, y, nx + 1, y + tall, color);
        }
    }

    static float notchStep(float max) {
        float step = 1f;
        while (max / step > 10f) {
            if (max / (step * 2f) <= 10f) {
                return step * 2f;
            }
            if (max / (step * 5f) <= 10f) {
                return step * 5f;
            }
            step *= 10f;
        }
        return step;
    }

    /** Into the interface's buffer, not drawn at once: LDLib2 draws a frame's bars together. */
    private static void rect(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        if (x1 > x0 && y1 > y0 && (color >>> 24) != 0) {
            DrawerHelper.drawSolidRect(graphics, x0, y0, x1 - x0, y1 - y0, color);
        }
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    /** What a loss leaves behind the fill of a bar in {@code color}, before it drains. */
    public static int trailColor(int color) {
        return mix(color, 0xFFFFFF, 0.55f);
    }

    static int argb(float alpha, int rgb) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return a << 24 | rgb & 0xFFFFFF;
    }

    static int mix(int from, int to, float t) {
        int r = Math.round(((from >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
        int g = Math.round(((from >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
        int b = Math.round((from & 0xFF) * (1 - t) + (to & 0xFF) * t);
        return r << 16 | g << 8 | b;
    }
}

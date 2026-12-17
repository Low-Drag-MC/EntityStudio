package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.runtime.combat.BarLooks;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarRow;
import com.lowdragmc.entitystudio.runtime.combat.HUDPlace;
import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarRow;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * How each look of {@link BarLooks} is drawn, by its id: the built-in ones, and what a mod registers. An id with no
 * painter here is drawn in its place's first look.
 */
public final class BarPainters {

    /**
     * Where a HUD row goes: its place, the screen, and how far the place is already taken — for a column, vanilla's
     * own count of it ({@code Gui.leftHeight}), so a row is where vanilla's next row would be.
     */
    public record Spot(HUDPlace place, int screenWidth, int screenHeight, int offset) {

        /** A column's left edge: vanilla's hearts start there, its food ends at the same distance on the right. */
        public int columnX() {
            return place == HUDPlace.RIGHT ? screenWidth / 2 + 10 : screenWidth / 2 - 91;
        }

        public int columnWidth() {
            return place == HUDPlace.WIDE ? 182 : 81;
        }

        /** Where a column row stands, exclusive: vanilla's 9-pixel row at this height ends there. */
        public int columnBottom() {
            return screenHeight - offset + 9;
        }
    }

    /** One HUD row; returns how far it reaches, the place's next row going on from there. */
    @FunctionalInterface
    public interface HUD {
        int paint(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot);
    }

    /**
     * One row over a body's head, centred on {@code x = 0} and standing on {@code bottom}, {@code width} wide, in GUI
     * pixels the caller has already scaled for the distance; returns its height, the next row going on above.
     */
    @FunctionalInterface
    public interface World {
        int paint(GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha);
    }

    /** What the extra on top of a value is drawn in: absorption, saturation. */
    static final int EXTRA_COLOR = 0xF0D060;

    /** The offhand slot is this far out of the hotbar's edge, and the attack indicator as far on the other side. */
    static final int BESIDE_HOTBAR = 91 + 31;

    private static final Map<String, HUD> HUDS = new ConcurrentHashMap<>();
    private static final Map<String, World> WORLDS = new ConcurrentHashMap<>();

    static {
        // the built-in looks are named in BarLooks already, with their places
        HUDS.put(BarLooks.BAR, BarPainters::bar);
        HUDS.put(BarLooks.CELLS, BarPainters::cells);
        HUDS.put(BarLooks.ICONS, BarPainters::icons);
        HUDS.put(BarLooks.LONG, BarPainters::longBar);
        HUDS.put(BarLooks.LINE, BarPainters::line);
        HUDS.put(BarLooks.ORB, BarPainters::orb);
        HUDS.put(BarLooks.ARC, BarPainters::arc);
        WORLDS.put(BarLooks.BAR, BarPainters::worldBar);
        WORLDS.put(BarLooks.SEGMENTED, BarPainters::segmented);
        WORLDS.put(BarLooks.ICONS, BarPainters::worldIcons);
        WORLDS.put(BarLooks.LINE, BarPainters::worldLine);
        WORLDS.put(BarLooks.POSTURE, BarPainters::posture);
        WORLDS.put(BarLooks.NUMBER, BarPainters::worldNumber);
    }

    private BarPainters() {}

    /** Draws the HUD look {@code id}, and names it for the editor with the places it is drawn in. */
    public static void registerHUD(String id, HUD painter, HUDPlace.Kind first, HUDPlace.Kind... more) {
        HUDS.put(id, painter);
        BarLooks.registerHUD(id, first, more);
    }

    /** Draws the world look {@code id}, and names it for the editor. */
    public static void registerWorld(String id, World painter) {
        WORLDS.put(id, painter);
        BarLooks.registerWorld(id);
    }

    /** The painter of {@code id} in {@code place}: the place's first look for one not drawn there. */
    public static HUD hud(String id, HUDPlace place) {
        HUD painter = BarLooks.fits(id, place) ? HUDS.get(id) : null;
        return painter != null ? painter : HUDS.get(BarLooks.firstFor(place));
    }

    public static World world(String id) {
        World painter = WORLDS.get(id);
        return painter != null ? painter : WORLDS.get(BarLooks.BAR);
    }

    // HUD looks

    private static int bar(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int tall = row.isThin() ? 3 : 7;
        int x = spot.columnX() + 1;
        int length = spot.columnWidth() - 2;
        int y = spot.columnBottom() - 1 - tall;
        framed(graphics, x, y, length, tall, bar, 1f, spot.place().mirrored());
        if (!row.isThin() && row.showsNumbers()) {
            String text = BarText.fraction(bar);
            BarText.draw(graphics, font, text, x + (length - BarText.width(font, text)) / 2, y + 1, 0xFFFFFFFF);
        }
        return tall + 3;
    }

    private static int cells(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int tall = row.isThin() ? 3 : 7;
        int cell = (spot.columnWidth() - 1) / 10 - 1;
        int x0 = spot.columnX();
        int y = spot.columnBottom() - 1 - tall;
        boolean mirrored = spot.place().mirrored();
        graphics.fill(x0, y - 1, x0 + 10 * (cell + 1) + 1, y + tall + 1, argb(0.85f, 0x000000));
        int color = bar.bar().color();
        for (int i = 0; i < 10; i++) {
            int x = x0 + 1 + (mirrored ? 9 - i : i) * (cell + 1);
            int fill = Math.round(cell * clamp01(bar.fill() * 10f - i));
            int trail = Math.round(cell * clamp01(bar.trail() * 10f - i));
            graphics.fill(x, y, x + cell, y + tall, argb(0.6f, 0x2A2A2A));
            span(graphics, x, y, cell, tall, fill, trail, argb(1f, trailColor(color)), mirrored);
            span(graphics, x, y, cell, tall, 0, fill, argb(1f, color), mirrored);
            span(graphics, x, y, cell, 1, 0, fill, argb(1f, mix(color, 0xFFFFFF, 0.4f)), mirrored);
        }
        extra(graphics, x0 + 1, y, 10 * (cell + 1) - 1, bar, 1f, mirrored);
        return tall + 3;
    }

    private static int icons(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        StatBar.Icons icons = bar.bar().icons();
        if (icons == null) {
            return cells(graphics, font, bar, row, spot);
        }
        boolean mirrored = spot.place().mirrored();
        int x0 = spot.columnX();
        int top = spot.columnBottom() - 9;
        iconRow(graphics, icons, bar, mirrored ? x0 + spot.columnWidth() - 9 : x0, top, mirrored ? -8 : 8);
        extra(graphics, x0, top - 1, 81, bar, 1f, mirrored);
        return 10;
    }

    private static void iconRow(GuiGraphics graphics, StatBar.Icons icons, BarTrack bar, int x, int top, int step) {
        // a sprite is drawn at once, not in the batch: the fills before it first, and blending is the caller's
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        for (int i = 0; i < 10; i++) {
            int ix = x + i * step;
            graphics.blitSprite(icons.container(), ix, top, 9, 9);
            float left = bar.fill() * 10f - i;
            if (left >= 1f - 1e-3f) {
                graphics.blitSprite(icons.full(), ix, top, 9, 9);
            } else if (left >= 0.5f - 1e-3f) {
                graphics.blitSprite(icons.half(), ix, top, 9, 9);
            }
        }
        RenderSystem.disableBlend();
    }

    private static int longBar(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int tall = row.isThin() ? 2 : 4;
        boolean mirrored = spot.place().mirrored();
        boolean numbers = !row.isThin() && row.showsNumbers();
        // the number in the column too, past the end of the bar: the middle over the hotbar is the experience level's
        int room = spot.columnWidth() - 2 - (numbers ? BarText.width(font, BarText.number(bar.max())) + 3 : 0);
        // as long as the ceiling is large: a body that grows sees its bar grow
        int length = Math.max(24, Math.min(room, Math.round(bar.max() * 4f)));
        int x = mirrored ? spot.columnX() + spot.columnWidth() - 1 - length : spot.columnX() + 1;
        int y = spot.columnBottom() - 1 - tall;
        framed(graphics, x, y, length, tall, bar, 1f, mirrored);
        if (numbers) {
            String text = BarText.number(bar.value());
            int width = BarText.width(font, text);
            BarText.draw(graphics, font, text, mirrored ? x - 3 - width : x + length + 3, y + tall / 2 - 2, 0xFFFFFFFF);
        }
        return tall + 3;
    }

    private static int line(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int tall = row.isThin() ? 1 : 2;
        int x = spot.columnX() + 1;
        int length = spot.columnWidth() - 2;
        int y = spot.columnBottom() - 1 - tall;
        bare(graphics, x, y, length, tall, bar, 1f, spot.place().mirrored());
        return tall + 1;
    }

    private static int orb(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int radius = row.isThin() ? 14 : 21;
        int width = spot.screenWidth();
        boolean left = spot.place() == HUDPlace.HOTBAR_LEFT;
        int cx = left
                ? width / 2 - BESIDE_HOTBAR - spot.offset() - radius - 1
                : width / 2 + BESIDE_HOTBAR + spot.offset() + radius + 1;
        cx = Math.max(radius + 2, Math.min(width - radius - 2, cx));
        int cy = spot.screenHeight() - radius - 2;
        orb(graphics, cx, cy, radius, bar);
        if (!row.isThin() && row.showsNumbers()) {
            String text = BarText.number(bar.value());
            BarText.draw(graphics, font, text, cx - BarText.width(font, text) / 2, cy - 2, 0xFFFFFFFF);
        }
        return 2 * radius + 6;
    }

    private static void orb(GuiGraphics graphics, int cx, int cy, int radius, BarTrack bar) {
        int fillTop = cy + radius - Math.round(2 * radius * bar.fill());
        int trailTop = cy + radius - Math.round(2 * radius * bar.trail());
        int color = bar.bar().color();
        // the ring golden while there is an extra on top: an orb has no edge of its fill to draw it along
        int ring = bar.extra() > 0f ? argb(1f, EXTRA_COLOR) : 0xE0000000;
        for (int y = cy - radius - 1; y < cy + radius + 1; y++) {
            double dy = y + 0.5 - cy;
            int outer = halfWidth(radius + 1, dy);
            if (outer < 0) {
                continue;
            }
            graphics.fill(cx - outer, y, cx + outer, y + 1, ring);
            int half = halfWidth(radius, dy);
            if (half <= 0) {
                continue;
            }
            int shade;
            if (y == fillTop && fillTop < cy + radius) {
                // the surface, lighter, so it reads as liquid rather than a cut disc
                shade = argb(1f, mix(color, 0xFFFFFF, 0.35f));
            } else if (y >= fillTop) {
                shade = argb(1f, color);
            } else if (y >= trailTop) {
                shade = argb(1f, trailColor(color));
            } else {
                shade = 0xC0202020;
            }
            graphics.fill(cx - half, y, cx + half, y + 1, shade);
        }
    }

    private static int halfWidth(double radius, double dy) {
        double squared = radius * radius - dy * dy;
        return squared <= 0 ? -1 : (int) Math.round(Math.sqrt(squared));
    }

    /** Around the crosshair from below up, 140 degrees of a ring; outer rows of the same side further out. */
    private static int arc(GuiGraphics graphics, Font font, BarTrack bar, HUDBarRow row, Spot spot) {
        int thick = row.isThin() ? 1 : 2;
        int inner = 10 + spot.offset();
        int outer = inner + thick;
        int cx = spot.screenWidth() / 2;
        int cy = spot.screenHeight() / 2;
        boolean left = spot.place() == HUDPlace.CROSSHAIR_LEFT;
        int color = bar.bar().color();
        int filled = argb(1f, color);
        int trailed = argb(1f, trailColor(color));
        int empty = argb(0.5f, 0x1E1E1E);
        int from = left ? cx - outer : cx;
        int to = left ? cx : cx + outer;
        for (int y = cy - outer; y < cy + outer; y++) {
            // a run of pixels of one shade is one fill
            int runStart = from;
            int runShade = 0;
            for (int x = from; x <= to; x++) {
                int shade = x < to
                        ? arcShade(x + 0.5 - cx, y + 0.5 - cy, inner, outer, left, bar, filled, trailed, empty)
                        : 0;
                if (shade != runShade) {
                    if (runShade != 0) {
                        graphics.fill(runStart, y, x, y + 1, runShade);
                    }
                    runStart = x;
                    runShade = shade;
                }
            }
        }
        return thick + 2;
    }

    /** The colour of the arc at {@code dx, dy} from the crosshair, 0 off it. */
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

    // world looks

    private static int worldBar(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        int tall = row.isThin() ? 2 : 4;
        framed(graphics, -width / 2, bottom - 1 - tall, width, tall, bar, alpha, false);
        return tall + 1;
    }

    private static int segmented(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        int tall = row.isThin() ? 3 : 6;
        int x = -width / 2;
        int y = bottom - 1 - tall;
        framed(graphics, x, y, width, tall, bar, alpha, false);
        notches(graphics, x, y, width, tall, bar, alpha);
        if (row.isThin()) {
            return tall + 1;
        }
        // text fades with the rest, but Minecraft draws a nearly clear colour as opaque
        if (alpha >= 0.05f) {
            String text = BarText.fraction(bar);
            BarText.draw(
                    graphics,
                    font,
                    text,
                    -BarText.width(font, text) / 2,
                    y - 2 - BarText.HEIGHT,
                    argb(alpha, 0xFFFFFF));
        }
        return tall + 2 + BarText.HEIGHT + 1;
    }

    private static int worldIcons(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        StatBar.Icons icons = bar.bar().icons();
        if (icons == null) {
            return worldBar(graphics, font, bar, row, width, bottom, alpha);
        }
        graphics.setColor(1f, 1f, 1f, alpha);
        iconRow(graphics, icons, bar, -40, bottom - 9, 8);
        graphics.setColor(1f, 1f, 1f, 1f);
        return 10;
    }

    private static int worldLine(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        int tall = row.isThin() ? 1 : 2;
        bare(graphics, -width / 2, bottom - tall, width, tall, bar, alpha, false);
        return tall + 1;
    }

    private static int posture(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        int tall = row.isThin() ? 2 : 3;
        int x = -width / 2;
        int y = bottom - 1 - tall;
        graphics.fill(x - 1, y - 1, x + width + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        graphics.fill(x, y, x + width, y + tall, argb(0.6f * alpha, 0x2A2A2A));
        int gone = Math.round(width * (1f - bar.fill()));
        if (gone > 0) {
            int color = bar.bar().color();
            graphics.fill(-gone / 2, y, -gone / 2 + gone, y + tall, argb(alpha, color));
            graphics.fill(-gone / 2, y, -gone / 2 + gone, y + 1, argb(alpha, mix(color, 0xFFFFFF, 0.4f)));
        }
        return tall + 1;
    }

    private static int worldNumber(
            GuiGraphics graphics, Font font, BarTrack bar, WorldBarRow row, int width, int bottom, float alpha) {
        if (alpha < 0.05f) {
            return BarText.HEIGHT + 2;
        }
        String text = BarText.fraction(bar);
        int total = 4 + BarText.width(font, text);
        int x = -total / 2;
        int top = bottom - 1 - BarText.HEIGHT;
        graphics.fill(x, top + 1, x + 3, top + 4, argb(alpha, bar.bar().color()));
        BarText.draw(graphics, font, text, x + 4, top, argb(alpha, 0xFFFFFF));
        return BarText.HEIGHT + 2;
    }

    // shared

    /** A frame round a track: the trail of a loss lighter, the fill with a light top and a darker bottom, the extra. */
    static void framed(
            GuiGraphics graphics, int x, int y, int length, int tall, BarTrack bar, float alpha, boolean mirrored) {
        graphics.fill(x - 1, y - 1, x + length + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        graphics.fill(x, y, x + length, y + tall, argb(0.6f * alpha, 0x2A2A2A));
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
        graphics.fill(x, y, x + length, y + tall, argb(0.35f * alpha, 0x000000));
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
            graphics.fill(x + length - to, y, x + length - from, y + tall, color);
        } else {
            graphics.fill(x + from, y, x + to, y + tall, color);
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
            graphics.fill(nx, y, nx + 1, y + tall, color);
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

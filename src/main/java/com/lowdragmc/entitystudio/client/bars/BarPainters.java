package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.runtime.combat.BarStyles;
import com.lowdragmc.entitystudio.runtime.combat.StatBars;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * How each look of {@link BarStyles} is drawn, by its id: the built-in ones, and what a mod registers. An id with no
 * painter here is drawn in its kind's first built-in look.
 */
public final class BarPainters {

    /** A screen's own bars, laid out over the whole screen. */
    @FunctionalInterface
    public interface HUD {
        void paint(GuiGraphics graphics, Font font, List<BarTrack> bars, int width, int height, boolean numbers);
    }

    /**
     * One body's bars over its head, their bottom centre at {@code (0, 0)}, in GUI pixels the caller has already
     * scaled for the distance.
     */
    @FunctionalInterface
    public interface World {
        void paint(GuiGraphics graphics, Font font, List<BarTrack> bars, float alpha);
    }

    private static final Map<String, HUD> HUDS = new ConcurrentHashMap<>();
    private static final Map<String, World> WORLDS = new ConcurrentHashMap<>();

    static {
        registerHUD(BarStyles.CLASSIC, BarPainters::classic);
        registerHUD(BarStyles.SOULS, BarPainters::souls);
        registerHUD(BarStyles.ORBS, BarPainters::orbs);
        registerWorld(BarStyles.PLAIN, BarPainters::plain);
        registerWorld(BarStyles.SEGMENTED, BarPainters::segmented);
    }

    private BarPainters() {}

    /** Draws the HUD look {@code id}, and names it for the editor. */
    public static void registerHUD(String id, HUD painter) {
        HUDS.put(id, painter);
        BarStyles.register(BarStyles.Kind.HUD, id);
    }

    /** Draws the world look {@code id}, and names it for the editor. */
    public static void registerWorld(String id, World painter) {
        WORLDS.put(id, painter);
        BarStyles.register(BarStyles.Kind.WORLD, id);
    }

    public static HUD hud(String id) {
        HUD painter = HUDS.get(id);
        return painter != null ? painter : HUDS.get(BarStyles.CLASSIC);
    }

    public static World world(String id) {
        World painter = WORLDS.get(id);
        return painter != null ? painter : WORLDS.get(BarStyles.PLAIN);
    }

    private static void classic(
            GuiGraphics graphics, Font font, List<BarTrack> bars, int width, int height, boolean numbers) {
        int x = 6;
        int y = 6;
        for (BarTrack bar : bars) {
            int tall = bar.bar() == StatBars.HEALTH ? 10 : 8;
            bar(graphics, x, y, 102, tall, bar, 1f);
            if (numbers) {
                String text = number(bar.value()) + " / " + number(bar.max());
                graphics.drawString(
                        font, text, x + 51 - font.width(text) / 2, y + (tall - 8) / 2 + 1, 0xFFFFFFFF, true);
            }
            y += tall + 4;
        }
    }

    private static void souls(
            GuiGraphics graphics, Font font, List<BarTrack> bars, int width, int height, boolean numbers) {
        int y = 8;
        for (BarTrack bar : bars) {
            int tall = bar.bar() == StatBars.HEALTH ? 5 : 4;
            // as long as the ceiling is large: a body that grows sees its bars grow
            int length = Math.max(48, Math.min(width - 16, Math.round(bar.max() * 4f)));
            bar(graphics, 8, y, length, tall, bar, 1f);
            y += tall + 4;
        }
    }

    private static void orbs(
            GuiGraphics graphics, Font font, List<BarTrack> bars, int width, int height, boolean numbers) {
        BarTrack left = find(bars, StatBars.HEALTH.id());
        BarTrack right = find(bars, StatBars.MANA.id());
        if (right == null) {
            right = find(bars, StatBars.STAMINA.id());
        }
        int radius = 22;
        if (left != null) {
            orb(graphics, font, radius + 5, height - radius - 5, radius, left, numbers);
        }
        if (right != null) {
            orb(graphics, font, width - radius - 5, height - radius - 5, radius, right, numbers);
        }
        // the rest where vanilla's hearts are, which these bars hide unless told otherwise
        int y = height - 33;
        for (BarTrack bar : bars) {
            if (bar != left && bar != right) {
                bar(graphics, width / 2 - 91, y, 81, 3, bar, 1f);
                y -= 6;
            }
        }
    }

    private static void orb(
            GuiGraphics graphics, Font font, int cx, int cy, int radius, BarTrack bar, boolean numbers) {
        int fillTop = cy + radius - Math.round(2 * radius * bar.fill());
        int trailTop = cy + radius - Math.round(2 * radius * bar.trail());
        int color = bar.bar().color();
        for (int y = cy - radius - 1; y < cy + radius + 1; y++) {
            double dy = y + 0.5 - cy;
            int ring = halfWidth(radius + 1, dy);
            if (ring < 0) {
                continue;
            }
            graphics.fill(cx - ring, y, cx + ring, y + 1, 0xE0000000);
            int half = halfWidth(radius, dy);
            if (half <= 0) {
                continue;
            }
            int row;
            if (y == fillTop && fillTop < cy + radius) {
                // the surface, lighter, so it reads as liquid rather than a cut disc
                row = argb(1f, mix(color, 0xFFFFFF, 0.35f));
            } else if (y >= fillTop) {
                row = argb(1f, color);
            } else if (y >= trailTop) {
                row = argb(1f, trailColor(color));
            } else {
                row = 0xC0202020;
            }
            graphics.fill(cx - half, y, cx + half, y + 1, row);
        }
        if (numbers) {
            String text = number(bar.value());
            graphics.drawString(font, text, cx - font.width(text) / 2, cy - 4, 0xFFFFFFFF, true);
        }
    }

    private static int halfWidth(double radius, double dy) {
        double squared = radius * radius - dy * dy;
        return squared <= 0 ? -1 : (int) Math.round(Math.sqrt(squared));
    }

    private static void plain(GuiGraphics graphics, Font font, List<BarTrack> bars, float alpha) {
        stack(graphics, bars, alpha, 40, 4, false);
    }

    private static void segmented(GuiGraphics graphics, Font font, List<BarTrack> bars, float alpha) {
        int top = stack(graphics, bars, alpha, 60, 6, true);
        // text fades with the rest, but Minecraft draws a nearly clear colour as opaque
        BarTrack first = bars.isEmpty() ? null : bars.getFirst();
        if (first == null || alpha < 0.05f) {
            return;
        }
        String text = number(first.value()) + " / " + number(first.max());
        graphics.pose().pushPose();
        graphics.pose().translate(0f, top - 6f, 0f);
        graphics.pose().scale(0.5f, 0.5f, 1f);
        graphics.drawString(font, text, -font.width(text) / 2, 0, argb(alpha, 0xFFFFFF), true);
        graphics.pose().popPose();
    }

    /**
     * The first bar thick, the others thin under it while not full, all {@code length} wide, standing on
     * {@code y = 0}. Returns the top.
     */
    private static int stack(
            GuiGraphics graphics, List<BarTrack> bars, float alpha, int length, int thick, boolean notched) {
        int total = 0;
        for (int i = 0; i < bars.size(); i++) {
            if (i == 0) {
                total += thick;
            } else if (!bars.get(i).full()) {
                total += 4;
            }
        }
        int top = -total;
        int y = top;
        int x = -length / 2;
        for (int i = 0; i < bars.size(); i++) {
            BarTrack bar = bars.get(i);
            if (i == 0) {
                bar(graphics, x, y, length, thick, bar, alpha);
                if (notched) {
                    notches(graphics, x, y, length, thick, bar, alpha);
                }
                y += thick;
            } else if (!bar.full()) {
                bar(graphics, x, y + 2, length, 2, bar, alpha);
                y += 4;
            }
        }
        return top;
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

    /** A framed track, the trail of a loss lighter, the fill with a highlight along its top. */
    static void bar(GuiGraphics graphics, int x, int y, int length, int tall, BarTrack bar, float alpha) {
        graphics.fill(x - 1, y - 1, x + length + 1, y + tall + 1, argb(0.85f * alpha, 0x000000));
        graphics.fill(x, y, x + length, y + tall, argb(0.6f * alpha, 0x2A2A2A));
        int color = bar.bar().color();
        int fill = Math.round(length * bar.fill());
        int trail = Math.round(length * bar.trail());
        if (trail > fill) {
            graphics.fill(x + fill, y, x + trail, y + tall, argb(alpha, trailColor(color)));
        }
        if (fill > 0) {
            graphics.fill(x, y, x + fill, y + tall, argb(alpha, color));
            if (tall >= 3) {
                graphics.fill(x, y, x + fill, y + 1, argb(alpha, mix(color, 0xFFFFFF, 0.35f)));
            }
        }
    }

    private static BarTrack find(List<BarTrack> bars, String id) {
        for (BarTrack bar : bars) {
            if (bar.bar().id().equals(id)) {
                return bar;
            }
        }
        return null;
    }

    /** Whole numbers as such, others to one place. */
    static String number(float value) {
        float rounded = Math.round(value * 10f) / 10f;
        return rounded == Math.rint(rounded)
                ? Integer.toString((int) rounded)
                : String.format(Locale.ROOT, "%.1f", rounded);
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

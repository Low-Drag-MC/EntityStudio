package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugHistory.Gap;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugHistory.Window;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/**
 * <b>The run, tick by tick</b> — Unreal's debugger timeline ({@code SStateTreeDebuggerEventTimelineView.cpp:34-151},
 * {@code SSimpleTimeSlider.cpp}; ue-debugger.md §3.4–3.5): a ruler in seconds over a row per execution, each window of the same
 * active states one bar in a colour of its own — the same states, the same colour, always — labelled with their path, a
 * diamond for each line the run logged, and the moment looked at a white line down the whole of it.
 *
 * <p>Click or drag to look at a moment (the live view stops following), right-drag to move along, Ctrl and the wheel to zoom
 * around the mouse, the wheel alone to move along — Unreal's slider's, the last one ours.
 *
 * <p>⚠️ Not Unreal's in three places: a bar's label stays in sight when the bar begins left of the view, where Unreal's
 * scrolls off with its start (§6 #12); a stretch nothing was recorded in is drawn as one; and the time is the server's ticks,
 * where Unreal mixes game time with real frame times (§6 #13).
 */
public final class StateTreeTimelineView extends UIElement {

    /** What the timeline shows and moves. */
    public interface Host {
        StateTreeDebugHistory history();

        /** The tick looked at. */
        long scrubTick();

        /** Looks at {@code tick}, the live view no longer following. */
        void scrubTo(long tick);

        /** Whether the view follows the run as it goes. */
        boolean live();

        /** The tick a breakpoint stopped at, or {@code Long.MIN_VALUE}. */
        long hitTick();
    }

    private static final float RULER = 11;
    private static final float ROW = 13;
    private static final float GUTTER = 16;
    private static final float TEXT_SCALE = 0.6f;
    private static final int BACKGROUND = 0xFF1E1E1E;
    private static final int RULER_BACKGROUND = 0xFF2A2A2A;
    private static final int RULER_TICK = 0xFF6A6A6A;
    private static final int RULER_TEXT = 0xFFB0B0B0;
    /** Unreal's major tick lines, (0.2, 0.2, 0.2, 0.2). */
    private static final int MAJOR_LINE = 0x33333333;
    /** Unreal's log point: {@code FColorList::Salmon}, sRGB (111, 66, 66) — warnings and errors in their own colours. */
    private static final int LOG = 0xFF6F4242;
    private static final int GAP = 0x40FFFFFF;
    /** Ten seconds, Unreal's first view range ({@code SStateTreeDebuggerView.h:176}). */
    private static final long FIRST_SPAN = 200;

    private final Host host;
    /** The view: its first tick and how many ticks it spans. */
    private double viewStart;
    private double viewSpan = FIRST_SPAN;
    private int dragButton = -1;
    private float dragFromX;
    private double dragFromStart;

    public StateTreeTimelineView(Host host) {
        this.host = host;
        setId("es_st_debugger_timeline");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        style(style -> style.backgroundTexture(this::draw));
        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0 || e.button == 1) {
                dragButton = e.button;
                dragFromX = e.x;
                dragFromStart = viewStart;
                e.currentElement.startDrag(null, null);
                if (e.button == 0) {
                    host.scrubTo(tickAt(e.x));
                }
                e.stopPropagation();
            }
        });
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (dragButton == 0) {
                host.scrubTo(tickAt(e.x));
            } else if (dragButton == 1) {
                viewStart = dragFromStart - (e.x - dragFromX) / pixelsPerTick();
            }
        });
        addEventListener(UIEvents.MOUSE_UP, e -> dragButton = -1);
        addEventListener(UIEvents.DRAG_END, e -> dragButton = -1, true);
        addEventListener(UIEvents.MOUSE_WHEEL, this::wheel);
    }

    private void wheel(UIEvent event) {
        if (event.isCtrlDown()) {
            // Unreal's 10 % a notch, around the mouse (SSimpleTimeSlider.cpp:499-535)
            double anchor = tickAtExact(event.x);
            double factor = event.deltaY > 0 ? 1 / 1.1 : 1.1;
            viewSpan = Math.clamp(viewSpan * factor, 10, 20 * 60 * 30);
            viewStart = anchor - (event.x - trackX()) / pixelsPerTick();
        } else {
            viewStart -= Math.signum(event.deltaY) * viewSpan * 0.1;
        }
        event.stopPropagation();
    }

    /** Where the view is: following the run, live, or kept as it was while somebody looks back. */
    private void follow() {
        StateTreeDebugHistory history = host.history();
        long now = history.nowTick();
        if (host.live()) {
            // Unreal's view follows the cursor with a 5 % lead (SStateTreeDebuggerView.cpp:1138-1160)
            viewStart = now - viewSpan * 0.95;
        } else {
            long scrub = host.scrubTick();
            double left = viewStart;
            double right = viewStart + viewSpan;
            if (scrub < left || scrub > right) {
                viewStart = scrub - viewSpan * 0.5;
            }
        }
    }

    private float trackX() {
        return getContentX() + GUTTER;
    }

    private float trackWidth() {
        return Math.max(1, getContentWidth() - GUTTER);
    }

    private double pixelsPerTick() {
        return trackWidth() / viewSpan;
    }

    private double tickAtExact(float x) {
        return viewStart + (x - trackX()) / pixelsPerTick();
    }

    private long tickAt(float x) {
        return Math.round(tickAtExact(x));
    }

    private float xOf(double tick) {
        return (float) (trackX() + (tick - viewStart) * pixelsPerTick());
    }

    // ------------------------------------------------------------------------------------------------- drawing

    private void draw(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float w, float h,
                      float partialTicks) {
        if (dragButton != 1) {
            follow();
        }
        StateTreeDebugHistory history = host.history();
        Font font = Minecraft.getInstance().font;
        DrawerHelper.drawSolidRect(graphics, x, y, w, h, BACKGROUND);
        drawRuler(graphics, x, y, w);
        List<Integer> executions = history.executions();
        float rowsTop = y + RULER + 1;
        // ⚠️ clipped by hand, not with a scissor: the window this is in may be drawn moved, and a scissor is not
        double end = viewStart + viewSpan;
        for (Window window : history.windows()) {
            if (window.end() < viewStart || window.start() > end) {
                continue;
            }
            int row = Math.max(0, executions.indexOf(window.execution()));
            float rowY = rowsTop + row * ROW;
            float x0 = Math.max(xOf(window.start()), x + GUTTER - 1);
            float x1 = Math.min(xOf(window.end()), x + w + 1);
            // Unreal's bar: 2 px shorter than its window, a box of its colour (StateTreeDebuggerEventTimelineView.cpp:51-71)
            float width = x1 - x0 - 2 >= 1 ? x1 - x0 - 2 : x1 - x0;
            DrawerHelper.drawSolidRect(graphics, x0, rowY + 2, width, ROW - 4, colourOf(window.path()));
            // its label in black, cut at the last whole character that fits, kept in sight (§6 #12 not copied)
            float labelX = x0 + 3;
            float room = (width - 4) / TEXT_SCALE;
            String label = font.plainSubstrByWidth(window.path(), (int) room);
            if (!label.isEmpty()) {
                DrawerHelper.drawText(graphics, label, labelX, rowY + 3.5f, TEXT_SCALE, 0xFF000000, false);
            }
        }
        for (Gap gap : history.gaps()) {
            if (gap.to() < viewStart || gap.from() > end) {
                continue;
            }
            float x0 = Math.max(xOf(gap.from()), x + GUTTER);
            float x1 = Math.min(xOf(gap.to()), x + w);
            DrawerHelper.drawSolidRect(graphics, x0, rowsTop, Math.max(1, x1 - x0), h - RULER - 1, GAP);
        }
        for (Event log : history.logs()) {
            if (log.tick() < viewStart + 3 / pixelsPerTick() || log.tick() > end - 3 / pixelsPerTick()) {
                continue;
            }
            int row = Math.max(0, executions.indexOf(log.execution()));
            int colour = switch (log.verbosity()) {
                case ERROR -> StateTreeFrameEventsView.RED;
                case WARNING -> StateTreeFrameEventsView.YELLOW;
                default -> LOG;
            };
            diamond(graphics, xOf(log.tick()), rowsTop + row * ROW + ROW / 2, colour);
        }
        for (int i = 0; i < Math.max(1, executions.size()); i++) {
            String name = executions.isEmpty() ? "" : "#" + executions.get(i);
            DrawerHelper.drawText(graphics, name, x + 2, rowsTop + i * ROW + 3.5f, TEXT_SCALE, RULER_TEXT, false);
        }
        long hit = host.hitTick();
        if (hit != Long.MIN_VALUE && hit >= viewStart && hit <= end) {
            DrawerHelper.drawSolidRect(graphics, xOf(hit) - 1, y, 3, h, 0x80FF4040);
        }
        long scrub = host.scrubTick();
        if (scrub >= viewStart && scrub <= end) {
            // Unreal's scrub cursor: a white line down the whole of it
            DrawerHelper.drawSolidRect(graphics, xOf(scrub), y, 1, h, 0xFFFFFFFF);
        }
    }

    /** Unreal's ruler ({@code SSimpleTimeSlider.cpp:63-206}): minor ticks at least 5 px apart, every tenth major and labelled. */
    private void drawRuler(GuiGraphics graphics, float x, float y, float w) {
        DrawerHelper.drawSolidRect(graphics, x, y, w, RULER, RULER_BACKGROUND);
        double ppt = pixelsPerTick();
        long minor = 1;
        long[] steps = {1, 2, 5, 10, 20, 50, 100, 200, 600, 1200, 6000};
        for (long step : steps) {
            minor = step;
            if (step * ppt >= 5) {
                break;
            }
        }
        long major = minor * 10;
        long first = (long) Math.floor(viewStart / minor) * minor;
        double end = viewStart + viewSpan;
        for (long t = first; t <= end; t += minor) {
            float sx = xOf(t);
            if (sx < x + GUTTER || sx > x + w) {
                continue;
            }
            boolean isMajor = Math.floorMod(t, major) == 0;
            float tick = isMajor ? RULER - 2 : (Math.floorMod(t, major / 2) == 0 ? 5 : 3);
            DrawerHelper.drawSolidRect(graphics, sx, y + RULER - tick, 1, tick, RULER_TICK);
            if (isMajor) {
                DrawerHelper.drawSolidRect(graphics, sx, y + RULER, 1, getContentHeight(), MAJOR_LINE);
                DrawerHelper.drawText(graphics, StateTreeDebugTexts.seconds(t), sx + 2, y + 1, TEXT_SCALE, RULER_TEXT,
                        false);
            }
        }
    }

    /** Unreal's log point, a 12 × 12 diamond — here as small as a row allows — with a black edge. */
    private static void diamond(GuiGraphics graphics, float cx, float cy, int colour) {
        for (int i = 0; i <= 3; i++) {
            DrawerHelper.drawSolidRect(graphics, cx - (3 - i) - 0.5f, cy - i - 1, (3 - i) * 2 + 1, 1, 0xFF000000);
            DrawerHelper.drawSolidRect(graphics, cx - (3 - i) - 0.5f, cy + i - 1, (3 - i) * 2 + 1, 1, 0xFF000000);
        }
        for (int i = 0; i <= 2; i++) {
            DrawerHelper.drawSolidRect(graphics, cx - (2 - i) - 0.5f, cy - i - 1, (2 - i) * 2 + 1, 1, colour);
            DrawerHelper.drawSolidRect(graphics, cx - (2 - i) - 0.5f, cy + i - 1, (2 - i) * 2 + 1, 1, colour);
        }
    }

    /**
     * A window's colour: its path's hash picks the hue, saturation and value 196 — Unreal's ({@code StateTreeDebuggerTrack.cpp
     * :41-47}) but for the hash, which is the path's own rather than CityHash32: the same states keep the same colour.
     */
    static int colourOf(String path) {
        int seed = path.hashCode();
        // Unreal's FRandomStream::FRand (RandomStream.h:115-124, 362-364)
        seed = seed * 196314165 + 907633515;
        float random = Float.intBitsToFloat(0x3F800000 | (seed >>> 9)) - 1f;
        float hue = (int) (random * 255f) * 360f / 256f;
        return hsv(hue, 196 / 255f, 196 / 255f);
    }

    private static int hsv(float hue, float saturation, float value) {
        float c = value * saturation;
        float x = c * (1 - Math.abs((hue / 60f) % 2 - 1));
        float m = value - c;
        float r;
        float g;
        float b;
        if (hue < 60) {
            r = c;
            g = x;
            b = 0;
        } else if (hue < 120) {
            r = x;
            g = c;
            b = 0;
        } else if (hue < 180) {
            r = 0;
            g = c;
            b = x;
        } else if (hue < 240) {
            r = 0;
            g = x;
            b = c;
        } else if (hue < 300) {
            r = x;
            g = 0;
            b = c;
        } else {
            r = c;
            g = 0;
            b = x;
        }
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    /** The rows it wants: the ruler and one a run. */
    public float preferredHeight() {
        return RULER + 1 + ROW * Math.max(1, host.history().executions().size()) + 2;
    }
}

package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;

/**
 * What the physics asset editor writes over its viewport: the numbers a drag is changing, beside the cursor while it lasts,
 * the asset's counts in the top-right corner (UE puts them in a corner of its viewport), and while simulating what the hand
 * can do in the bottom-right. A readout, never a control: it takes no clicks.
 */
final class PhysicsViewportOverlay extends UIElement {

    private static final int TEXT = 0xFFFFE6A0;
    private static final int STATS = 0xFFE6E6E6;
    private static final int STATS_DIM = 0xFF9A9A9A;
    private static final int BACKGROUND = 0x99000000;
    private static final float SCALE = 0.7f;
    private static final float LINE = 8f;
    private static final float PADDING = 3f;

    private final Supplier<List<String>> readout;
    private final Supplier<List<String>> stats;
    private final Supplier<List<String>> hints;

    PhysicsViewportOverlay(Supplier<List<String>> readout, Supplier<List<String>> stats, Supplier<List<String>> hints) {
        this.readout = readout;
        this.stats = stats;
        this.hints = hints;
        addClass("es-physics-viewport-overlay");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(0);
            l.top(0);
            l.widthPercent(100);
            l.heightPercent(100);
        });
        setAllowHitTest(false);
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        super.drawBackgroundAdditional(context);
        List<String> numbers = readout.get();
        if (!numbers.isEmpty()) {
            plate(context, numbers, context.mouseX + 12, context.mouseY + 10, TEXT, TEXT);
        }
        List<String> counts = stats.get();
        if (!counts.isEmpty()) {
            float width = width(counts);
            plate(context, counts, getPositionX() + getSizeWidth() - width - 2, getPositionY() + 2, STATS, STATS_DIM);
        }
        List<String> keys = hints.get();
        if (!keys.isEmpty()) {
            // bottom-right: the bottom-left corner is the axes'
            float height = PADDING * 2 + LINE * keys.size();
            plate(
                    context,
                    keys,
                    getPositionX() + getSizeWidth() - width(keys) - 2,
                    getPositionY() + getSizeHeight() - height - 2,
                    STATS_DIM,
                    STATS_DIM);
        }
    }

    private void plate(GUIContext context, List<String> lines, float x, float y, int first, int rest) {
        DrawerHelper.drawSolidRect(context.graphics, x, y, width(lines), PADDING * 2 + LINE * lines.size(), BACKGROUND);
        for (int i = 0; i < lines.size(); i++) {
            DrawerHelper.drawText(
                    context.graphics,
                    lines.get(i),
                    x + PADDING,
                    y + PADDING + i * LINE,
                    SCALE,
                    i == 0 ? first : rest,
                    false);
        }
    }

    private float width(List<String> lines) {
        Minecraft minecraft = Minecraft.getInstance();
        float widest = 0;
        for (String line : lines) {
            widest = Math.max(widest, minecraft.font.width(line) * SCALE);
        }
        return widest + PADDING * 2;
    }
}

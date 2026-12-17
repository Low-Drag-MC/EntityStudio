package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.BarTrack;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/**
 * The bars' own small digits: a bitmap font of {@code 0-9 / . -}, 5 pixels tall, a resource pack's to replace
 * ({@code assets/es/font/bar_digits.json}). Drawn and measured by Minecraft's font as any other text.
 */
final class BarText {

    static final ResourceLocation FONT = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "bar_digits");
    static final int HEIGHT = 5;

    private BarText() {}

    /** Apart, so the numbers below can be had without Minecraft's text classes loaded. */
    private static final class Styled {
        static final Style STYLE = Style.EMPTY.withFont(FONT);
    }

    static Component small(String text) {
        return Component.literal(text).withStyle(Styled.STYLE);
    }

    static int width(Font font, String text) {
        return font.width(small(text));
    }

    /** Draws {@code text} with the top of its digits at {@code top}: a glyph stands on Minecraft's line, 7 down. */
    static void draw(GuiGraphics graphics, Font font, String text, int x, int top, int color) {
        graphics.drawString(font, small(text), x, top - (7 - HEIGHT), color, true);
    }

    /** Whole numbers as such, others to one place. */
    static String number(float value) {
        float rounded = Math.round(value * 10f) / 10f;
        return rounded == Math.rint(rounded)
                ? Integer.toString((int) rounded)
                : String.format(Locale.ROOT, "%.1f", rounded);
    }

    static String fraction(BarTrack bar) {
        return number(bar.value()) + "/" + number(bar.max());
    }
}

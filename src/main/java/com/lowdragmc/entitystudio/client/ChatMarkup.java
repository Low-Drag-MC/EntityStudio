package com.lowdragmc.entitystudio.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * Chat lines with their keywords picked out, written inline: {@code {c:/es spawn x}} is a command, copied on click
 * the way vanilla's {@code /seed} is (shift-click puts it in the chat box); {@code {k:F5}} a key or button;
 * {@code {n:Physics Assets}} something to find by name — an asset, a panel, a setting. No nesting. A line starting
 * with {@code ⚠} is a caution and is drawn in its own colour.
 */
public final class ChatMarkup {

    public static final ChatFormatting KEY = ChatFormatting.YELLOW;
    public static final ChatFormatting NAME = ChatFormatting.AQUA;
    public static final ChatFormatting CAUTION = ChatFormatting.GOLD;

    private ChatMarkup() {}

    public static MutableComponent line(String markup) {
        MutableComponent line = parse(markup);
        return markup.startsWith("⚠") ? line.withStyle(CAUTION) : line;
    }

    static MutableComponent parse(String markup) {
        MutableComponent line = Component.empty();
        StringBuilder plain = new StringBuilder();
        int at = 0;
        while (at < markup.length()) {
            int close = markup.indexOf('}', at);
            Component word = markup.charAt(at) == '{' && close > at + 3 && markup.charAt(at + 2) == ':'
                    ? word(markup.charAt(at + 1), markup.substring(at + 3, close))
                    : null;
            if (word == null) {
                plain.append(markup.charAt(at++));
                continue;
            }
            if (!plain.isEmpty()) {
                line.append(plain.toString());
                plain.setLength(0);
            }
            line.append(word);
            at = close + 1;
        }
        if (!plain.isEmpty()) {
            line.append(plain.toString());
        }
        return line;
    }

    @Nullable
    private static Component word(char tag, String text) {
        return switch (tag) {
            case 'c' -> ComponentUtils.copyOnClickText(text);
            case 'k' -> Component.literal(text).withStyle(KEY);
            case 'n' -> Component.literal(text).withStyle(NAME);
            default -> null;
        };
    }
}

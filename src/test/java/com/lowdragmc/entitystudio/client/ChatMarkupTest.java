package com.lowdragmc.entitystudio.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/**
 * The example command's lines: each keyword is coloured, the rest is as written. A command's click is
 * {@code ChatMarkupGameTest}'s: its hover text needs the game's registries.
 */
class ChatMarkupTest {

    @Test
    void keysAndNamesHaveTheirColoursAndTheTextBetweenNone() {
        Map<String, TextColor> pieces = pieces(ChatMarkup.line("press {k:F5}, then open {n:Physics Assets}{k:Alt+I}"));
        assertEquals(List.of("press ", "F5", ", then open ", "Physics Assets", "Alt+I"), List.copyOf(pieces.keySet()));
        assertNull(pieces.get("press "));
        assertEquals(TextColor.fromLegacyFormat(ChatMarkup.KEY), pieces.get("F5"));
        assertNull(pieces.get(", then open "));
        assertEquals(TextColor.fromLegacyFormat(ChatMarkup.NAME), pieces.get("Physics Assets"));
        assertEquals(TextColor.fromLegacyFormat(ChatMarkup.KEY), pieces.get("Alt+I"));
    }

    @Test
    void aCautionIsDrawnInItsColourAndItsKeywordsInTheirs() {
        Component caution = ChatMarkup.line("⚠ press {k:F5} back");
        assertEquals(
                TextColor.fromLegacyFormat(ChatMarkup.CAUTION),
                caution.getStyle().getColor());
        assertEquals(TextColor.fromLegacyFormat(ChatMarkup.KEY), pieces(caution).get("F5"));
        assertNull(ChatMarkup.line("press {k:F5} back").getStyle().getColor());
    }

    @Test
    void whatIsNotMarkupIsLeftAsWritten() {
        for (String text : List.of(
                "reads [waiting] and {x:nothing}", "a {k:never closed", "{}", "{k:}", "{k", "}{n", "{kk:F5}", "")) {
            Component line = ChatMarkup.line(text);
            assertEquals(text, line.getString(), text);
            all(line).forEach(c -> assertNull(c.getStyle().getColor(), text));
        }
    }

    private static Map<String, TextColor> pieces(Component line) {
        Map<String, TextColor> pieces = new LinkedHashMap<>();
        for (Component c : all(line)) {
            if (c.getContents() instanceof PlainTextContents plain
                    && !plain.text().isEmpty()) {
                pieces.put(plain.text(), c.getStyle().getColor());
            }
        }
        return pieces;
    }

    private static List<Component> all(Component root) {
        List<Component> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(Component component, List<Component> found) {
        found.add(component);
        if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component inner) {
                    collect(inner, found);
                }
            }
        }
        component.getSiblings().forEach(sibling -> collect(sibling, found));
    }
}

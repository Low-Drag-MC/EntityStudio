package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * No emoji in the text an author reads: a warning in a tooltip says so in words ({@code Note:}, {@code Important:}).
 * Arrows and shapes are typography, not emoji, and stay allowed.
 */
class LangNoEmojiTest {

    @Test
    void noLanguageCarriesAnEmoji() throws IOException {
        List<String> found = new ArrayList<>();
        for (String lang : List.of("en_us", "zh_cn")) {
            try (InputStream in = LangNoEmojiTest.class.getResourceAsStream("/assets/es/lang/" + lang + ".json")) {
                assertTrue(in != null, "no " + lang + ".json on the test classpath");
                JsonObject entries = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                entries.entrySet().forEach(entry -> {
                    if (entry.getValue().getAsString().codePoints().anyMatch(LangNoEmojiTest::isEmoji)) {
                        found.add(lang + ": " + entry.getKey());
                    }
                });
            }
        }
        assertTrue(found.isEmpty(), "entries with an emoji: " + found);
    }

    private static boolean isEmoji(int codePoint) {
        return (codePoint >= 0x2600 && codePoint <= 0x27BF) // miscellaneous symbols and dingbats: the warning sign
                || (codePoint >= 0x23E9 && codePoint <= 0x23FA) // the media buttons: pause, fast-forward
                || (codePoint >= 0x1F000 && codePoint <= 0x1FAFF)
                || codePoint == 0x2B50 // the star
                || codePoint == 0xFE0F; // asks for the emoji form of whatever precedes it
    }
}

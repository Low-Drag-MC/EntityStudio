package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>A translation takes what its English takes.</b> Minecraft formats a translated line with the arguments the code
 * hands the English one ({@code TranslatableContents}); a translation that drops a {@code %s} loses a value, and one
 * that adds one draws the raw key — at whoever reads that line, and in no log.
 *
 * <p>Against the en_us.json the jar carries, which is the hand-written one with the script members' English merged in
 * ({@code gradle/lang.gradle}), so a member's translated line is held to its javadoc's. What is missing or out of date
 * is {@code ./gradlew langReport}'s to say: a translation behind its English is ordinary, a broken one is not.
 */
class TranslationTest {

    /** {@code TranslatableContents.FORMAT_PATTERN}. */
    private static final Pattern FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");

    private static final Path LANG_DIR = Path.of("src/main/resources/assets/entitystudio/lang");

    @Test
    void everyTranslationTakesTheArgumentsItsEnglishTakes() throws IOException {
        JsonObject english = read(TranslationTest.class.getResourceAsStream("/assets/entitystudio/lang/en_us.json"));
        assertTrue(
                english.keySet().stream().anyMatch(key -> key.startsWith("es.member.")),
                "the English on the classpath is the jar's, with the script members' in it");
        List<String> problems = new ArrayList<>();
        List<Path> translations;
        try (Stream<Path> files = Files.list(LANG_DIR)) {
            translations = files.filter(file -> file.toString().endsWith(".json"))
                    .filter(file -> !file.getFileName().toString().equals("en_us.json"))
                    .toList();
        }
        for (Path file : translations) {
            JsonObject translation;
            try (InputStream in = Files.newInputStream(file)) {
                translation = read(in);
            }
            for (String key : translation.keySet()) {
                String text = translation.get(key).getAsString();
                if (text.isBlank()) {
                    problems.add(file.getFileName() + ": " + key + " is blank, which draws nothing where it is used");
                    continue;
                }
                if (english.has(key)) {
                    List<String> want = arguments(english.get(key).getAsString());
                    List<String> got = arguments(text);
                    if (!want.equals(got)) {
                        problems.add(file.getFileName() + ": " + key + " takes " + got + ", its English " + want);
                    }
                }
            }
        }
        assertEquals(List.of(), problems);
    }

    /** The rule itself: %s in turn, %n$s by number, %% none — and order is the translation's to choose. */
    @Test
    void argumentsAreCountedTheWayMinecraftHandsThemOut() {
        assertEquals(List.of("0:s", "1:s"), arguments("%s of %s"));
        assertEquals(arguments("%1$s of %2$s"), arguments("%2$s 的 %1$s"));
        assertEquals(List.of("0:s"), arguments("100%% %s"));
        assertTrue(!arguments("%s").equals(arguments("%s %s")));
    }

    private static List<String> arguments(String text) {
        List<String> taken = new ArrayList<>();
        int next = 0;
        Matcher matcher = FORMAT.matcher(text);
        while (matcher.find()) {
            if ("%".equals(matcher.group(2))) {
                continue;
            }
            int index = matcher.group(1) != null ? Integer.parseInt(matcher.group(1)) - 1 : next++;
            taken.add(index + ":" + matcher.group(2));
        }
        taken.sort(null);
        return taken;
    }

    private static JsonObject read(InputStream in) throws IOException {
        assertNotNull(in);
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}

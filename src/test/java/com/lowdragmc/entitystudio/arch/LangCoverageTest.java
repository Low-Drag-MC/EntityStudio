package com.lowdragmc.entitystudio.arch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Everything an author reads has a name.</b>
 *
 * <p>⚠️ <b>A missing key does not throw, it renders.</b> Minecraft draws an unresolved translation
 * key verbatim, so a node with no lang entry appears in the library as {@code es_set_custom_flag}
 * and a field appears in the Inspector as {@code es.input.dead_zone_upper}. Nothing logs, no test
 * fails, and the feature is finished as far as any other check can tell — it is simply unusable by
 * anybody who did not write it.
 *
 * <p>That is how thirty-eight nodes and forty-six fields shipped unnamed: each was added by
 * somebody who knew what it was.
 *
 * <p><b>What is asserted:</b> every {@code @NodeAttribute(name=…)}, every
 * {@code @Configurable(name=…)} and every {@code tips=…} in the mod resolves against our lang file
 * or LDLib2's. Both are searched because reusing an upstream key is correct where the concept is
 * upstream's — the transform rows do it deliberately, so that a position field is labelled
 * identically wherever it appears.
 */
class LangCoverageTest {

    /** Where a translation key can legitimately come from. */
    private static final List<String> LANG_RESOURCES = List.of(
            "/assets/entitystudio/lang/en_us.json",
            "/assets/ldlib2/lang/en_us.json");

    private static final List<Pattern> DECLARATIONS = List.of(
            Pattern.compile("@NodeAttribute\\(\\s*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("@Configurable\\([^)]*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("tips\\s*=\\s*\"([^\"]+)\""));

    @Test
    void everythingAnAuthorReadsHasAName() throws Exception {
        Set<String> known = loadKeys();
        assertFalse(known.isEmpty(), "no lang file was readable, so this would assert nothing");

        List<String> missing = new ArrayList<>();
        for (Path file : sources()) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (Pattern pattern : DECLARATIONS) {
                Matcher matcher = pattern.matcher(source);
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (!known.contains(key)) {
                        missing.add(key + "  (" + file.getFileName() + ")");
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), missing.size()
                + " translation keys are named in code and defined nowhere, so they will be drawn "
                + "to the author as their own key: " + String.join(", ", missing));
    }

    /**
     * ⚠️ Read from the <b>classpath</b>, not from {@code src/main/resources}, so LDLib2's file is
     * found the same way the game finds it and a key we rely on upstream is not mistaken for one we
     * forgot.
     */
    private static Set<String> loadKeys() throws IOException {
        Set<String> keys = new HashSet<>();
        for (String resource : LANG_RESOURCES) {
            try (var stream = LangCoverageTest.class.getResourceAsStream(resource)) {
                if (stream == null) {
                    continue;
                }
                try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                    keys.addAll(json.keySet());
                }
            }
        }
        return keys;
    }

    /**
     * Every source file of the mod.
     *
     * <p>Walked from the working directory rather than from the compiled classes, because what is
     * being checked is a string in an annotation and the annotation's own retention is irrelevant.
     */
    private static List<Path> sources() throws IOException, URISyntaxException {
        Path root = Path.of("src/main/java/com/lowdragmc/entitystudio");
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java")).toList();
        }
    }
}

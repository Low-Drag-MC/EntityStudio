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
            Pattern.compile("tips\\s*=\\s*\"([^\"]+)\""),
            // ⚠️ A row built in code is exactly as visible to an author as one built by an
            // annotation, and this test used to cover only the annotations. The four keys that
            // slipped through were the key-source dropdown and its three entries — the one row in
            // the project where a key is actually chosen, which would have read "es.input.key_kind"
            // with three options called "vanilla", "raw" and "axis".
            Pattern.compile("new \\w*Configurator\\w*(?:<[^>]*>)?\\(\\s*\"([^\"]+)\""),
            Pattern.compile("new ConfiguratorGroup\\(\\s*\"([^\"]+)\""),
            Pattern.compile("InspectorFields\\.assetRef\\(\\s*\"([^\"]+)\""),
            // A button's label is exactly as author-visible as a configurator's name, and the
            // toolbar of every document editor here is built this way — none of it was covered.
            Pattern.compile("setText\\(\\s*\"([^\"]+)\""));

    /**
     * What a translation key looks like, so that a constructor taking a plain display string is not
     * reported as a missing key. {@code new Label("Material ")} is text; {@code "es.input.key"} is a
     * key. Lower case, dotted, no spaces.
     */
    private static final Pattern LOOKS_LIKE_A_KEY =
            Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+");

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
                    if (LOOKS_LIKE_A_KEY.matcher(key).matches() && !known.contains(key)) {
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
     * The keys an enum carries as constructor arguments, which no pattern above can see.
     *
     * <p>Asserted by asking the enum rather than by reading the file: {@code KeyKind} is what the
     * key-source dropdown offers, and its three entries are the difference between a binding the
     * player can rebind and one they cannot — a row that reads "raw" and "vanilla" does not say
     * that, and neither does one that reads its own key.
     */
    @Test
    void theKeyKindsAreNamed() throws Exception {
        Set<String> known = loadKeys();
        List<String> missing = new ArrayList<>();
        for (com.lowdragmc.entitystudio.runtime.input.KeyKind kind
                : com.lowdragmc.entitystudio.runtime.input.KeyKind.values()) {
            if (!known.contains(kind.translationKey())) {
                missing.add(kind + " -> " + kind.translationKey());
            }
        }
        assertTrue(missing.isEmpty(),
                "the key-source dropdown would show these as their own keys: " + missing);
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

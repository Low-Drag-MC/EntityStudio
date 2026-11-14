package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import org.junit.jupiter.api.Test;

/**
 * Everything an author reads has a name.
 *
 * <p>A missing key does not throw, it renders: Minecraft draws an unresolved key verbatim, so a node with no lang
 * entry appears in the library as {@code es_set_movement_input} and a field in the Inspector as
 * {@code es.input.dead_zone_upper}. Nothing logs and no other check fails. That is how thirty-eight nodes and
 * forty-six fields once shipped unnamed.
 *
 * <p>Asserted: every {@code @NodeAttribute(name=…)}, {@code @Configurable(name=…)} and {@code tips=…} in the mod
 * resolves against our lang file or LDLib2's. Both are searched because reusing an upstream key is correct where the
 * concept is upstream's — the transform rows do it so a position field is labelled identically everywhere.
 */
class LangCoverageTest {

    /** Where a translation key can legitimately come from. */
    private static final List<String> LANG_RESOURCES =
            List.of("/assets/entitystudio/lang/en_us.json", "/assets/ldlib2/lang/en_us.json");

    /**
     * Declarations whose captured string is always a translation key, whatever it looks like.
     *
     * <p>Not filtered by {@link #LOOKS_LIKE_A_KEY}: they used to be, and that silently excluded every node in the
     * mod. A node id ({@code es_add_control_rotation}) has no dot and that pattern requires one, so every
     * {@code @NodeAttribute} capture was thrown away before it was looked up — found by deleting a node's lang entry
     * and watching this stay green.
     */
    private static final List<Pattern> ALWAYS_A_KEY = List.of(
            Pattern.compile("@NodeAttribute\\(\\s*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("@Configurable\\([^)]*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("@ExposeOnSpawn\\(\\s*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("tips\\s*=\\s*\"([^\"]+)\""));

    /**
     * Declarations whose captured string may be a plain display string, so it is filtered by shape.
     *
     * <p>A row built in code is as visible to an author as one built by an annotation; when only annotations were
     * covered, the key-source dropdown and its three entries slipped through. A button label is as visible as a
     * configurator name, and every document editor's toolbar is built with {@code setText}.
     */
    private static final List<Pattern> MAYBE_A_KEY = List.of(
            Pattern.compile("new \\w*Configurator\\w*(?:<[^>]*>)?\\(\\s*\"([^\"]+)\""),
            Pattern.compile("new ConfiguratorGroup\\(\\s*\"([^\"]+)\""),
            Pattern.compile("setText\\(\\s*\"([^\"]+)\""),
            // Here rather than above because it takes either: a component's @ESAssetRef row passes a key, and
            // MeshRendererBase passes "Material " + slot, a per-slot label no single key could name. That row is
            // therefore hard-coded English — a real gap, separate from this test's.
            Pattern.compile("InspectorFields\\.assetRef\\(\\s*\"([^\"]+)\""));

    /**
     * What a translation key looks like (lower case, dotted, no spaces), so a constructor taking display text
     * ({@code new Label("Material ")}) is not reported as a missing key.
     *
     * <p>Only ever applied to {@link #MAYBE_A_KEY}. Applied to a declaration that is a key by construction, it
     * stops reporting keys that happen not to be dotted, which is how every node escaped.
     */
    private static final Pattern LOOKS_LIKE_A_KEY = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+");

    @Test
    void everythingAnAuthorReadsHasAName() throws Exception {
        Set<String> known = loadKeys();
        assertFalse(known.isEmpty(), "no lang file was readable, so this would assert nothing");

        List<String> missing = new ArrayList<>();
        for (Path file : sources()) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            collect(source, file, ALWAYS_A_KEY, false, known, missing);
            collect(source, file, MAYBE_A_KEY, true, known, missing);
        }
        assertTrue(
                missing.isEmpty(),
                missing.size()
                        + " translation keys are named in code and defined nowhere, so they will be drawn "
                        + "to the author as their own key: " + String.join(", ", missing));
    }

    /** @param filterByShape whether a capture that does not look like a key is skipped */
    private static void collect(
            String source,
            Path file,
            List<Pattern> patterns,
            boolean filterByShape,
            Set<String> known,
            List<String> missing) {
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(source);
            while (matcher.find()) {
                String key = matcher.group(1);
                if (filterByShape && !LOOKS_LIKE_A_KEY.matcher(key).matches()) {
                    continue;
                }
                if (!known.contains(key)) {
                    missing.add(key + "  (" + file.getFileName() + ")");
                }
            }
        }
    }
    /** Anything shaped like one of our own keys: {@code es.} then dotted lower-case segments. */
    private static final Pattern OUR_KEY = Pattern.compile("\"(es\\.[a-z0-9_]+(?:\\.[a-z0-9_]+)+)\"");
    /** An element id happens to be spelled the same way and is not shown to anybody. */
    private static final Pattern AN_ELEMENT_ID = Pattern.compile("setId\\(\\s*\"[^\"]*\"\\s*\\)");

    /**
     * Every key-shaped literal in the mod resolves, whatever syntax it was written in.
     *
     * <p>Replaces a test that named one enum by hand ({@code KeyKind}); it had gone stale — the three
     * {@code BlendProfileMode} entries are constructor arguments too, and the skeleton editor's Mode dropdown drew
     * all three as their own keys with every other check green.
     *
     * <p>Two exclusions, both because the spelling is coincidental: {@code setId("es.clip.timeline.split")} is an
     * element id seen by tests and nobody else; the autotest harnesses' {@code ctx.put("es.mp.kb.push_speed", …)}
     * scratch keys are just strings. Nothing in either is drawn to an author.
     */
    @Test
    void everyKeyShapedLiteralResolvesHoweverItWasWritten() throws Exception {
        Set<String> known = loadKeys();
        assertFalse(known.isEmpty(), "no lang file was readable, so this would assert nothing");

        List<String> missing = new ArrayList<>();
        for (Path file : sources()) {
            String path = file.toString().replace('\\', '/');
            if (path.contains("/client/uitest/") || path.contains("/test/mptest/")) {
                continue;
            }
            String source = AN_ELEMENT_ID
                    .matcher(Files.readString(file, StandardCharsets.UTF_8))
                    .replaceAll("setId()");
            Matcher matcher = OUR_KEY.matcher(source);
            while (matcher.find()) {
                if (!known.contains(matcher.group(1))) {
                    missing.add(matcher.group(1) + "  (" + file.getFileName() + ")");
                }
            }
        }
        assertTrue(
                missing.isEmpty(),
                missing.size()
                        + " key-shaped literals resolve to nothing, so they will be drawn to the author as "
                        + "their own key: " + String.join(", ", missing));
    }

    /**
     * Read from the classpath, not {@code src/main/resources}, so LDLib2's file is found the way the game finds it
     * and a key we rely on upstream is not mistaken for one we forgot.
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
     * Every source file of the mod, walked from the working directory rather than the compiled classes: what is
     * checked is a string in an annotation, whatever the annotation's retention.
     *
     * <p>Run from anywhere else it finds nothing, and both tests would pass having read no code, so that fails.
     */
    private static List<Path> sources() throws IOException, URISyntaxException {
        Path root = Path.of("src/main/java/com/lowdragmc/entitystudio");
        assertTrue(
                Files.isDirectory(root),
                "no sources under " + root.toAbsolutePath() + ": run from the project directory");
        try (Stream<Path> files = Files.walk(root)) {
            List<Path> found =
                    files.filter(path -> path.toString().endsWith(".java")).toList();
            assertFalse(found.isEmpty(), "no .java files under " + root.toAbsolutePath());
            return found;
        }
    }
}

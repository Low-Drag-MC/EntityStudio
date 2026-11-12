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
 * <b>Everything an author reads has a name.</b>
 *
 * <p>⚠️ <b>A missing key does not throw, it renders.</b> Minecraft draws an unresolved translation
 * key verbatim, so a node with no lang entry appears in the library as {@code es_set_movement_input}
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
    private static final List<String> LANG_RESOURCES =
            List.of("/assets/entitystudio/lang/en_us.json", "/assets/ldlib2/lang/en_us.json");

    /**
     * Declarations whose captured string is <b>always</b> a translation key, whatever it looks like.
     *
     * <p>⚠️⚠️ <b>These used to be filtered by {@link #LOOKS_LIKE_A_KEY} along with everything else,
     * and that silently excluded every node in the mod.</b> A node id is {@code es_add_control_rotation}
     * — one word, <b>no dot</b> — and that pattern requires a dot, so {@code @NodeAttribute} matched,
     * produced a capture, and was thrown away before it was ever looked up. This class's own comment
     * claimed to assert them, and the example it gave of the failure it prevents
     * (a node id drawn verbatim in the node library) is precisely the case it could
     * not see.
     *
     * <p>Found by deleting a node's lang entry during a rename and watching this stay green.
     */
    private static final List<Pattern> ALWAYS_A_KEY = List.of(
            Pattern.compile("@NodeAttribute\\(\\s*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("@Configurable\\([^)]*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("@ExposeOnSpawn\\(\\s*name\\s*=\\s*\"([^\"]+)\""),
            Pattern.compile("tips\\s*=\\s*\"([^\"]+)\""));

    /**
     * Declarations whose captured string <b>may</b> be a plain display string, so it is filtered by
     * shape.
     *
     * <p>⚠️ A row built in code is exactly as visible to an author as one built by an annotation,
     * and this test used to cover only the annotations. The four keys that slipped through were the
     * key-source dropdown and its three entries — the one row in the project where a key is actually
     * chosen, which would have read "es.input.key_kind" with three options called "vanilla", "raw"
     * and "axis". A button's label is likewise as author-visible as a configurator's name, and the
     * toolbar of every document editor here is built with {@code setText}.
     */
    private static final List<Pattern> MAYBE_A_KEY = List.of(
            Pattern.compile("new \\w*Configurator\\w*(?:<[^>]*>)?\\(\\s*\"([^\"]+)\""),
            Pattern.compile("new ConfiguratorGroup\\(\\s*\"([^\"]+)\""),
            Pattern.compile("setText\\(\\s*\"([^\"]+)\""),
            // ⚠️ Here rather than above because this one takes either: a component's @ESAssetRef row
            // passes a key, and MeshRendererBase passes "Material " + slot — a label built per
            // material slot, which no single key could name. That row is therefore hard-coded
            // English, which is a real gap and a separate one from this test's.
            Pattern.compile("InspectorFields\\.assetRef\\(\\s*\"([^\"]+)\""));

    /**
     * What a translation key looks like, so that a constructor taking a plain display string is not
     * reported as a missing key. {@code new Label("Material ")} is text; {@code "es.input.key"} is a
     * key. Lower case, dotted, no spaces.
     *
     * <p>⚠️ Only ever applied to {@link #MAYBE_A_KEY}. Applying it to a declaration that is a key by
     * construction turns the heuristic from "do not report display text" into "do not report keys
     * that happen not to be dotted", which is how every node escaped.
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
     * <b>Every key-shaped literal in the mod resolves</b> — whatever syntax it was written in.
     *
     * <p>⚠️ This replaces a test that named one enum by hand ({@code KeyKind}), which is the same
     * hand-kept list this file's own comments warn about twice. It had already gone stale: the three
     * {@code BlendProfileMode} entries are constructor arguments too, and the Mode dropdown in the
     * skeleton editor drew all three as their own keys with every other check green.
     *
     * <p>Two exclusions, both because the spelling is coincidental rather than the meaning:
     * <ul>
     *   <li>{@code setId("es.clip.timeline.split")} — an element id, seen by tests and by nobody;</li>
     *   <li>the autotest harnesses, whose {@code ctx.put("es.mp.kb.push_speed", …)} scratch keys are
     *       also just strings. Nothing in either package is drawn to an author.</li>
     * </ul>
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

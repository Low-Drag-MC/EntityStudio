package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
 * <b>A tooltip that was written must be shown.</b>
 *
 * <h2>⚠️⚠️⚠️ The defect this exists for</h2>
 *
 * <p>Reported from the editor: <i>"shared settings 里面的字段都没有 tips"</i>. Every one of those
 * tooltips had been written — the {@code en_us.json} entries were all there, carefully worded, some
 * of them explaining the only non-obvious thing about the field — and <b>not one of the
 * {@code @Configurable} annotations referenced them</b>. Twenty-six fields across the movement
 * modes, the transitions, the mover itself and two more elsewhere.
 *
 * <p>Nothing could have caught it. {@code LangCoverageTest} asks the opposite question — that every
 * key an annotation names exists — so a key nothing names is invisible to it, and text with no
 * reader looks exactly like text with a reader in every test and every diff. The only symptom is an
 * Inspector row with no tooltip, which reads as "nobody wrote one".
 *
 * <p>So this asks the question from the other end: <b>if the lang file has a tooltip for a
 * configurable's name, the annotation has to point at it.</b>
 */
class ConfigurableTipsTest {

    /** {@code @Configurable(name = "x.y")} — the whole annotation, so its {@code tips} is visible. */
    private static final Pattern CONFIGURABLE =
            Pattern.compile("@Configurable\\(\\s*name\\s*=\\s*\"([^\"]+)\"([^)]*)\\)", Pattern.DOTALL);

    @Test
    void everyTooltipThatWasWrittenIsPointedAt() throws IOException {
        String lang = Files.readString(
                Path.of("src/main/resources/assets/entitystudio/lang/en_us.json"), StandardCharsets.UTF_8);

        List<String> orphans = new ArrayList<>();
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source : sources.filter(ConfigurableTipsTest::isAuthored).toList()) {
                String text = Files.readString(source, StandardCharsets.UTF_8);
                Matcher configurable = CONFIGURABLE.matcher(text);
                while (configurable.find()) {
                    String name = configurable.group(1);
                    String rest = configurable.group(2);
                    if (rest.contains("tips")) {
                        continue; // it points somewhere; LangCoverageTest checks where
                    }
                    for (String suffix : new String[] {".tips", ".tip"}) {
                        if (lang.contains('"' + name + suffix + '"')) {
                            orphans.add(source.getFileName() + ": " + name + " has " + name + suffix
                                    + " in en_us.json and does not use it");
                        }
                    }
                }
            }
        }

        assertTrue(
                orphans.isEmpty(),
                orphans.size()
                        + " tooltip(s) written and never shown — add tips = \"<name>.tips\" to the "
                        + "@Configurable, or delete the text if it is not wanted:\n"
                        + String.join("\n", orphans));
    }

    /**
     * A source whose {@code @Configurable}s are an author's rows.
     *
     * <p>⚠️ The harnesses under {@code test/} are excluded, and the reason is on the annotation that
     * made it necessary: {@code AnimNotifyGameTest} declares {@code @Configurable(name =
     * "es.notify.name")} with the comment <i>"any existing key: the lang guard scans this file
     * too"</i>. It is <b>borrowing</b> a key to satisfy a different guard, not declaring a row
     * anybody sees, so a tooltip it does not point at is not a tooltip going unshown. The same
     * exclusion {@code VisualOffsetIsAppliedOnceTest} needed, for the same reason: a fixture that
     * mentions a thing is not a consumer of it.
     */
    private static boolean isAuthored(Path source) {
        String path = source.toString().replace('\\', '/');
        return path.endsWith(".java") && !path.contains("/test/");
    }

    /** ⚠️ The scan has to find something, or a guard that checks nothing passes forever. */
    @Test
    void theScanReachesTheAnnotations() throws IOException {
        int found = 0;
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source : sources.filter(ConfigurableTipsTest::isAuthored).toList()) {
                Matcher configurable = CONFIGURABLE.matcher(Files.readString(source, StandardCharsets.UTF_8));
                while (configurable.find()) {
                    found++;
                }
            }
        }
        assertFalse(
                found < 100,
                "only " + found + " @Configurable annotations found — the scan is "
                        + "broken, and this file would pass on an empty repository");
    }
}

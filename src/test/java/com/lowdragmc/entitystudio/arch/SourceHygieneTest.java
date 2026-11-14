package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * No source file may contain a raw NUL byte.
 *
 * <p>A {@code "\0"} typed into a string literal as the character itself compiles and runs like the escape, and
 * makes the file binary to git: no diff, no {@code add -p}, no hunk-level blame, a merge that cannot be resolved by
 * hand. It happened three times here, once in production code, each noticed only commits later.
 *
 * <p>Checked: the text this project reviews by diff under {@code src} and {@code tools} — Java, JSON, the tools'
 * Python and the other text formats {@link #isText} lists.
 */
class SourceHygieneTest {

    private static final List<Path> ROOTS = List.of(Path.of("src"), Path.of("tools"));

    @Test
    void noSourceFileContainsANulByte() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path root : ROOTS) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(Files::isRegularFile)
                        .filter(SourceHygieneTest::isText)
                        .forEach(file -> {
                            try {
                                byte[] bytes = Files.readAllBytes(file);
                                for (int i = 0; i < bytes.length; i++) {
                                    if (bytes[i] == 0) {
                                        offenders.add(file + " (byte " + i + ")");
                                        break;
                                    }
                                }
                            } catch (IOException e) {
                                offenders.add(file + " (unreadable: " + e.getMessage() + ")");
                            }
                        });
            }
        }
        assertTrue(
                offenders.isEmpty(),
                "raw NUL bytes make git treat a source file as binary — write \"\\0\" as "
                        + "an escape, not as the character:\n  " + String.join("\n  ", offenders));
    }

    private static boolean isText(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".java")
                || name.endsWith(".json")
                || name.endsWith(".py")
                || name.endsWith(".md")
                || name.endsWith(".lss")
                || name.endsWith(".toml")
                || name.endsWith(".mcmeta");
    }
}

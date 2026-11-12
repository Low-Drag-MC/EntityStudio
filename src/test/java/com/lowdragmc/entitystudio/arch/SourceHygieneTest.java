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
 * <b>No source file may contain a raw NUL byte.</b>
 *
 * <p>A {@code "\0"} typed into a string literal as the character itself, rather than as the
 * two-character escape, compiles and runs exactly like the escape — and turns the file into a
 * <i>binary</i> in git's eyes: no diff, no {@code add -p}, no hunk-level blame, a merge that cannot
 * be resolved by hand. This repository has done it three times, the last one in production code
 * ({@code PlayPhotonFxNotify}), each time noticed only weeks or commits later. A test is cheaper than
 * a fourth time.
 *
 * <p>Java, JSON and the mutation tools' Python are checked: all three are text this project reviews
 * by diff.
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

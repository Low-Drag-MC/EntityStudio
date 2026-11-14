package com.lowdragmc.entitystudio.client.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The correction offset is applied in exactly one place. Guards both halves of a bug that was live for months and
 * presented as neither.
 *
 * <p>Too few: it used to be applied by {@code StudioEntityRenderer} alone, so a prefab on a player and a mover lent
 * to a vanilla mob had vanilla's own smoothing removed (the mixins cancel {@code lerpTo}) and nothing put back. Every
 * packet landed as a hard jump, reported as "every remote mover stutters" — which looked like a movement bug.
 *
 * <p>Too many: now that it is applied to the position every renderer is handed, a renderer that also applies it
 * would offset a body twice. That overshoots and springs back, reading as "the smoothing is broken" — the harder of
 * the two to diagnose, and the one a person would hit while fixing the first.
 *
 * <p>A source scan because the behaviour is a rendered pixel on a client, and what goes wrong is an extra caller
 * appearing — a question about the source, the same shape as {@code MoveStateBlocksBootstrapTest}.
 */
class VisualOffsetIsAppliedOnceTest {

    /** The one place allowed to read it, which is what every renderer goes through. */
    private static final String THE_ONE_CALLER = "MoverVisualOffset.java";

    private static List<Path> sourcesCalling(String call) throws IOException {
        Path root = Path.of("src/main/java");
        assertTrue(Files.isDirectory(root), "run from the module root; no " + root);
        List<Path> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String path = file.toString().replace('\\', '/');
                // Tests read it too, rightly: asserting what the offset is worth is not applying it. This is about
                // the draw path. (GameTests live under src/main here, so they are excluded by path.)
                if (path.contains("/test/gametest/") || path.contains("/test/mptest/")) {
                    continue;
                }
                // the declaration itself is not a call
                if (file.endsWith("MovementComponent.java")) {
                    continue;
                }
                if (Files.readString(file).contains(call)) {
                    found.add(file);
                }
            }
        }
        return found;
    }

    /**
     * One caller, and it is the shared one. A second name in this list is either a renderer that
     * has started double-applying it, or a new path that should have gone through
     * {@link MoverVisualOffset} instead.
     */
    @Test
    void onlyTheSharedHelperReadsTheOffset() throws IOException {
        List<Path> callers = sourcesCalling("visualOffset(");
        List<String> names =
                callers.stream().map(p -> p.getFileName().toString()).sorted().toList();
        assertEquals(
                List.of(THE_ONE_CALLER),
                names,
                () -> "visualOffset() should be read in one place and read there by every renderer; "
                        + "found " + names + ". A renderer applying it itself offsets that body "
                        + "twice — it overshoots and springs back.");
    }

    /**
     * And the helper is actually reached from the render path. Without this the test above is satisfied by nobody
     * applying the offset at all — the original bug.
     */
    @Test
    void andTheRenderPathReachesIt() throws IOException {
        List<Path> users = sourcesCalling("MoverVisualOffset.of(");
        List<String> names =
                users.stream().map(p -> p.getFileName().toString()).sorted().toList();
        assertTrue(
                names.contains("EntityRenderDispatcherMixin.java"),
                () -> "the mixin that offsets every drawn entity should be the caller; found " + names);
    }
}

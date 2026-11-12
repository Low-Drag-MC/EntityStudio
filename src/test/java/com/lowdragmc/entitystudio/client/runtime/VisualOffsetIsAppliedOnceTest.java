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
 * <b>The correction offset is applied in exactly one place.</b>
 *
 * <p>This guards both halves of a bug that was live for months and presented as neither of them.
 *
 * <p><b>Too few:</b> it used to be applied by {@code StudioEntityRenderer} alone, so a prefab on a
 * player and a mover lent to a vanilla mob had vanilla's own smoothing removed ({@code EntityMixin}
 * cancels {@code lerpTo}) and nothing put back. Every packet landed as a hard jump, and it was
 * reported as "every remote mover stutters, montage or layered move" — a movement bug, which it was
 * not.
 *
 * <p><b>Too many:</b> now that it is applied to the position every renderer is handed, a renderer
 * that also applies it would offset a body twice. That overshoots and springs back, which reads as
 * "the smoothing is broken" rather than as "something is doing this twice" — the harder of the two
 * to diagnose, and the one a person would hit while trying to fix the first.
 *
 * <p>⚠️ A source scan rather than a behavioural test because the behaviour is a rendered pixel on a
 * client, and what actually goes wrong is an <b>extra caller</b> appearing. That is a question about
 * the source, so it is asked of the source — the same shape as
 * {@code MoveStateBlocksBootstrapTest}, which reads compiled classes for the same kind of reason.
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
                // ⚠️ Tests read it too, and they are right to — asserting what the offset is worth
                // is not applying it. This is about the DRAW path, so that is what it looks at.
                // (This module keeps its GameTests under src/main, so they need excluding by path.)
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
     * ⭐ One caller, and it is the shared one. A second name in this list is either a renderer that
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
     * ⚠️ And the helper is actually reached from the render path. Without this the test above is
     * satisfied by nobody applying the offset at all, which is the original bug wearing the fix's
     * clothes.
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

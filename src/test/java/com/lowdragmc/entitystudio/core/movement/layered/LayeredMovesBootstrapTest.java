package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>Every kind of layered move must be registered before a packet can arrive, and the list that
 * does it must be complete.</b>
 *
 * <p>⚠️ The bug this exists for was found by a multi-process run and is worth stating in full,
 * because nothing about it is visible from one process. A layered move travels as an <b>index into
 * the registered list</b>, and registration happened as a side effect of a type's class being
 * loaded. A dedicated server that had pushed a player had loaded {@code LinearVelocityMove}; the
 * client had not — so the client's registry was empty, {@code byIndex(0)} answered null, and
 * {@link LayeredMoveGroup#read} treated every incoming move as "a kind this build does not have"
 * and discarded it. The server logged corrections carrying one move for two seconds and the client
 * decoded every one of them as none. Nothing threw.
 *
 * <p>{@link LayeredMoves#bootstrap()} fixes it by registering eagerly at common setup. This test
 * covers the half a fix like that always leaves behind: <b>somebody adds a second kind and forgets
 * to list it</b>, which brings the silent failure straight back.
 */
class LayeredMovesBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        LayeredMoves.bootstrap();
        int after = LayeredMoves.sorted().size();
        assertFalse(LayeredMoves.bootstrapped().isEmpty(), "bootstrap must register something");

        LayeredMoves.bootstrap();
        assertEquals(after, LayeredMoves.sorted().size(), "and running twice must not duplicate");
    }

    /** The wire form is an index, so it has to survive the round trip on a registry both ends share. */
    @Test
    void everyRegisteredKindRoundTripsThroughItsWireIndex() {
        LayeredMoves.bootstrap();
        for (LayeredMoveType<?> type : LayeredMoves.sorted()) {
            assertSame(type, LayeredMoves.byIndex(type.index()), type.id() + " must come back from its own index");
            assertSame(type, LayeredMoves.byId(type.id()));
        }
        assertEquals(
                null,
                LayeredMoves.byIndex(LayeredMoves.sorted().size()),
                "and an index past the end is null rather than an exception");
    }

    /**
     * <b>The list in {@code bootstrap()} covers every {@link LayeredMove} that exists.</b>
     *
     * <p>Read off the compiled classes rather than a hand-kept list, because a hand-kept list is the
     * thing being checked. The same trick {@code ArchitectureGuardTest} uses: the test's own code
     * source is the classes directory, so walking it finds every class this build produced.
     *
     * <p>Abstract classes are skipped — {@link LayeredMove} itself is not a kind — and so are the
     * test tree's own, which are not on this path at all.
     */
    @Test
    void everyLayeredMoveInThisBuildIsRegisteredByBootstrap() throws Exception {
        LayeredMoves.bootstrap();

        Path classesRoot = Path.of(LayeredMove.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio/core/movement/layered");
        assertTrue(Files.isDirectory(packageDir), "expected compiled classes at " + packageDir);

        List<String> unregistered = new ArrayList<>();
        try (Stream<Path> files = Files.walk(packageDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = classesRoot
                        .relativize(file)
                        .toString()
                        .replace('\\', '.')
                        .replace('/', '.')
                        .replaceAll("\\.class$", "");
                Class<?> type = Class.forName(name, false, LayeredMove.class.getClassLoader());
                if (!LayeredMove.class.isAssignableFrom(type)
                        || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                // ⚠️ Against what bootstrap() LISTED, not against the live registry. Registration
                // is a side effect of class-loading, and the tests in this package load every kind
                // they exercise — so asking the registry would answer "yes, it is registered" for a
                // kind nobody had listed, and this guard would pass while the bug was still there.
                boolean listed = LayeredMoves.bootstrapped().stream()
                        .map(LayeredMoves::byId)
                        .anyMatch(known -> known != null && known.create().getClass() == type);
                if (!listed) {
                    unregistered.add(type.getSimpleName());
                }
            }
        }
        assertTrue(
                unregistered.isEmpty(),
                "these layered moves exist but LayeredMoves.bootstrap() does not register them, so "
                        + "a client that has not happened to load them will silently discard every "
                        + "one the server sends: " + unregistered);
    }
}

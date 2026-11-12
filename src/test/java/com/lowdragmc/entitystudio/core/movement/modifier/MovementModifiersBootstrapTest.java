package com.lowdragmc.entitystudio.core.movement.modifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>The guard the other three movement registries have had and this one did not.</b>
 *
 * <p>A modifier travels as an <b>index into the registered list</b>, registration is a side effect
 * of class-loading, and a decoder runs before anything has done anything — so the two ends of a
 * connection can order the list differently and a slow arrives as a facing lock. The same bug on
 * the layered move registry cost two hours and produced no error of any kind.
 *
 * <p>⚠️ This registry was the one without the test, not the one without the bootstrap:
 * {@code MovementModifiers.bootstrap()} existed and was being called, and nothing anywhere checked
 * that it listed everything. The kind somebody adds and forgets to list is exactly the failure the
 * third test below catches, and it was catchable by nothing until now.
 */
class MovementModifiersBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        MovementModifiers.bootstrap();
        int after = MovementModifiers.sorted().size();
        assertFalse(MovementModifiers.bootstrapped().isEmpty(), "bootstrap must register something");

        MovementModifiers.bootstrap();
        assertEquals(after, MovementModifiers.sorted().size(), "and running twice must not duplicate");
    }

    @Test
    void everyRegisteredKindRoundTripsThroughItsWireIndex() {
        MovementModifiers.bootstrap();
        for (MovementModifierType<?> type : MovementModifiers.sorted()) {
            assertSame(type, MovementModifiers.byIndex(type.index()), type.id() + " must come back from its own index");
            assertSame(type, MovementModifiers.byId(type.id()));
        }
        assertNull(
                MovementModifiers.byIndex(MovementModifiers.sorted().size()),
                "and an index past the end is null rather than an exception");
    }

    /** The picker's list is the wire order, so a kind missing from one is missing from both. */
    @Test
    void idsAreTheWireOrder() {
        MovementModifiers.bootstrap();
        List<String> ids = MovementModifiers.ids();
        assertEquals(MovementModifiers.sorted().size(), ids.size());
        for (int i = 0; i < ids.size(); i++) {
            assertEquals(MovementModifiers.sorted().get(i).id(), ids.get(i));
        }
    }

    /**
     * <b>The list in {@code bootstrap()} covers every {@link MovementModifier} that exists.</b>
     *
     * <p>Read off the compiled classes rather than a hand-kept list, because a hand-kept list is the
     * thing being checked.
     *
     * <p>⚠️ Against what {@code bootstrap()} LISTED, not against the live registry: registration is
     * a side effect of class-loading and the tests here load every kind they exercise, so asking the
     * registry would answer yes for a kind nobody listed and this guard would pass with the bug
     * still in place.
     */
    @Test
    void everyModifierInThisBuildIsRegisteredByBootstrap() throws Exception {
        MovementModifiers.bootstrap();

        Path classesRoot = Path.of(MovementModifier.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio/core/movement/modifier");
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
                Class<?> type = Class.forName(name, false, MovementModifier.class.getClassLoader());
                if (!MovementModifier.class.isAssignableFrom(type)
                        || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                boolean listed = MovementModifiers.bootstrapped().stream()
                        .map(MovementModifiers::byId)
                        .anyMatch(known -> known != null && known.create().getClass() == type);
                if (!listed) {
                    unregistered.add(type.getSimpleName());
                }
            }
        }
        assertTrue(
                unregistered.isEmpty(),
                "these movement modifiers exist but MovementModifiers.bootstrap() does not register "
                        + "them, so the two ends of a connection can order the list differently and "
                        + "one kind will arrive as another: " + unregistered);
    }
}

package com.lowdragmc.entitystudio.core.movement.instant;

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
 * <b>The same guard {@code LayeredMovesBootstrapTest} exists for, on the instant effect channel.</b>
 *
 * <p>An effect travels as an <b>index into the registered list</b> and registration is a side
 * effect of class-loading, so without an eager bootstrap the two ends of a connection can hold
 * different orderings. On the layered move registry that exact bug cost two hours and produced no
 * error of any kind — a server sent a push for two seconds and the client decoded every one of
 * them as nothing. Here it would be worse in one respect: the indices would still <i>resolve</i>,
 * so a teleport would arrive as a jump rather than being dropped.
 *
 * <p>The half a bootstrap always leaves behind is somebody adding a kind and forgetting to list it,
 * which is what the third test is for.
 */
class InstantMoveEffectsBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        InstantMoveEffects.bootstrap();
        int after = InstantMoveEffects.sorted().size();
        assertFalse(InstantMoveEffects.bootstrapped().isEmpty(), "bootstrap must register something");

        InstantMoveEffects.bootstrap();
        assertEquals(after, InstantMoveEffects.sorted().size(), "and running twice must not duplicate");
    }

    @Test
    void everyRegisteredKindRoundTripsThroughItsWireIndex() {
        InstantMoveEffects.bootstrap();
        for (InstantMoveEffectType<?> type : InstantMoveEffects.sorted()) {
            assertSame(
                    type, InstantMoveEffects.byIndex(type.index()), type.id() + " must come back from its own index");
            assertSame(type, InstantMoveEffects.byId(type.id()));
        }
        assertNull(
                InstantMoveEffects.byIndex(InstantMoveEffects.sorted().size()),
                "and an index past the end is null rather than an exception");
    }

    /**
     * <b>The list in {@code bootstrap()} covers every {@link InstantMoveEffect} that exists.</b>
     *
     * <p>Read off the compiled classes rather than a hand-kept list, because a hand-kept list is
     * the thing being checked.
     *
     * <p>⚠️ Against what {@code bootstrap()} LISTED, not against the live registry: registration is
     * a side effect of class-loading and the tests here load every kind they exercise, so asking
     * the registry would answer yes for a kind nobody listed and this guard would pass with the bug
     * still in place.
     */
    @Test
    void everyInstantEffectInThisBuildIsRegisteredByBootstrap() throws Exception {
        InstantMoveEffects.bootstrap();

        Path classesRoot = Path.of(InstantMoveEffect.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio/core/movement/instant");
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
                Class<?> type = Class.forName(name, false, InstantMoveEffect.class.getClassLoader());
                if (!InstantMoveEffect.class.isAssignableFrom(type)
                        || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                boolean listed = InstantMoveEffects.bootstrapped().stream()
                        .map(InstantMoveEffects::byId)
                        .anyMatch(known -> known != null && known.create().getClass() == type);
                if (!listed) {
                    unregistered.add(type.getSimpleName());
                }
            }
        }
        assertTrue(
                unregistered.isEmpty(),
                "these instant effects exist but InstantMoveEffects.bootstrap() does not register "
                        + "them, so the two ends of a connection can order the list differently and "
                        + "one kind will arrive as another: " + unregistered);
    }
}

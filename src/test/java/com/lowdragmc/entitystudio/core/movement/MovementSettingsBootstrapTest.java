package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>Every settings bundle must be registered before a mover asks for one, and the list that does
 * it must be complete.</b>
 *
 * <p>A bundle registers as a side effect of its declaring class loading, exactly as a move-state
 * block does. The exposure is different and no less annoying to diagnose: settings do not
 * replicate, so nothing desynchronises — instead {@code MovementComponent.refreshSharedSettings()}
 * runs before the class exists, materialises nothing, and the mover spends its life with a null
 * bundle. On screen that is a body that does not accelerate, an Inspector missing a whole group,
 * and a prefab whose saved numbers quietly do not load.
 *
 * <p>The same test {@code MoveStateBlocksBootstrapTest} is, for the same half of the fix: somebody
 * adds a second bundle and forgets to list it.
 */
class MovementSettingsBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        MovementSettingsTypes.bootstrap();
        int after = MovementSettingsTypes.sorted().size();
        assertFalse(MovementSettingsTypes.bootstrapped().isEmpty(), "bootstrap must register something");

        MovementSettingsTypes.bootstrap();
        assertEquals(after, MovementSettingsTypes.sorted().size(), "and running twice must not duplicate");
    }

    /**
     * ⚠️ <b>The one that fails when somebody adds a bundle and forgets the list.</b>
     *
     * <p>Reads the compiled classes rather than trusting the registry: asking the registry what it
     * contains after touching everything would answer "everything", which is the question that
     * cannot fail.
     */
    @Test
    void everyDeclaredBundleIsInTheBootstrapList() {
        MovementSettingsTypes.bootstrap();
        List<String> declaring = declaringClasses();
        assertFalse(declaring.isEmpty(), "found no compiled settings types to check against");

        for (String className : declaring) {
            Class<?> type;
            try {
                type = Class.forName(className);
            } catch (ClassNotFoundException | ExceptionInInitializerError e) {
                continue; // not loadable outside a game; it cannot be a built-in either
            }
            for (var field : type.getDeclaredFields()) {
                if (!MovementSettingsType.class.isAssignableFrom(field.getType())
                        || !java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    MovementSettingsType<?> declared = (MovementSettingsType<?>) field.get(null);
                    assertTrue(
                            MovementSettingsTypes.bootstrapped().contains(declared.id()),
                            declared.id() + " is declared by " + className + " but "
                                    + "MovementSettingsTypes.bootstrap() does not touch it — a "
                                    + "mover built before that class loads would carry no such "
                                    + "bundle at all");
                } catch (ReflectiveOperationException | ClassCastException ignored) {
                    // a non-static or inaccessible field is not a registration site
                }
            }
        }
    }

    /** Compiled classes under {@code core/movement}, which is where a bundle may be declared. */
    private static List<String> declaringClasses() {
        Path root;
        try {
            root = Path.of(MovementSettingsTypes.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI());
        } catch (Exception e) {
            return List.of();
        }
        Path movement = root.resolve("com/lowdragmc/entitystudio/core/movement");
        if (!Files.isDirectory(movement)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.walk(movement)) {
            files.filter(path -> path.toString().endsWith(".class"))
                    .forEach(path -> names.add(root.relativize(path)
                            .toString()
                            .replace('\\', '.')
                            .replace('/', '.')
                            .replaceAll("\\.class$", "")));
        } catch (Exception e) {
            return List.of();
        }
        return names;
    }
}

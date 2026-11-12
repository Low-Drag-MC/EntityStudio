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
 * <b>Every move-state block must be registered before a packet can arrive, and the list that does it
 * must be complete.</b>
 *
 * <p>⚠️ The bug this exists for is only visible with two clients, and it was reported as an animation
 * problem. A block registers as a side effect of its declaring class loading —
 * {@code CharacterMoveBlock.TYPE} is touched the first time a {@code WalkingMode} runs — and
 * {@link MoveState#schema()} is built from {@link MoveStateBlocks#sorted()}. A <b>watcher never runs
 * a mode</b>: it is told the answer. So its schema was short, the state message describing a walking
 * character was decoded against it, the block was never allocated, {@code isGrounded()} answered
 * false for ever, and the animation blueprint put a walking body into its in-air state. On screen:
 * a model that drifts without animating. Nothing threw and nothing was logged — the shape digest
 * that would have caught it is only written on a <i>full</i> message, and a delta carries no shape.
 *
 * <p>{@link MoveStateBlocks#bootstrap()} fixes it by registering eagerly at common setup. This test
 * covers the half a fix like that always leaves behind: <b>somebody adds a second block and forgets
 * to list it</b>, which brings the silent failure straight back. It is deliberately the same test
 * {@code LayeredMovesBootstrapTest} is, because the two registries had the same latent fault and one
 * of them was fixed a round earlier — the javadoc there even said this class "has the same shape and
 * is protected only by accident", which turned out to be the whole story.
 */
class MoveStateBlocksBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        MoveStateBlocks.bootstrap();
        int after = MoveStateBlocks.sorted().size();
        assertFalse(MoveStateBlocks.bootstrapped().isEmpty(), "bootstrap must register something");

        MoveStateBlocks.bootstrap();
        assertEquals(after, MoveStateBlocks.sorted().size(), "and running twice must not duplicate");
    }

    /**
     * ⚠️ <b>The one that fails when somebody adds a block and forgets the list.</b>
     *
     * <p>Reads the compiled classes rather than trusting the registry: asking the registry what it
     * contains after touching everything would answer "everything", which is the question that
     * cannot fail.
     */
    @Test
    void everyDeclaredBlockIsInTheBootstrapList() {
        MoveStateBlocks.bootstrap();
        List<String> declaring = declaringClasses();
        assertFalse(declaring.isEmpty(), "found no compiled block types to check against");

        for (String className : declaring) {
            Class<?> type;
            try {
                type = Class.forName(className);
            } catch (ClassNotFoundException | ExceptionInInitializerError e) {
                continue; // not loadable outside a game; it cannot be a built-in either
            }
            for (var field : type.getDeclaredFields()) {
                if (!MoveStateBlockType.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                // ⚠️ Static only — see the note on the same line in MoveIntentBlocksBootstrapTest:
                // an instance field of this type reaches Field.get(null), which throws NPE and is
                // not one of the exceptions caught below.
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    MoveStateBlockType<?> declared = (MoveStateBlockType<?>) field.get(null);
                    assertTrue(
                            MoveStateBlocks.bootstrapped().contains(declared.id()),
                            declared.id() + " is declared by " + className + " but "
                                    + "MoveStateBlocks.bootstrap() does not touch it — a watcher "
                                    + "would decode every message against a schema without it");
                } catch (ReflectiveOperationException | ClassCastException ignored) {
                    // a non-static or inaccessible field is not a registration site
                }
            }
        }
    }

    /** Compiled classes under {@code core/movement}, which is where a block may be declared. */
    private static List<String> declaringClasses() {
        Path root;
        try {
            root = Path.of(MoveStateBlocks.class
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

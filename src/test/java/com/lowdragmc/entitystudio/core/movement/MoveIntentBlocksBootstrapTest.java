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
 * <b>Every move-intent block must be registered before a packet can arrive, and the list that does
 * it must be complete.</b>
 *
 * <p>The same test {@code MoveStateBlocksBootstrapTest} is, for the same latent fault, written
 * <i>before</i> the fault rather than after it. A block registers as a side effect of its declaring
 * class loading, so a copy of the game that has not touched that class builds a shorter
 * {@link MoveIntent#schema()} and decodes everything after the missing block into the wrong fields.
 *
 * <p>⚠️ <b>The exposure is worse on this side than on the state side.</b> A request is decoded by
 * the <b>server</b>, and a server never runs a producer: it has no reason to have touched a block's
 * class at all. On the state side the same fault took a walking character and animated it as
 * airborne on every watching client, silently. Here it would take a client's crouch and decode it as
 * somebody's aim axis.
 */
class MoveIntentBlocksBootstrapTest {

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        MoveIntentBlocks.bootstrap();
        int after = MoveIntentBlocks.sorted().size();
        assertFalse(MoveIntentBlocks.bootstrapped().isEmpty(), "bootstrap must register something");

        MoveIntentBlocks.bootstrap();
        assertEquals(after, MoveIntentBlocks.sorted().size(), "and running twice must not duplicate");
    }

    /**
     * ⚠️ <b>The one that fails when somebody adds a block and forgets the list.</b>
     *
     * <p>Reads the compiled classes rather than trusting the registry: asking the registry what it
     * contains after touching everything would answer "everything", which is the question that
     * cannot fail. Only the main output is scanned, so a block a test declares — and
     * {@code MoveIntentTest} declares one on purpose — is not held to this.
     */
    @Test
    void everyDeclaredBlockIsInTheBootstrapList() {
        MoveIntentBlocks.bootstrap();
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
                if (!MoveIntentBlockType.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                // ⚠️ A registration site is a STATIC field, and this used to be left to the catch
                // below — which does not catch what an instance field actually throws
                // (Field.get(null) raises NPE, not a ReflectiveOperationException). It held only
                // while nothing here happened to hold one; MoveGraphContext now does.
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    MoveIntentBlockType<?> declared = (MoveIntentBlockType<?>) field.get(null);
                    assertTrue(
                            MoveIntentBlocks.bootstrapped().contains(declared.id()),
                            declared.id() + " is declared by " + className + " but "
                                    + "MoveIntentBlocks.bootstrap() does not touch it — a server "
                                    + "would decode every request against a schema without it");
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
            root = Path.of(MoveIntentBlocks.class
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

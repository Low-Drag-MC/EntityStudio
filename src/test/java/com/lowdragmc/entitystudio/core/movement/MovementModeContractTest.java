package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>A movement mode or transition may own authored numbers. It may not own simulation state.</b>
 *
 * <p>The distinction is the whole basis of rollback: a correction restores a {@link MoveState} and
 * replays the inputs since, so anything a mode remembered in a plain field survives the restore and
 * desynchronises — silently, because a mode that is slightly wrong still moves. Per-mover memory
 * belongs in a {@link MoveStateBlock}, which {@link MoveState#copyFrom} restores with the rest.
 *
 * <p>Modes used to be final classes with a private constructor and a static {@code INSTANCE}, which
 * enforced this by making a field pointless. They are ordinary objects now — so that a boss can walk
 * faster than the zombie beside it and so the inspector has something to edit — and that enforcement
 * had to be replaced rather than dropped. This is the replacement, and it is the one place we are
 * deliberately stricter than Mover, which relies on the same rule being remembered by whoever writes
 * the next mode.
 *
 * <p>An annotated field is exempt because it is <i>authored</i>: it is written when the component is
 * configured or deserialised and read-only for the duration of a tick, so a replay sees the same
 * value the original run did.
 */
class MovementModeContractTest {

    @Test
    void modesDeclareTheirFieldsAsAuthoredDataOrDoNotHaveThem() throws Exception {
        List<Class<?>> modes = new ArrayList<>();
        modes.addAll(implementationsIn("modes", MovementMode.class));
        modes.addAll(implementationsIn("transitions", MoveTransition.class));
        assertFalse(
                modes.isEmpty(),
                "found no movement modes to check — the scan is broken, "
                        + "and a guard that checks nothing passes forever");

        List<String> violations = new ArrayList<>();
        for (Class<?> mode : modes) {
            for (Class<?> level = mode; level != null && level != Object.class; level = level.getSuperclass()) {
                for (Field field : level.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue; // shared by every mover, so no mover's rollback can differ
                    }
                    if (field.isAnnotationPresent(Configurable.class) || field.isAnnotationPresent(Persisted.class)) {
                        continue;
                    }
                    violations.add(level.getSimpleName() + "." + field.getName()
                            + " is neither @Configurable nor @Persisted — if it is an authored "
                            + "number say so, and if it is per-mover state it belongs in a "
                            + "MoveStateBlock, which a rollback restores");
                }
            }
        }
        assertTrue(violations.isEmpty(), "movement modes may not keep state:\n" + String.join("\n", violations));
    }

    /**
     * Everything implementing {@code contract} that ships in {@code core/movement/<subPackage>}.
     *
     * <p>Scanned from the built class files rather than listed by hand, because a guard you have to
     * remember to extend is a guard that stops covering the mode somebody adds next week.
     */
    private static List<Class<?>> implementationsIn(String subPackage, Class<?> contract) throws Exception {
        Path classesRoot = Path.of(Skeleton.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path dir =
                classesRoot.resolve("com/lowdragmc/entitystudio/core/movement").resolve(subPackage);
        List<Class<?>> found = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return found;
        }
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = classesRoot
                        .relativize(file)
                        .toString()
                        .replace('\\', '.')
                        .replace('/', '.');
                Class<?> type = Class.forName(name.substring(0, name.length() - ".class".length()));
                if (contract.isAssignableFrom(type) && !type.isInterface()) {
                    found.add(type);
                }
            }
        }
        return found;
    }
}

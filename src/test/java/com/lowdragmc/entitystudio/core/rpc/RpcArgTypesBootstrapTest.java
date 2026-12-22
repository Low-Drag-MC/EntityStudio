package com.lowdragmc.entitystudio.core.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every argument type must be registered before a packet can arrive, on both sides.
 *
 * <p>Why this matters more than the usual registry: an rpc's declaration is checked with a digest, and the digest folds
 * each argument's id. A type that one side has registered and the other has not does not produce a missing type — it
 * produces two different digests, and a digest mismatch drops every remote call on that entity, silently. Registration
 * by class-load is exactly the shape that gives one side a type and not the other, which is the bug
 * {@code LayeredMovesBootstrapTest} was written for after a multi-process run found it.
 *
 * <p>So the types are registered eagerly from common setup, and this covers the half such a fix always leaves behind:
 * somebody adds a second class full of types and forgets to bootstrap it.
 */
class RpcArgTypesBootstrapTest {

    /** The classes {@code EntityStudio}'s common setup calls {@code bootstrap()} on. */
    private static final Set<String> BOOTSTRAPPED = Set.of(
            "com.lowdragmc.entitystudio.core.rpc.RpcArgTypes", "com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes");

    @Test
    void bootstrapRegistersTheBuiltInsAndIsIdempotent() {
        RpcArgTypes.bootstrap();
        int after = RpcArgTypes.count();
        assertTrue(after > 0, "bootstrap must register something");
        assertNotNull(RpcArgTypes.byId("nbt"), "and the built-ins by their own ids");
        assertNotNull(RpcArgTypes.byId("vec3"));

        RpcArgTypes.bootstrap();
        assertEquals(after, RpcArgTypes.count(), "running it twice must not register anything twice");
    }

    /** The id is the identity, so it has to be the thing that comes back. */
    @Test
    void everyRegisteredTypeIsFoundByItsOwnId() {
        RpcArgTypes.bootstrap();
        for (RpcArgType type : RpcArgTypes.all()) {
            assertEquals(type, RpcArgTypes.byId(type.id()), type.id() + " must come back from its own id");
        }
        assertEquals(
                null,
                RpcArgTypes.byId("nothing:at:all"),
                "and an id nobody registered is null rather than an exception");
    }

    /**
     * Every class in this build that declares argument types is one common setup bootstraps. Read off the compiled
     * classes rather than a hand-kept list, because the hand-kept list is the thing being checked — the same trick
     * {@code LayeredMovesBootstrapTest} uses.
     *
     * <p>The classes are loaded with {@code initialize = false} and only their fields are read. Touching a constant
     * would run the class's initialiser and register its types, at which point the registry would answer "yes, all
     * present" for a class nobody bootstraps — the guard would pass while the bug was still there.
     */
    @Test
    void everyClassDeclaringArgumentTypesIsBootstrapped() throws Exception {
        Path classesRoot = Path.of(RpcArgType.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio");
        assertTrue(Files.isDirectory(packageDir), "expected compiled classes at " + packageDir);

        Set<String> declaring = new LinkedHashSet<>();
        try (Stream<Path> files = Files.walk(packageDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = classesRoot
                        .relativize(file)
                        .toString()
                        .replace('\\', '.')
                        .replace('/', '.')
                        .replaceAll("\\.class$", "");
                Class<?> type;
                Field[] fields;
                try {
                    type = Class.forName(name, false, RpcArgType.class.getClassLoader());
                    fields = type.getDeclaredFields();
                } catch (Throwable notLoadable) {
                    // a client-only class on a headless run, or one that does not verify without Iris; it declares
                    // none of these
                    continue;
                }
                for (Field field : fields) {
                    if (field.getType() == RpcArgType.class && Modifier.isStatic(field.getModifiers())) {
                        declaring.add(type.getName());
                        break;
                    }
                }
            }
        }

        List<String> forgotten = new ArrayList<>(declaring);
        forgotten.removeAll(BOOTSTRAPPED);
        assertTrue(
                forgotten.isEmpty(),
                "these classes declare rpc argument types but nothing bootstraps them, so a side that "
                        + "has not happened to load them computes a different schema digest and drops "
                        + "every remote call on the entity: " + forgotten
                        + " — add a bootstrap() call in EntityStudio's common setup and list it here");
        assertTrue(
                declaring.containsAll(BOOTSTRAPPED),
                "this list names a class that no longer declares any: " + BOOTSTRAPPED + " vs " + declaring);
    }
}

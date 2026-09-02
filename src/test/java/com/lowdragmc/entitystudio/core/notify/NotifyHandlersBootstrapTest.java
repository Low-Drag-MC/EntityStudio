package com.lowdragmc.entitystudio.core.notify;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Every handler kind this build ships is listed in {@link NotifyHandlers#bootstrap()}.</b>
 *
 * <p>The sibling of {@code LayeredMovesBootstrapTest}, for a registry that is not on a wire but is
 * in every clip file: a kind registered only as a side effect of its class loading is a kind that
 * is missing when a clip is read before anything has touched it — and {@code NotifyCodec} then
 * drops the handler with one warning, so the notify plays as a named one and the behaviour the
 * author attached is simply not there. Read off the compiled classes, because the hand-kept list
 * is the thing being checked.
 */
class NotifyHandlersBootstrapTest {

    @Test
    void bootstrapIsIdempotentAndRegistersWhatItLists() {
        NotifyHandlers.bootstrap();
        var first = NotifyHandlers.bootstrapped();
        NotifyHandlers.bootstrap();
        assertEquals(first, NotifyHandlers.bootstrapped());
        for (String id : first) {
            assertTrue(NotifyHandlers.ids().contains(id), id + " listed but not registered");
        }
    }

    @Test
    void registeringTwiceReturnsTheFirst() {
        NotifyHandlerType<NotifyHandler> one = NotifyHandlers.register("es_test:twice", () -> null);
        NotifyHandlerType<NotifyHandler> two = NotifyHandlers.register("es_test:twice", () -> null);
        assertSame(one, two);
        assertSame(one, NotifyHandlers.byId("es_test:twice"));
    }

    /**
     * Every concrete {@link NotifyHandler} under the mod's main tree is bootstrapped. Test-tree
     * kinds are not on this path; a kind in {@code test/gametest} registers itself and is skipped
     * by package.
     */
    @Test
    void everyShippedHandlerKindIsBootstrapped() throws Exception {
        com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyHandlers.bootstrap();
        Path classesRoot = Path.of(NotifyHandler.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        Path packageRoot = classesRoot.resolve("com/lowdragmc/entitystudio");
        assertTrue(Files.isDirectory(packageRoot), "expected compiled classes at " + packageRoot);
        List<String> unlisted = new ArrayList<>();
        try (Stream<Path> files = Files.walk(packageRoot)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = classesRoot.relativize(file).toString()
                        .replace('\\', '/').replace('/', '.').replaceAll("\\.class$", "");
                if (name.contains(".test.")) {
                    continue;   // a GameTest's own kind is the third-party path, not a shipped one
                }
                Class<?> type;
                try {
                    type = Class.forName(name, false, NotifyHandler.class.getClassLoader());
                } catch (Throwable unloadable) {
                    continue;   // client-only classes cannot initialise in a headless JVM
                }
                if (!NotifyHandler.class.isAssignableFrom(type) || type.isInterface()
                        || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                NotifyHandler instance;
                try {
                    instance = (NotifyHandler) type.getDeclaredConstructor().newInstance();
                } catch (Throwable notADefaultKind) {
                    continue;
                }
                if (!NotifyHandlers.bootstrapped().contains(instance.type().id())) {
                    unlisted.add(name + " (" + instance.type().id() + ")");
                }
            }
        }
        assertTrue(unlisted.isEmpty(), "handler kinds NotifyHandlers.bootstrap() does not list: " + unlisted);
    }
}

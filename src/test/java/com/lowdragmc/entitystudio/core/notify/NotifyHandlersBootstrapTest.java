package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyHandlers;
import com.lowdragmc.entitystudio.runtime.notify.ScriptNotifyHandler;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void registeringTwiceReturnsTheFirst() {
        NotifyHandlerType<NotifyHandler> one = NotifyHandlers.register("es_test:twice", () -> null);
        NotifyHandlerType<NotifyHandler> two = NotifyHandlers.register("es_test:twice", () -> null);
        assertSame(one, two);
        assertSame(one, NotifyHandlers.byId("es_test:twice"));
    }

    /**
     * ⚠️ <b>{@code register} must not list a kind as shipped and {@code ship} must</b>, and that
     * distinction is the whole load-bearing part of this file: if registering listed a kind too,
     * every third-party and test kind would count as bootstrapped and the sweep below would go
     * green for a built-in nobody ever listed.
     */
    @Test
    void shippingListsAKindAndPlainRegistrationDoesNot() {
        NotifyHandlers.register("es_test:unlisted", () -> null);
        assertTrue(NotifyHandlers.ids().contains("es_test:unlisted"));
        assertFalse(NotifyHandlers.bootstrapped().contains("es_test:unlisted"),
                "a registered kind is not a shipped one");

        RuntimeNotifyHandlers.bootstrap();
        Set<String> listed = NotifyHandlers.bootstrapped();
        assertTrue(listed.contains(ScriptNotifyHandler.ID), "and what ship() lists is registered under it");
        assertSame(NotifyHandlers.byId(ScriptNotifyHandler.ID),
                NotifyHandlers.ship(ScriptNotifyHandler.ID, ScriptNotifyHandler::new),
                "shipping one id twice is one kind, not two");
        assertEquals(listed, NotifyHandlers.bootstrapped(), "and it is listed once");
    }

    /**
     * Every concrete {@link NotifyHandler} under the mod's main tree is bootstrapped. Test-tree
     * kinds are not on this path; a kind in {@code test/gametest} registers itself and is skipped
     * by package.
     *
     * <p>⚠️ <b>The listing is snapshotted before the walk, and the walk's own findings are compared
     * against that snapshot.</b> Constructing a handler runs its static
     * {@code TYPE = NotifyHandlers.ship(…)}, so a kind that nothing bootstraps registers <i>itself</i>
     * the instant this test looks at it — asking the live set afterwards means the act of testing
     * is what makes the test pass, whatever {@code bootstrap()} forgot.
     */
    @Test
    void everyShippedHandlerKindIsBootstrapped() throws Exception {
        RuntimeNotifyHandlers.bootstrap();
        // the mod's own kinds, as listed by the two bootstraps and nothing else; a test kind uses
        // the es_test namespace and is the third-party path, exercised as such above
        List<String> listed = NotifyHandlers.bootstrapped().stream()
                .filter(id -> !id.startsWith("es_test:")).sorted().toList();
        // ⚠️ Otherwise the set comparison at the end is empty-equals-empty, which is exactly what a
        // bootstrap that stopped shipping anything at all would produce
        assertFalse(listed.isEmpty(), "the bootstraps listed no kind at all");

        Path classesRoot = Path.of(NotifyHandler.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        Path packageRoot = classesRoot.resolve("com/lowdragmc/entitystudio");
        assertTrue(Files.isDirectory(packageRoot), "expected compiled classes at " + packageRoot);

        int examined = 0;
        List<String> unloadable = new ArrayList<>();
        List<String> notConstructible = new ArrayList<>();
        List<String> found = new ArrayList<>();
        List<String> unlisted = new ArrayList<>();
        try (Stream<Path> files = Files.walk(packageRoot)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = classesRoot.relativize(file).toString()
                        .replace('\\', '/').replace('/', '.').replaceAll("\\.class$", "");
                if (name.contains(".test.")) {
                    continue;   // a GameTest's own kind is the third-party path, not a shipped one
                }
                examined++;
                Class<?> type;
                try {
                    type = Class.forName(name, false, NotifyHandler.class.getClassLoader());
                } catch (Throwable clientOnly) {
                    // counted rather than swallowed: a listed kind that stopped being loadable
                    // headless would otherwise vanish from `found` with nothing to show for it
                    unloadable.add(name);
                    continue;
                }
                if (!NotifyHandler.class.isAssignableFrom(type) || type.isInterface()
                        || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                    continue;
                }
                NotifyHandler instance;
                try {
                    instance = (NotifyHandler) type.getDeclaredConstructor().newInstance();
                } catch (Throwable notADefaultKind) {
                    notConstructible.add(name + " (" + notADefaultKind + ")");
                    continue;
                }
                found.add(instance.type().id());
                if (!listed.contains(instance.type().id())) {
                    unlisted.add(name + " (" + instance.type().id() + ")");
                }
            }
        }

        assertTrue(examined > 0, "the walk read no classes at all under " + packageRoot);
        assertTrue(notConstructible.isEmpty(),
                "a handler kind is made by a no-argument constructor and these are not: " + notConstructible);
        assertTrue(unlisted.isEmpty(), "handler kinds the bootstraps do not list: " + unlisted);
        // ⚠️ Both directions. Above catches a kind nobody listed; this catches a kind that is
        // listed but that the walk could never reach — which is what an unloadable or renamed
        // handler class looks like, and which would otherwise make this sweep quietly examine
        // nothing and pass.
        assertEquals(listed, found.stream().sorted().toList(),
                "the walk found " + found + " among " + examined + " classes; "
                        + unloadable.size() + " would not load: " + unloadable);
    }
}

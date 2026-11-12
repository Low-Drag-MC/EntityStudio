package com.lowdragmc.entitystudio.core.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import org.junit.jupiter.api.Test;

/**
 * <b>64 areas, 32 capabilities</b> (doc 50 §5.10), filled to the brim — each in a class loader of its own, so the
 * registries every other test in this run reads are not the ones filled: they live as long as the run does, and a test
 * class registering one more after a fill would fail for a reason that is not its own.
 */
class NavRegistryLimitsTest {

    private static final String PACKAGE = "com.lowdragmc.entitystudio.core.navigation.";

    /** The game's own navigation classes, loaded again, beside the ones this run already has. */
    private static URLClassLoader isolated() {
        URL classes = NavAreas.class.getProtectionDomain().getCodeSource().getLocation();
        return new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader());
    }

    @Test
    void thereAreAtMostSixtyFourAreas() throws Exception {
        try (URLClassLoader loader = isolated()) {
            Class<?> areas = Class.forName(PACKAGE + "NavAreas", true, loader);
            Class<?> area = Class.forName(PACKAGE + "NavArea", true, loader);
            Class<?> builder = Class.forName(PACKAGE + "NavArea$Builder", true, loader);
            Method builderOf = area.getMethod("builder", String.class);
            Method register = areas.getMethod("register", builder);
            Method count = areas.getMethod("count");
            Method byId = areas.getMethod("byId", String.class);
            int max = areas.getField("MAX").getInt(null);
            for (int i = 0; (int) count.invoke(null) < max; i++) {
                register.invoke(null, builderOf.invoke(null, "entitystudio_test:filler_" + i));
            }
            Object last = areas.getMethod("byIndex", int.class).invoke(null, max - 1);
            assertEquals(max - 1, (int) area.getMethod("index").invoke(last), "the 64th is number 63");
            InvocationTargetException thrown = assertThrows(
                    InvocationTargetException.class,
                    () -> register.invoke(null, builderOf.invoke(null, "entitystudio_test:one_too_many")));
            assertInstanceOf(IllegalStateException.class, thrown.getCause(), "a cell's six bits tell 64 apart");
            assertNull(byId.invoke(null, "entitystudio_test:one_too_many"));
            assertEquals(max, (int) count.invoke(null));
            Object first = byId.invoke(null, "entitystudio_test:filler_0");
            assertSame(
                    first,
                    register.invoke(null, builderOf.invoke(null, "entitystudio_test:filler_0")),
                    "one already there is still given");
        }
        assertTrue(NavAreas.count() < NavAreas.MAX, "and this run's own registry was not the one filled");
    }

    @Test
    void thereAreAtMostThirtyTwoCapabilities() throws Exception {
        try (URLClassLoader loader = isolated()) {
            Class<?> capabilities = Class.forName(PACKAGE + "NavCapabilities", true, loader);
            Method register = capabilities.getMethod("register", String.class);
            Method all = capabilities.getMethod("all");
            for (int i = 0; ((Collection<?>) all.invoke(null)).size() < Integer.SIZE; i++) {
                register.invoke(null, "entitystudio_test:filler_" + i);
            }
            Object last = capabilities.getMethod("byId", String.class).invoke(null, "entitystudio_test:filler_23");
            assertEquals(31, (int) last.getClass().getMethod("bit").invoke(last), "after the eight built-in ones");
            InvocationTargetException thrown = assertThrows(
                    InvocationTargetException.class, () -> register.invoke(null, "entitystudio_test:one_too_many"));
            assertInstanceOf(IllegalStateException.class, thrown.getCause(), "an agent's capabilities are an int");
            assertNull(capabilities.getMethod("byId", String.class).invoke(null, "entitystudio_test:one_too_many"));
        }
        assertTrue(NavCapabilities.all().size() < Integer.SIZE);
    }
}

package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Path;

/**
 * Points {@link LDLib2#getAssetsDir()} at a temporary directory for the duration of a test.
 *
 * <p>Reflection, not the public call: {@code getAssetsDir()} derives the folder from the game path the first time
 * it is asked, and outside a launched game there is none, so every path that resolves a
 * {@code file(./ldlib2/assets/…)} reference throws in plain JUnit. Without this the only testable cases are the ones
 * that stop before the folder is needed — {@code ScriptFileTest} was once only assertions that a reference is not a
 * file, which {@code return null;} satisfies.
 *
 * <p>The field is memoised, so writing it is what a launched game does once at startup; it changes only where
 * {@code AssetFile} looks, not what it reads.
 */
public final class AssetsDir {

    private static final String FIELD = "assetsLocation";

    private AssetsDir() {}

    /** Makes {@code LDLib2.getAssetsDir()} answer {@code dir} until {@link #restore()}. */
    public static void pointAt(Path dir) {
        set(dir.toFile());
    }

    /** Puts it back to "not worked out yet", which is what a headless JVM starts at. */
    public static void restore() {
        set(null);
    }

    private static void set(File value) {
        try {
            Field field = LDLib2.class.getDeclaredField(FIELD);
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "LDLib2." + FIELD + " is not where this expects it; "
                            + "the assets folder cannot be pointed at a temporary directory",
                    e);
        }
    }
}

package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Path;

/**
 * Points {@link LDLib2#getAssetsDir()} at a temporary directory for the duration of a test.
 *
 * <p>⚠️ <b>Why reflection and not the public call.</b> {@code getAssetsDir()} derives the folder
 * from {@code FMLLoader.getGamePath()} the first time it is asked, and outside a launched game
 * that is null — so every code path that resolves a {@code file(./ldlib2/assets/…)} reference
 * throws in a plain JUnit run, and the only tests that could be written for those paths were the
 * ones that stop before the folder is needed (a malformed reference, a null, a name with no
 * prefix). That is why {@code ScriptFileTest} was seven assertions that a reference is <b>not</b>
 * a file and not one that any reference is, which {@code return null;} satisfies completely.
 *
 * <p>The field is memoised, so writing it is the same thing a launched game does once at startup;
 * nothing here changes the shape {@code AssetFile} reads, only where it looks.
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

package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * <b>Loads Box3D's two native libraries ourselves</b>, because the binding's own loader cannot do it
 * inside Minecraft.
 *
 * <h2>⚠️ Why this class exists</h2>
 *
 * <p>jParser's {@code JParserLibraryLoader} finds its {@code .dll} with
 * {@code Class.getResourceAsStream}. That route goes through the <b>module</b>, and a named module
 * encapsulates everything that is not a class file — which every library jar in a NeoForge run is.
 * Measured, rather than guessed, by a probe in {@code CollisionBackendGameTest}:
 *
 * <pre>
 *   Class.getResourceAsStream("/runtime64.dll")        -> NOT VISIBLE   (from any class, including Box3D's own)
 *   ClassLoader.getResourceAsStream("runtime64.dll")   -> ok            (from every loader tried)
 * </pre>
 *
 * <p>So the fix is the second route: read the library through the class <i>loader</i>, write it
 * where the JVM can open it, and {@code System.load} it. It works on a plain classpath too, so this
 * is the one path rather than a fallback — a second path that only runs in production is a path
 * nothing tests.
 *
 * <p>The two libraries and their order matter: {@code runtime} carries jParser's own JNI glue and
 * {@code box3d} is linked against it.
 */
final class Box3DNatives {

    private Box3DNatives() {
    }

    private static Boolean loaded;

    /** Loads both libraries once. False — never an exception — when this platform has none. */
    static synchronized boolean load() {
        if (loaded != null) {
            return loaded;
        }
        loaded = false;
        String suffix = platformSuffix();
        if (suffix == null) {
            EntityStudio.LOGGER.warn("[es] no Box3D native for {} {} — collision queries are off",
                    System.getProperty("os.name"), System.getProperty("os.arch"));
            return false;
        }
        try {
            Path dir = Files.createTempDirectory("es-box3d");
            dir.toFile().deleteOnExit();
            // runtime first: box3d is linked against jParser's glue
            loadThroughTheBinding(extract(dir, "runtime" + suffix));
            loadThroughTheBinding(extract(dir, "box3d" + suffix));
            loaded = true;
        } catch (Throwable t) {
            // Throwable, because UnsatisfiedLinkError is an Error and is the likely one
            EntityStudio.LOGGER.warn("[es] Box3D natives could not be loaded; collision queries are off", t);
        }
        return loaded;
    }

    /**
     * <b>Has the binding's own loader call {@code System.load}</b>, on a file we extracted.
     *
     * <h2>⚠️ Why it cannot simply be {@code System.load} here</h2>
     *
     * <p>JNI binds a native method to a library <b>loaded by the same class loader as the class that
     * declares it</b>. Box3D's generated classes live in the boot layer; this class does not. Loading
     * the library ourselves therefore succeeds and then every native call fails with
     * {@code UnsatisfiedLinkError: JNI_B3LogCallbackEm.internal_native_create_addr()} — which is
     * exactly what it did, and reads like a missing library rather than a misplaced one.
     *
     * <p>So the {@code System.load} has to happen <i>inside</i> {@code JParserLibraryLoader}. Its
     * only route that takes a path rather than a classpath resource is the Android branch, which is
     * reached by its own public {@code os} field — hence the swap. Ugly, and the alternative is
     * worse: everything else in that class reads the library through
     * {@code Class.getResourceAsStream}, which a named module does not expose (see the class note).
     *
     * <p>The swap is restored in a {@code finally}, and it is single-threaded by
     * {@link #load()} being {@code synchronized} and run once.
     */
    private static void loadThroughTheBinding(Path extracted) throws Exception {
        // ⚠️ Reflection only because the enum TYPE is private while the field holding it is public:
        // there is no way to name Os.Android in source. The field itself is public and static.
        java.lang.reflect.Field osField =
                com.github.xpenatan.jParser.loader.JParserLibraryLoader.class.getField("os");
        Object previous = osField.get(null);
        Object android = null;
        for (Object candidate : osField.getType().getEnumConstants()) {
            if ("Android".equals(candidate.toString())) {
                android = candidate;
                break;
            }
        }
        if (android == null) {
            throw new IllegalStateException("the binding's loader has no Android branch any more; "
                    + "its path-based load was the only route that does not go through "
                    + "Class.getResourceAsStream");
        }
        osField.set(null, android);
        try {
            var options = new com.github.xpenatan.jParser.loader.JParserLibraryLoaderOptions();
            options.fileName = extracted.toAbsolutePath().toString();
            final Throwable[] failure = new Throwable[1];
            com.github.xpenatan.jParser.loader.JParserLibraryLoader.load(
                    extracted.getFileName().toString(), options,
                    (ok, error) -> failure[0] = ok ? null : error);
            if (failure[0] != null) {
                throw new IllegalStateException("loading " + extracted, failure[0]);
            }
        } finally {
            osField.set(null, previous);
        }
    }

    /**
     * The library file name for this machine, or null when the bindings ship none.
     *
     * <p>⚠️ <b>linux-arm64 is deliberately absent</b> and is not an oversight of this method: there
     * is no such build upstream (doc 28 §6.2), and an ARM server is an ordinary thing to run
     * Minecraft on. That is the case {@code NoCollisionBackend} exists for.
     */
    private static String platformSuffix() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean arm = arch.contains("aarch64") || arch.contains("arm");
        if (os.contains("win")) {
            return arm ? null : "64.dll";
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return arm ? "arm64.dylib" : "64.dylib";
        }
        if (os.contains("nux") || os.contains("nix")) {
            return arm ? null : "64.so";
        }
        return null;
    }

    /**
     * Copies one library out of the jars and onto disk.
     *
     * <p>⚠️ {@code ClassLoader}, not {@code Class} — see the class note. The prefixed name is tried
     * first because that is what a non-Windows build is called ({@code libbox3d64.so}); the plain
     * one is the Windows shape.
     */
    private static Path extract(Path dir, String name) throws Exception {
        ClassLoader loader = Box3DNatives.class.getClassLoader();
        String prefixed = "lib" + name;
        InputStream in = loader.getResourceAsStream(prefixed);
        String found = prefixed;
        if (in == null) {
            in = loader.getResourceAsStream(name);
            found = name;
        }
        if (in == null) {
            throw new IllegalStateException("neither '" + prefixed + "' nor '" + name
                    + "' is on the classpath — the platform artifact is missing from the build");
        }
        Path target = dir.resolve(found);
        try (InputStream stream = in; OutputStream out = Files.newOutputStream(target)) {
            stream.transferTo(out);
        }
        target.toFile().deleteOnExit();
        return target;
    }
}

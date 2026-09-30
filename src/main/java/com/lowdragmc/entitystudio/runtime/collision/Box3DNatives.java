package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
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
            Found runtime = find("runtime" + suffix);
            Found box3d = find("box3d" + suffix);
            byte[][] libraries = {read(runtime), read(box3d)};
            String[] names = {runtime.name(), box3d.name()};
            Path dir = sharedDirectory(libraries);
            sweepOldDirectories(dir);
            // runtime first: box3d is linked against jParser's glue
            loadThroughTheBinding(place(dir, names[0], libraries[0]));
            loadThroughTheBinding(place(dir, names[1], libraries[1]));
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

    /** A library found: which loader has it, and which of its two names it goes by there. */
    private record Found(ClassLoader loader, String name) {
    }

    /**
     * Where a library is, asked of the binding's own loader first.
     *
     * <p>⚠️ {@code ClassLoader}, not {@code Class} — see the class note. And the <b>binding's</b> loader before
     * ours: in a released jar the binding and its native jars are libraries NeoForge puts in a layer below the
     * mods, and a mod's loader looks for a resource with no package only among the mods' own jars — measured on a
     * production server, ours answered "not on the classpath" for a library sitting in the jar beside the binding.
     * In a dev run everything is on one classpath and every loader finds it.
     *
     * <p>The prefixed name is tried first because that is what a non-Windows build is called
     * ({@code libbox3d64.so}); the plain one is the Windows shape.
     */
    private static Found find(String name) {
        List<ClassLoader> loaders = new ArrayList<>();
        for (ClassLoader loader : new ClassLoader[]{com.github.xpenatan.box3d.B3.class.getClassLoader(),
                Box3DNatives.class.getClassLoader(), Thread.currentThread().getContextClassLoader()}) {
            if (loader != null && !loaders.contains(loader)) {
                loaders.add(loader);
            }
        }
        for (ClassLoader loader : loaders) {
            for (String candidate : new String[]{"lib" + name, name}) {
                if (loader.getResource(candidate) != null) {
                    return new Found(loader, candidate);
                }
            }
        }
        throw new IllegalStateException("neither 'lib" + name + "' nor '" + name
                + "' is on the classpath — the platform artifact is missing from the build");
    }

    /** One library's bytes, out of the jar {@link #find} found it in. */
    private static byte[] read(Found library) throws Exception {
        InputStream in = library.loader().getResourceAsStream(library.name());
        if (in == null) {
            throw new IllegalStateException(library.name() + " was listed and could not be read");
        }
        try (InputStream stream = in) {
            return stream.readAllBytes();
        }
    }

    /**
     * <b>One directory per build of the libraries, shared by every launch</b> — named by a hash of
     * their bytes, so a launch finds the copy the last one wrote instead of writing its own.
     *
     * <p>⚠️⚠️ It used to be a fresh temporary directory per launch, deleted on exit — and Windows does
     * not delete a library a process has loaded, so every launch left two megabytes behind:
     * 4 245 directories, 8.7 GB, on the machine this was written on.
     */
    private static Path sharedDirectory(byte[][] libraries) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        for (byte[] library : libraries) {
            digest.update(library);
        }
        String hash = java.util.HexFormat.of().formatHex(digest.digest(), 0, 8);
        Path dir = Path.of(System.getProperty("java.io.tmpdir")).resolve(DIRECTORY + hash);
        Files.createDirectories(dir);
        return dir;
    }

    private static final String DIRECTORY = "es-box3d-";

    /**
     * Writes one library into the shared directory unless an intact copy is there already — through a
     * temporary file and a move, so two launches writing at once never leave a half-written library,
     * and a copy another process has loaded (which Windows will not let anybody replace) is used as is.
     */
    private static Path place(Path dir, String name, byte[] library) throws Exception {
        Path target = dir.resolve(name);
        if (Files.isRegularFile(target) && Files.size(target) == library.length) {
            return target;
        }
        Path partial = Files.createTempFile(dir, name, ".part");
        try {
            Files.write(partial, library);
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.io.IOException e) {
            if (!(Files.isRegularFile(target) && Files.size(target) == library.length)) {
                throw e;
            }
        } finally {
            Files.deleteIfExists(partial);
        }
        return target;
    }

    /**
     * Clears away the per-launch copies earlier builds left, best effort: a copy a running process has
     * loaded cannot be deleted on Windows and is skipped, and one younger than an hour is left alone in
     * case an older build is extracting into it right now.
     */
    private static void sweepOldDirectories(Path keep) {
        long cutoff = System.currentTimeMillis() - 3_600_000L;
        try (var entries = Files.newDirectoryStream(keep.getParent(), "es-box3d*")) {
            for (Path dir : entries) {
                if (dir.equals(keep) || !Files.isDirectory(dir)
                        || dir.getFileName().toString().startsWith(DIRECTORY)
                        || Files.getLastModifiedTime(dir).toMillis() > cutoff) {
                    continue;
                }
                try (var files = Files.list(dir)) {
                    for (Path file : (Iterable<Path>) files::iterator) {
                        Files.deleteIfExists(file);
                    }
                    Files.deleteIfExists(dir);
                } catch (Exception ignored) {
                    // loaded by a process still running: its turn comes after it exits
                }
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.debug("[es] could not sweep old Box3D copies", e);
        }
    }
}

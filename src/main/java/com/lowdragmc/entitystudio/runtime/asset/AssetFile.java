package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

/**
 * An asset file the editor's library wrote, read back by the reference that names it — without
 * the library. What a server loads every kind it needs from ({@link Source}).
 *
 * <p>The layout is LDLib2's {@code FileResourceProvider.serializeNBT}: {@code {type, data}}, named
 * by {@code file(./ldlib2/assets/…)}. Those three facts — the prefix, the {@code data} key and the
 * {@code type} check — are the whole contract; {@code runtime} may not name the provider itself.
 */
public final class AssetFile {

    private static final String FILE_PREFIX = "file(./ldlib2/assets/";
    private static final String FILE_SUFFIX = ")";

    /** How many asset files this process has written ({@link #write}): what makes a {@link Cache} look again at once. */
    private static final AtomicInteger WRITES = new AtomicInteger();

    private AssetFile() {}

    /** The file a library reference names, or null for a reference of any other shape. */
    @Nullable
    public static File fileFor(@Nullable String ref) {
        if (ref == null || !ref.startsWith(FILE_PREFIX) || !ref.endsWith(FILE_SUFFIX)) {
            return null;
        }
        String relative = ref.substring(FILE_PREFIX.length(), ref.length() - FILE_SUFFIX.length());
        if (relative.isEmpty() || relative.contains("..")) {
            return null;
        }
        return new File(LDLib2.getAssetsDir(), relative);
    }

    /** The reference that names {@code file}, or null when it is not under the assets directory. */
    @Nullable
    public static String refFor(File file) {
        String root = LDLib2.getAssetsDir().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/")) {
            return null;
        }
        return FILE_PREFIX + path.substring(root.length() + 1) + FILE_SUFFIX;
    }

    /** Writes an asset in the layout the editor's library reads — what a server-side fixture uses. */
    public static boolean write(File file, String type, CompoundTag data) {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            EntityStudio.LOGGER.error("[es] could not create {}", parent);
            return false;
        }
        CompoundTag nbt = new CompoundTag();
        nbt.put("data", data);
        nbt.putString("type", type);
        try {
            NbtIo.write(nbt, file.toPath());
            WRITES.incrementAndGet();
            return true;
        } catch (IOException e) {
            EntityStudio.LOGGER.error("[es] could not write the {} asset {}", type, file, e);
            return false;
        }
    }

    /** The {@code data} of an asset file of the given type, or null when it is not one or cannot be read. */
    @Nullable
    public static CompoundTag read(File file, String type) {
        try {
            CompoundTag nbt = NbtFiles.read(file.toPath());
            if (nbt == null || !type.equals(nbt.getString("type"))) {
                return null;
            }
            return nbt.getCompound("data");
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] could not read the {} asset {}", type, file, e);
            return null;
        }
    }

    /** The asset files, as a source of every kind with a file form that {@code serves} accepts. */
    public static final class Source implements AssetSource {
        private final Predicate<ESAssetKind<?>> serves;
        private final Map<ESAssetKind<?>, Cache<?>> caches = new ConcurrentHashMap<>();

        public Source(Predicate<ESAssetKind<?>> serves) {
            this.serves = serves;
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind.fileType() == null || !serves.test(kind)) {
                return null;
            }
            return kind.cast(caches.computeIfAbsent(kind, k -> new Cache<>(k.fileType(), k::decode))
                    .get(ref));
        }

        /** Every {@code <name>.<type>.nbt} under the assets directory, at any depth. */
        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            File root = LDLib2.getAssetsDir();
            if (kind.fileType() == null || !serves.test(kind) || !root.isDirectory()) {
                return List.of();
            }
            String suffix = "." + kind.fileType() + ".nbt";
            List<String> refs = new ArrayList<>();
            try (var files = Files.walk(root.toPath())) {
                files.filter(path -> path.getFileName().toString().endsWith(suffix))
                        .forEach(path -> {
                            String ref = refFor(path.toFile());
                            if (ref != null) {
                                refs.add(ref);
                            }
                        });
            } catch (IOException | UncheckedIOException e) {
                EntityStudio.LOGGER.warn("[es] could not list the {} assets", kind.fileType(), e);
            }
            return refs;
        }
    }

    /**
     * Decoded assets by reference, re-read when the file's timestamp moves — so an edit saved
     * while an integrated server runs is picked up, and a crowd of a thousand reads one file once.
     *
     * <p>The timestamp is looked at no more often than once a tick per asset ({@link #RECHECK_NANOS}): every script
     * component asks for its graph every tick, which was two file stats per component per tick. A file written through
     * {@link #write} is seen at once; one saved some other way (the editor's library) within the tick. Safe from any
     * thread, and a file is read outside any lock, so a preload reading a large clip on a worker holds up nobody else.
     */
    public static final class Cache<T> {
        private static final long RECHECK_NANOS = 50_000_000L;

        private record Entry<T>(long modified, T asset, long checkedAt, int writes) {}

        private final String type;
        private final BiFunction<String, CompoundTag, T> decode;
        private final Map<String, Entry<T>> parsed = new ConcurrentHashMap<>();

        public Cache(String type, Function<CompoundTag, T> decode) {
            this(type, (ref, data) -> decode.apply(data));
        }

        /**
         * For an asset whose identity is its file name, such as a gameplay effect, whose id is the reference that
         * names it rather than a field in the payload. Renaming the file renames the thing, and nothing in it has to
         * be kept in agreement.
         */
        public Cache(String type, BiFunction<String, CompoundTag, T> decode) {
            this.type = type;
            this.decode = decode;
        }

        @Nullable
        public T get(String ref) {
            long now = System.nanoTime();
            int writes = WRITES.get();
            Entry<T> known = parsed.get(ref);
            if (known != null && known.writes() == writes && now - known.checkedAt() < RECHECK_NANOS) {
                return known.asset();
            }
            File file = fileFor(ref);
            if (file == null || !file.isFile()) {
                parsed.remove(ref);
                return null;
            }
            long modified = file.lastModified();
            if (known != null && known.modified() == modified) {
                parsed.replace(ref, known, new Entry<>(modified, known.asset(), now, writes));
                return known.asset();
            }
            CompoundTag data = read(file, type);
            T asset = data == null ? null : decode.apply(ref, data);
            if (asset == null) {
                return null;
            }
            Entry<T> mine = new Entry<>(modified, asset, now, writes);
            // one asset, one instance: another thread that read the same version keeps its value, and one that looked
            // at the file after this one did read what is there now
            return parsed.compute(
                            ref,
                            (key, was) -> was != null && (was.modified() == modified || was.checkedAt() - now > 0)
                                    ? was
                                    : mine)
                    .asset();
        }

        public void clear() {
            parsed.clear();
        }
    }
}

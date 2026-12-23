package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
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

    /** How long a file found unchanged is not looked at again: a tick. */
    public static final long RECHECK_NANOS = 50_000_000L;

    /** How many asset files this process has written ({@link #wrote}): what makes a {@link Cache} look again at once. */
    private static final AtomicInteger WRITES = new AtomicInteger();

    private AssetFile() {}

    /**
     * The file a library reference names, or null for a reference of any other shape: in its namespace's folder
     * ({@link AssetFolders}), which for a mounted namespace is not under the assets directory.
     */
    @Nullable
    public static File fileFor(@Nullable String ref) {
        if (ref == null || !ref.startsWith(FILE_PREFIX) || !ref.endsWith(FILE_SUFFIX)) {
            return null;
        }
        String relative = ref.substring(FILE_PREFIX.length(), ref.length() - FILE_SUFFIX.length());
        if (relative.isEmpty() || relative.contains("..")) {
            return null;
        }
        return AssetFolders.fileAt(relative);
    }

    /** The reference that names {@code file}, or null when it is in no namespace's folder. */
    @Nullable
    public static String refFor(File file) {
        String path = AssetFolders.libraryPathOf(file);
        return path == null ? null : FILE_PREFIX + path + FILE_SUFFIX;
    }

    /** Writes an asset in the layout the editor's library reads — what a server-side fixture uses. */
    public static boolean write(File file, String type, CompoundTag data) {
        if (refusesWrite(file)) {
            return false;
        }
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
            wrote();
            return true;
        } catch (IOException e) {
            EntityStudio.LOGGER.error("[es] could not write the {} asset {}", type, file, e);
            return false;
        }
    }

    /** An asset file was written here: whatever looks at files no more often than once a tick looks again at once. */
    public static void wrote() {
        WRITES.incrementAndGet();
    }

    /** Moves with every {@link #wrote}. */
    public static int writes() {
        return WRITES.get();
    }

    /**
     * Whether {@code file} is only in a mod's jar or a resource pack, said in the log: written, it would quietly become
     * the game folder's copy lying over theirs. Every writer of a file in a namespace asks.
     */
    public static boolean refusesWrite(File file) {
        if (!AssetFiles.isReadOnly(file)) {
            return false;
        }
        EntityStudio.LOGGER.error("[es] {} is from {} and cannot be written", file, AssetFiles.sourceOf(file));
        return true;
    }

    /**
     * An NBT file through its namespace's layers ({@link AssetFiles}): the one in its folder, else the topmost pack's —
     * a mod's jar or a resource pack. Null when no layer holds it. Not {@link AssetFiles#readNbt}: a file in its folder
     * is read buffered ({@link NbtFiles}).
     */
    @Nullable
    public static CompoundTag readNbt(File file) throws IOException {
        if (file.isFile()) {
            return NbtFiles.read(file.toPath());
        }
        if (!AssetFiles.isFile(file)) {
            return null;
        }
        return NbtFiles.read(AssetFiles.open(file), file);
    }

    /**
     * Every file under {@code folder} through the layers, at any depth, whose name ends with {@code suffix}, each with
     * its path below {@code folder} ({@code a/b.x}).
     */
    public static void walk(File folder, String suffix, BiConsumer<String, File> into) {
        walk(folder, "", suffix, into);
    }

    private static void walk(File folder, String prefix, String suffix, BiConsumer<String, File> into) {
        for (FileUtility.DirEntry entry : AssetFiles.list(folder)) {
            File file = entry.file();
            String path = prefix + file.getName();
            if (entry.directory()) {
                walk(file, path + "/", suffix, into);
            } else if (entry.regularFile() && file.getName().endsWith(suffix)) {
                into.accept(path, file);
            }
        }
    }

    /** The {@code data} of an asset file of the given type, or null when it is not one or cannot be read. */
    @Nullable
    public static CompoundTag read(File file, String type) {
        try {
            CompoundTag nbt = readNbt(file);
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

        @Override
        public void release(ESAssetKind<?> kind, String ref) {
            Cache<?> cache = caches.get(kind);
            if (cache != null) {
                cache.release(ref);
            }
        }

        @Override
        public void keep(ESAssetKind<?> kind, String ref) {
            Cache<?> cache = caches.get(kind);
            if (cache != null) {
                cache.keep(ref);
            }
        }

        /**
         * Every {@code <name>.<type>.nbt} in every namespace's folder ({@link AssetFolders#all}), at any depth, what
         * the packs hold there included.
         */
        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            if (kind.fileType() == null || !serves.test(kind)) {
                return List.of();
            }
            String suffix = "." + kind.fileType() + ".nbt";
            List<String> refs = new ArrayList<>();
            for (File folder : AssetFolders.all().values()) {
                walk(folder, suffix, (path, file) -> {
                    String ref = refFor(file);
                    if (ref != null) {
                        refs.add(ref);
                    }
                });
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
        /** {@code asset} held, or {@code released} for it once {@link #release} let go of it. */
        private record Entry<T>(
                long modified, @Nullable T asset, @Nullable WeakReference<T> released, long checkedAt, int writes) {

            @Nullable
            T held() {
                return released == null ? asset : released.get();
            }

            Entry<T> checked(long now, int writes) {
                return new Entry<>(modified, asset, released, now, writes);
            }
        }

        /** A version of a file that would not read: its timestamp and length, and this process's writes as it was read. */
        private record Unreadable(long modified, long length, int writes) {}

        private final String type;
        private final BiFunction<String, CompoundTag, T> decode;
        private final Map<String, Entry<T>> parsed = new ConcurrentHashMap<>();
        /**
         * Read once and not again until the file changes: asked every tick, a file left half written would be read and
         * warned about every tick. The length as well as the timestamp, as a write that finishes within the timestamp's
         * millisecond still changes how long the file is.
         */
        private final Map<String, Unreadable> unreadable = new ConcurrentHashMap<>();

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
            int writes = writes();
            Entry<T> known = parsed.get(ref);
            T held = known == null ? null : known.held();
            if (known != null && held == null) {
                parsed.remove(ref, known);
                known = null;
            }
            if (known != null && known.writes() == writes && now - known.checkedAt() < RECHECK_NANOS) {
                return held;
            }
            File file = fileFor(ref);
            // in its namespace's folder, or else in the packs (a mod's jar): those are stamped by their last reload
            if (file == null || !AssetFiles.isFile(file)) {
                parsed.remove(ref);
                return null;
            }
            long modified = AssetFiles.lastModified(file);
            if (known != null && known.modified() == modified) {
                parsed.replace(ref, known, known.checked(now, writes));
                return held;
            }
            Unreadable version = new Unreadable(modified, AssetFiles.length(file), writes);
            if (version.equals(unreadable.get(ref))) {
                return null;
            }
            CompoundTag data = read(file, type);
            if (data == null) {
                unreadable.put(ref, version);
                return null;
            }
            unreadable.remove(ref);
            T asset = decode.apply(ref, data);
            if (asset == null) {
                return null;
            }
            Entry<T> mine = new Entry<>(modified, asset, null, now, writes);
            // one asset, one instance: another thread that read the same version keeps its value, and one that looked
            // at the file after this one did read what is there now
            Entry<T> kept = parsed.compute(
                    ref,
                    (key, was) -> was != null
                                    && was.held() != null
                                    && (was.modified() == modified || was.checkedAt() - now > 0)
                            ? was
                            : mine);
            T keptAsset = kept.held();
            return keptAsset != null ? keptAsset : asset;
        }

        /** Stops holding {@code ref}'s asset: still handed out while anything else holds it, read again once not. */
        public void release(String ref) {
            parsed.computeIfPresent(ref, (key, entry) -> {
                T held = entry.held();
                return held == null
                        ? null
                        : new Entry<>(
                                entry.modified(), null, new WeakReference<>(held), entry.checkedAt(), entry.writes());
            });
        }

        /** Holds what {@link #release} let go of again, if it is still around. */
        public void keep(String ref) {
            parsed.computeIfPresent(ref, (key, entry) -> {
                T held = entry.held();
                return held == null
                        ? null
                        : new Entry<>(entry.modified(), held, null, entry.checkedAt(), entry.writes());
            });
        }

        public void clear() {
            parsed.clear();
            unreadable.clear();
        }
    }
}

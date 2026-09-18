package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * An asset file the editor's library wrote, read back by the reference that names it — without
 * the library. What a server uses for the few assets it does need (doc 24 §4.6): a script, a
 * montage, a skeleton, and the clips any of a montage's slots name.
 *
 * <p>The layout is LDLib2's {@code FileResourceProvider.serializeNBT}: {@code {type, data}}, named
 * by {@code file(./ldlib2/assets/…)}. Those three facts — the prefix, the {@code data} key and the
 * {@code type} check — are the whole contract; {@code runtime} may not name the provider itself.
 */
public final class AssetFile {

    private static final String FILE_PREFIX = "file(./ldlib2/assets/";
    private static final String FILE_SUFFIX = ")";

    private AssetFile() {
    }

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
            CompoundTag nbt = NbtIo.read(file.toPath());
            if (nbt == null || !type.equals(nbt.getString("type"))) {
                return null;
            }
            return nbt.getCompound("data");
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] could not read the {} asset {}", type, file, e);
            return null;
        }
    }

    /**
     * Decoded assets by reference, re-read when the file's timestamp moves — so an edit saved
     * while an integrated server runs is picked up, and a crowd of a thousand reads one file once.
     */
    public static final class Cache<T> {
        private record Entry<T>(long modified, T asset) {
        }

        private final String type;
        private final java.util.function.BiFunction<String, CompoundTag, T> decode;
        private final Map<String, Entry<T>> parsed = new HashMap<>();

        public Cache(String type, Function<CompoundTag, T> decode) {
            this(type, (ref, data) -> decode.apply(data));
        }

        /**
         * For an asset whose <b>identity is its file name</b> — a gameplay effect, whose id is the
         * reference that names it rather than a field inside the payload. Renaming such a file
         * renames the thing, and nothing in it has to be kept in agreement.
         */
        public Cache(String type, java.util.function.BiFunction<String, CompoundTag, T> decode) {
            this.type = type;
            this.decode = decode;
        }

        @Nullable
        public synchronized T get(String ref) {
            File file = fileFor(ref);
            if (file == null || !file.isFile()) {
                return null;
            }
            long modified = file.lastModified();
            Entry<T> known = parsed.get(ref);
            if (known != null && known.modified() == modified) {
                return known.asset();
            }
            CompoundTag data = read(file, type);
            T asset = data == null ? null : decode.apply(ref, data);
            if (asset != null) {
                parsed.put(ref, new Entry<>(modified, asset));
            }
            return asset;
        }

        public synchronized void clear() {
            parsed.clear();
        }
    }
}

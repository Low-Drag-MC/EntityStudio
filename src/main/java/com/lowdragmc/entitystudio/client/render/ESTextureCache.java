package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.AssetNames;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;

/**
 * Texture registry: resolves an imported texture name to a live GPU texture by
 * loading the PNG/JPG that {@code SourceCache} wrote to {@code cache/<uuid>/textures/} — or, for a
 * path reference, the file it names — and registering it as a {@link DynamicTexture}.
 * Falls back to the missing texture (checkerboard) when the file is absent or unreadable.
 */
public final class ESTextureCache {
    /** Concurrent: a preload asks from its worker whether a texture is in yet ({@link #prefetch}). */
    private static final Map<String, ResourceLocation> CACHE = new ConcurrentHashMap<>();
    /** Failed lookups retry after a cooldown instead of being cached forever — the texture
     * file may simply not be written yet on first resolution (import race). */
    private static final Map<String, Long> MISS_UNTIL = new HashMap<>();

    private static final long MISS_RETRY_NANOS = 2_000_000_000L;

    private static final String PATH = "preview/";

    /**
     * Textures {@linkplain #release released}, by when each was last drawn. A texture is a name, held by nothing a
     * collector could follow, so "still in use" is "drawn lately": one not drawn for {@link #RELEASE_AFTER_NANOS} is
     * deleted, and read from its file again if anything draws it after.
     */
    private static final Map<String, Long> RELEASED = new HashMap<>();

    private static final long RELEASE_AFTER_NANOS = 30_000_000_000L;

    private ESTextureCache() {}

    public static ResourceLocation get(String textureName) {
        ResourceLocation cached = CACHE.get(textureName);
        if (cached != null) {
            if (!RELEASED.isEmpty()) {
                RELEASED.computeIfPresent(textureName, (name, drawn) -> System.nanoTime());
            }
            return cached;
        }
        long now = System.nanoTime();
        Long missUntil = MISS_UNTIL.get(textureName);
        if (missUntil != null && now < missUntil) {
            return MissingTextureAtlasSprite.getLocation();
        }
        ResourceLocation loaded = load(textureName);
        if (MissingTextureAtlasSprite.getLocation().equals(loaded)) {
            MISS_UNTIL.put(textureName, now + MISS_RETRY_NANOS);
        } else {
            CACHE.put(textureName, loaded);
            MISS_UNTIL.remove(textureName);
        }
        return loaded;
    }

    /**
     * Finds and decodes a texture now, on any thread, for the render thread to upload — what a preload does ahead of the
     * first draw (doc 66). Null when it is in already or there is no such file: a miss is left for the draw to find.
     */
    @Nullable
    public static Prefetched prefetch(String textureName) {
        if (CACHE.containsKey(textureName)) {
            return null;
        }
        File file = findTexture(textureName);
        if (file == null) {
            return null;
        }
        try (var in = AssetFiles.open(file)) {
            return new Prefetched(textureName, file, decode(in));
        } catch (Exception e) {
            return null; // the draw reads it again and says why
        }
    }

    /** A texture decoded ahead: uploaded on the render thread, or discarded if that never comes. */
    public static final class Prefetched {
        private final String textureName;
        private final File file;

        @Nullable
        private NativeImage image;

        private Prefetched(String textureName, File file, NativeImage image) {
            this.textureName = textureName;
            this.file = file;
            this.image = image;
        }

        /** Render thread. */
        public void upload() {
            NativeImage decoded = image;
            image = null;
            if (decoded == null) {
                return;
            }
            if (CACHE.containsKey(textureName)) {
                decoded.close();
                return;
            }
            CACHE.put(textureName, register(file, decoded));
            MISS_UNTIL.remove(textureName);
        }

        public void discard() {
            NativeImage decoded = image;
            image = null;
            if (decoded != null) {
                decoded.close();
            }
        }
    }

    /** Drops all cached registrations, e.g. after a reimport overwrote texture files. */
    public static void clear() {
        for (ResourceLocation location : CACHE.values()) {
            if (!location.equals(MissingTextureAtlasSprite.getLocation())) {
                Minecraft.getInstance().getTextureManager().release(location);
            }
        }
        CACHE.clear();
        MISS_UNTIL.clear();
        RELEASED.clear();
    }

    /** Lets the texture go once nothing has drawn it for a while (doc 66 §7.1). Render thread. */
    public static void release(String textureName) {
        if (CACHE.containsKey(textureName)) {
            RELEASED.put(textureName, System.nanoTime());
        }
    }

    /** Keeps it again: a later preload of what was unloaded. Render thread. */
    public static void keep(String textureName) {
        RELEASED.remove(textureName);
    }

    /** Deletes every released texture not drawn lately. Render thread, between frames. */
    public static void sweep() {
        if (RELEASED.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        RELEASED.entrySet().removeIf(entry -> {
            if (now - entry.getValue() < RELEASE_AFTER_NANOS) {
                return false;
            }
            ResourceLocation location = CACHE.remove(entry.getKey());
            if (location != null && !location.equals(MissingTextureAtlasSprite.getLocation())) {
                Minecraft.getInstance().getTextureManager().release(location);
            }
            return true;
        });
    }

    /** How many textures are resident. */
    public static int size() {
        return CACHE.size();
    }

    /** Whether a texture is one of the files this holds: its pixels change only when it is read again, as a new object. */
    public static boolean isFile(ResourceLocation texture) {
        return texture.getNamespace().equals(EntityStudio.MODID)
                && texture.getPath().startsWith(PATH);
    }

    private static ResourceLocation load(String textureName) {
        // The name goes to the lookup as the model spells it. Reducing it to ASCII here first made
        // non-ASCII names unfindable: the importer writes them as they are (AssetNames.fileSafe
        // keeps letters of any script), the lookup asked for ____.png, and the model rendered
        // untextured, which reads as a material or shader fault, not a name.
        File file = findTexture(textureName);
        if (file == null) {
            // debug, not warn: misses retry every 2s (import races resolve themselves)
            EntityStudio.LOGGER.debug("Preview texture '{}' not found in any cache", textureName);
            return MissingTextureAtlasSprite.getLocation();
        }
        try (var in = AssetFiles.open(file)) {
            return register(file, decode(in));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to load preview texture {}", file, e);
            return MissingTextureAtlasSprite.getLocation();
        }
    }

    /**
     * A PNG or a JPEG, the two glTF allows, told apart by their bytes: a glTF need not say which an image is, and the
     * file is then named as a PNG. {@link NativeImage#read} takes a PNG alone.
     */
    static NativeImage decode(InputStream in) throws IOException {
        ByteBuffer bytes = TextureUtil.readResource(in);
        try {
            bytes.flip();
            boolean jpeg = bytes.limit() > 2 && bytes.get(0) == (byte) 0xFF && bytes.get(1) == (byte) 0xD8;
            return jpeg ? decodeJpeg(bytes) : NativeImage.read(bytes);
        } finally {
            MemoryUtil.memFree(bytes);
        }
    }

    private static NativeImage decodeJpeg(ByteBuffer bytes) throws IOException {
        int[] width = new int[1];
        int[] height = new int[1];
        ByteBuffer rgba = STBImage.stbi_load_from_memory(bytes, width, height, new int[1], 4);
        if (rgba == null) {
            throw new IOException("Could not load image: " + STBImage.stbi_failure_reason());
        }
        try {
            NativeImage image = new NativeImage(width[0], height[0], false);
            IntBuffer pixels = rgba.asIntBuffer();
            for (int y = 0; y < height[0]; y++) {
                for (int x = 0; x < width[0]; x++) {
                    image.setPixelRGBA(x, y, pixels.get());
                }
            }
            return image;
        } finally {
            STBImage.stbi_image_free(rgba);
        }
    }

    private static ResourceLocation register(File file, NativeImage image) {
        // Reduced only here, because a ResourceLocation cannot hold anything else. Qualified by
        // the file's path, or two non-ASCII names would reduce to one location and the second
        // registration would replace the first (AssetNames.asciiPath).
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID, PATH + AssetNames.asciiPath(file.getName(), file.getAbsolutePath()));
        Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
        return location;
    }

    /**
     * The file a texture reference names: a path reference ({@code file(...)}) is that file, which is
     * how a material imported as a separate asset binds the texture written next to it; anything else
     * is a name, looked up in every source cache's textures folder ({@code cache/<uuid>/textures/}), every
     * namespace's cache ({@link AssetFolders#importCaches}).
     *
     * <p>Through the same naming rule the importer wrote with. A material stores the texture's name as it was in the
     * model file; the file on disk is that name made filesystem-safe. Asking for the raw name worked only where the two
     * coincide, which for an uppercase name is "on Windows but not on Linux" and for a non-ASCII one is nowhere.
     */
    @Nullable
    private static File findTexture(String textureName) {
        if (IResourcePath.parse(textureName) instanceof FilePath path) {
            return AssetFiles.isFile(path.file) ? path.file : null;
        }
        String stem = AssetNames.fileSafe(textureName);
        if (stem.isEmpty()) return null;
        for (File cacheRoot : AssetFolders.importCaches()) {
            for (FileUtility.DirEntry uuidDir : AssetFiles.list(cacheRoot)) {
                if (!uuidDir.directory()) continue;
                File texturesDir = new File(uuidDir.file(), "textures");
                for (String candidate : new String[] {stem, stem + ".png", stem + ".jpg"}) {
                    File file = new File(texturesDir, candidate);
                    if (AssetFiles.isFile(file)) return file;
                }
            }
        }
        return null;
    }
}

package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Texture registry: resolves an imported texture name to a live GPU texture by
 * loading the PNG/JPG that {@code SourceCache} wrote to {@code cache/<uuid>/textures/} and
 * registering it as a {@link DynamicTexture}.
 * Falls back to the missing texture (checkerboard) when the file is absent or unreadable.
 */
public final class ESTextureCache {
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();
    /** Failed lookups retry after a cooldown instead of being cached forever — the texture
     * file may simply not be written yet on first resolution (import race). */
    private static final Map<String, Long> MISS_UNTIL = new HashMap<>();
    private static final long MISS_RETRY_NANOS = 2_000_000_000L;

    private ESTextureCache() {
    }

    public static ResourceLocation get(String textureName) {
        ResourceLocation cached = CACHE.get(textureName);
        if (cached != null) return cached;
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

    /** Drops all cached registrations, e.g. after a reimport overwrote texture files. */
    public static void clear() {
        for (ResourceLocation location : CACHE.values()) {
            if (!location.equals(MissingTextureAtlasSprite.getLocation())) {
                Minecraft.getInstance().getTextureManager().release(location);
            }
        }
        CACHE.clear();
        MISS_UNTIL.clear();
    }

    private static ResourceLocation load(String textureName) {
        // must mirror SourceCache's texture file naming
        String fileName = textureName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        File file = findTexture(fileName);
        if (file == null) {
            // debug, not warn: misses retry every 2s (import races resolve themselves)
            EntityStudio.LOGGER.debug("Preview texture '{}' not found in any cache", textureName);
            return MissingTextureAtlasSprite.getLocation();
        }
        try (var in = new FileInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID,
                    "preview/" + file.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_"));
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
            return location;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to load preview texture {}", file, e);
            return MissingTextureAtlasSprite.getLocation();
        }
    }

    /**
     * Searches every source cache's textures folder ({@code cache/<uuid>/textures/}).
     *
     * <p><b>Through the same naming rule the importer wrote with.</b> A material stores the
     * texture's name as it was in the model file; the file on disk is that name made
     * filesystem-safe. Asking for the raw name worked only where the two happened to coincide —
     * which for an uppercase name is "on Windows but not on Linux", and for a non-ASCII one is
     * nowhere. The symptom is an untextured model, which reads as a shader or material problem.
     *
     * <p>The raw name is still tried, because a cache written before this is still on somebody's
     * disk and the file in it may legitimately be named that way.
     */
    @Nullable
    private static File findTexture(String fileName) {
        File cacheRoot = new File(LDLib2.getAssetsDir(), "entitystudio/cache");
        File[] uuidDirs = cacheRoot.listFiles(File::isDirectory);
        if (uuidDirs == null) return null;
        String safe = com.lowdragmc.entitystudio.core.io.AssetNames.fileSafe(fileName);
        for (File uuidDir : uuidDirs) {
            File texturesDir = new File(uuidDir, "textures");
            for (String stem : safe.equals(fileName) ? new String[]{safe}
                    : new String[]{safe, fileName}) {
                for (String candidate : new String[]{stem, stem + ".png", stem + ".jpg"}) {
                    File file = new File(texturesDir, candidate);
                    if (file.isFile()) return file;
                }
            }
        }
        return null;
    }
}

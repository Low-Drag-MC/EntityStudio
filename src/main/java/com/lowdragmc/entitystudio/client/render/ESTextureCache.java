package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Texture registry: resolves an imported texture name to a live GPU texture by
 * loading the PNG/JPG that {@code SourceCache} wrote to {@code cache/<uuid>/textures/} — or, for a
 * path reference, the file it names — and registering it as a {@link DynamicTexture}.
 * Falls back to the missing texture (checkerboard) when the file is absent or unreadable.
 */
public final class ESTextureCache {
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();
    /** Failed lookups retry after a cooldown instead of being cached forever — the texture
     * file may simply not be written yet on first resolution (import race). */
    private static final Map<String, Long> MISS_UNTIL = new HashMap<>();

    private static final long MISS_RETRY_NANOS = 2_000_000_000L;

    private ESTextureCache() {}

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
        // ⚠️ The name goes to the lookup AS THE MODEL SPELLS IT. Reducing it to ASCII here first
        // is what made a texture called 大黑蜘蛛 unfindable: the importer writes 大黑蜘蛛.png
        // (AssetNames.fileSafe keeps letters of any script), the lookup asked for ____.png, and
        // the spider rendered untextured — which reads as a material or shader fault, not a name.
        File file = findTexture(textureName);
        if (file == null) {
            // debug, not warn: misses retry every 2s (import races resolve themselves)
            EntityStudio.LOGGER.debug("Preview texture '{}' not found in any cache", textureName);
            return MissingTextureAtlasSprite.getLocation();
        }
        try (var in = new FileInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            // …and only HERE is it reduced, because a ResourceLocation cannot hold anything else.
            // Qualified by the file's path, or two non-ASCII names would reduce to one location
            // and the second registration would replace the first (AssetNames.asciiPath).
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                    EntityStudio.MODID,
                    "preview/"
                            + com.lowdragmc.entitystudio.core.io.AssetNames.asciiPath(
                                    file.getName(), file.getAbsolutePath()));
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(image));
            return location;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to load preview texture {}", file, e);
            return MissingTextureAtlasSprite.getLocation();
        }
    }

    /**
     * The file a texture reference names: a path reference ({@code file(...)}) is that file, which is
     * how a material imported as a separate asset binds the texture written next to it; anything else
     * is a name, looked up in every source cache's textures folder ({@code cache/<uuid>/textures/}).
     *
     * <p><b>Through the same naming rule the importer wrote with.</b> A material stores the
     * texture's name as it was in the model file; the file on disk is that name made
     * filesystem-safe. Asking for the raw name worked only where the two happened to coincide —
     * which for an uppercase name is "on Windows but not on Linux", and for a non-ASCII one is
     * nowhere. The symptom is an untextured model, which reads as a shader or material problem.
     *
     * <p>The raw name and the ASCII form this used to write are still tried, because a cache
     * written before either fix is still on somebody's disk — {@code AssetNames.fileCandidates}
     * is that whole order, in one place, so the two sides cannot drift apart again.
     */
    @Nullable
    private static File findTexture(String textureName) {
        if (IResourcePath.parse(textureName) instanceof FilePath path) {
            return path.file.isFile() ? path.file : null;
        }
        File cacheRoot = new File(LDLib2.getAssetsDir(), "entitystudio/cache");
        File[] uuidDirs = cacheRoot.listFiles(File::isDirectory);
        if (uuidDirs == null) return null;
        var stems = com.lowdragmc.entitystudio.core.io.AssetNames.fileCandidates(textureName);
        for (File uuidDir : uuidDirs) {
            File texturesDir = new File(uuidDir, "textures");
            for (String stem : stems) {
                for (String candidate : new String[] {stem, stem + ".png", stem + ".jpg"}) {
                    File file = new File(texturesDir, candidate);
                    if (file.isFile()) return file;
                }
            }
        }
        return null;
    }
}

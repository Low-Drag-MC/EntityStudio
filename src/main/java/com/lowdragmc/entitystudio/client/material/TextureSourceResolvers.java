package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.PlayerSkinTexture;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSource;
import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.UnknownTextureSource;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * How each kind of {@link TextureSource} becomes pixels on this side — the client half of
 * {@code TextureSourceTypes}, the way {@code ComponentDrawers} is the client half of the component
 * registry (design doc 48 §5.1). An add-on registers its resolver here next to its type; nothing in
 * the drawing code names a kind.
 *
 * <p>A resolver is asked per draw and is never cached by binding: the same binding on two
 * bodies can be two textures (two players' skins). One that cannot answer, and a kind with no
 * resolver at all, draws white and says so once — Unreal's {@code GWhiteTexture} for a texture
 * parameter whose texture is missing.
 */
public final class TextureSourceResolvers {

    /** Turns one kind of source into a texture for one draw. */
    @FunctionalInterface
    public interface Resolver<S extends TextureSource> {
        /** @return the texture and the part of it the UVs cover; null for "cannot", which draws white */
        @Nullable
        ResolvedTexture resolve(S source, MaterialDrawContext context);
    }

    private static final Map<String, Resolver<?>> BY_ID = new ConcurrentHashMap<>();
    /** The kinds {@linkplain #registerFixed registered fixed}. */
    private static final Set<String> FIXED = ConcurrentHashMap.newKeySet();

    private static final Set<String> UNRESOLVED_REPORTED = ConcurrentHashMap.newKeySet();

    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "white");
    private static final ResourceLocation BLACK = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "black");
    /** What a World UI source shows before its first picture exists: nothing, rather than the missing texture for a frame. */
    private static final ResourceLocation NO_PICTURE_YET =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_ui_no_picture");

    private static final Set<ResourceLocation> SOLIDS_REGISTERED = ConcurrentHashMap.newKeySet();

    /** Answers already made, so resolving the same texture every frame allocates nothing; bounded, never stale. */
    private static final Map<ResolvedTexture.Filter, Map<ResourceLocation, ResolvedTexture>> WHOLE =
            new EnumMap<>(ResolvedTexture.Filter.class);

    private static final Map<TextureAtlasSprite, ResolvedTexture> SPRITES = new ConcurrentHashMap<>();
    private static final int KEPT = 1024;

    static {
        for (ResolvedTexture.Filter filter : ResolvedTexture.Filter.values()) {
            WHOLE.put(filter, new ConcurrentHashMap<>());
        }
    }

    private TextureSourceResolvers() {}

    /** A kind whose answer may differ from draw to draw: asked every time, for every body (a player's skin). */
    public static <S extends TextureSource> void register(TextureSourceType<S> type, Resolver<S> resolver) {
        BY_ID.put(type.id(), resolver);
        FIXED.remove(type.id());
    }

    /**
     * A kind whose answer for a source is the same for every draw and every body until the resources reload (a game
     * texture, an atlas sprite): a material binding only kinds like it may be worked out once and kept between frames
     * ({@code MaterialPassCache}, doc 79 §6.9). Kept, it is still worked out afresh every so often.
     */
    public static <S extends TextureSource> void registerFixed(TextureSourceType<S> type, Resolver<S> resolver) {
        BY_ID.put(type.id(), resolver);
        FIXED.add(type.id());
    }

    /**
     * Whether a binding resolves the same for every draw until the resources reload: unbound, a texture file, or a
     * source of a {@linkplain #registerFixed fixed} kind.
     */
    public static boolean fixed(TextureBinding binding) {
        if (binding.isEmpty()) {
            return true;
        }
        TextureSource source = binding.source();
        return source == null || !(source instanceof UnknownTextureSource) && FIXED.contains(binding.sourceId());
    }

    /** The whole of a texture, filtered as asked — one shared answer per texture, for a resolver to return. */
    public static ResolvedTexture whole(ResourceLocation texture, ResolvedTexture.Filter filter) {
        Map<ResourceLocation, ResolvedTexture> known = WHOLE.get(filter);
        ResolvedTexture resolved = known.get(texture);
        if (resolved == null) {
            if (known.size() >= KEPT) {
                known.clear();
            }
            resolved = ResolvedTexture.of(texture, filter);
            known.put(texture, resolved);
        }
        return resolved;
    }

    /** One sprite of an atlas — one shared answer per sprite; a reload makes new sprites, and so new answers. */
    public static ResolvedTexture sprite(TextureAtlasSprite sprite) {
        ResolvedTexture resolved = SPRITES.get(sprite);
        if (resolved == null) {
            if (SPRITES.size() >= KEPT) {
                SPRITES.clear();
            }
            resolved = new ResolvedTexture(
                    sprite.atlasLocation(),
                    sprite.getU0(),
                    sprite.getV0(),
                    sprite.getU1(),
                    sprite.getV1(),
                    ResolvedTexture.Filter.AS_IS);
            SPRITES.put(sprite, resolved);
        }
        return resolved;
    }

    /**
     * The texture a binding draws for this draw.
     *
     * @param unbound what the parameter's shader samples while nothing is bound
     * @return never null; a texture the texture manager owns
     */
    @SuppressWarnings("unchecked")
    public static ResolvedTexture resolve(
            TextureBinding binding, MaterialParam.UnboundTexture unbound, MaterialDrawContext context) {
        if (binding.isEmpty()) {
            return whole(
                    switch (unbound) {
                        case MISSING -> MissingTextureAtlasSprite.getLocation();
                        case WHITE -> white();
                        case BLACK -> black();
                    },
                    ResolvedTexture.Filter.AS_IS);
        }
        TextureSource source = binding.source();
        if (source == null) {
            return whole(ESTextureCache.get(binding.ref()), ResolvedTexture.Filter.AS_IS);
        }
        // A source read before its kind was registered stays the stand-in it was read as; handing that
        // to the kind's resolver would be a ClassCastException in the middle of a draw
        Resolver<TextureSource> resolver =
                source instanceof UnknownTextureSource ? null : (Resolver<TextureSource>) BY_ID.get(binding.sourceId());
        ResolvedTexture resolved = null;
        try {
            resolved = resolver == null ? null : resolver.resolve(source, context);
        } catch (RuntimeException e) {
            // an add-on's resolver throwing is a white texture and one log line, not a crashed client
            if (UNRESOLVED_REPORTED.add(binding.sourceId() + "#threw")) {
                EntityStudio.LOGGER.warn(
                        "[es] the texture source '{}' threw while resolving — drawn white", binding.sourceId(), e);
            }
        }
        if (resolved != null) {
            return resolved;
        }
        if (UNRESOLVED_REPORTED.add(binding.sourceId())) {
            EntityStudio.LOGGER.warn(
                    "[es] a material binds the texture source '{}', which {} — drawn white",
                    binding.sourceId(),
                    resolver == null ? "this client has no resolver for" : "could not answer");
        }
        return whole(white(), ResolvedTexture.Filter.AS_IS);
    }

    /** The built-in kinds' resolvers, from client setup. */
    public static void registerBuiltins() {
        register(
                BuiltinTextureSources.PLAYER_SKIN,
                (source, context) -> whole(PlayerSkinTexture.resolve(context), ResolvedTexture.Filter.AS_IS));
        register(
                BuiltinTextureSources.WORLD_UI,
                (source, context) -> whole(worldUi(context), ResolvedTexture.Filter.AS_IS));
        registerFixed(BuiltinTextureSources.WHITE, (source, context) -> whole(white(), ResolvedTexture.Filter.AS_IS));
        // a game texture is filtered the way vanilla's render types ask theirs to be, every time it is used
        registerFixed(
                GameTextureSource.TYPE,
                (source, context) -> whole(
                        source.location(),
                        source.blur() ? ResolvedTexture.Filter.LINEAR : ResolvedTexture.Filter.NEAREST));
        // a reload makes new sprites: what was kept goes with the programs the reload rebuilds (ShaderPrograms.epoch)
        registerFixed(AtlasSpriteSource.TYPE, (source, context) -> {
            // Through the texture manager, not the model manager: its getAtlas throws on an atlas it
            // does not own (particles, paintings, a mod's own, a typo in the editor's row), mid-draw
            if (!(Minecraft.getInstance().getTextureManager().getTexture(source.atlas(), null)
                    instanceof TextureAtlas atlas)) {
                return null;
            }
            return sprite(atlas.getSprite(source.sprite()));
        });
    }

    /** One white pixel, so a draw's colour is its tint. */
    public static ResourceLocation white() {
        return solid(WHITE, 0xFFFFFFFF);
    }

    /** One opaque black pixel, so an added texture adds nothing. */
    private static ResourceLocation black() {
        return solid(BLACK, 0xFF000000);
    }

    private static ResourceLocation solid(ResourceLocation location, int abgr) {
        if (SOLIDS_REGISTERED.add(location)) {
            NativeImage pixel = new NativeImage(1, 1, true);
            pixel.setPixelRGBA(0, 0, abgr);
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(pixel));
        }
        return location;
    }

    /**
     * The picture of the World UI drawing its own panel with this material, or else of the one on the renderer's own
     * object. Asking for it is a sighting, which is what keeps a World UI with no surface of its own redrawn while a
     * mesh shows it.
     *
     * <p>An object with no World UI is a mistake worth seeing, so it draws the missing texture. No
     * object at all (an asset tile), or a World UI whose first picture is a frame away, draws nothing.
     */
    private static ResourceLocation worldUi(MaterialDrawContext context) {
        ESObject owner = context.owner();
        WorldUIComponent ui = context.worldUi() != null
                ? context.worldUi()
                : owner == null ? null : owner.getComponent(WorldUIComponent.class);
        if (owner != null && ui == null) {
            return MissingTextureAtlasSprite.getLocation();
        }
        ResourceLocation picture = ui == null ? null : ui.renderTarget();
        return picture != null ? picture : solid(NO_PICTURE_YET, 0);
    }
}

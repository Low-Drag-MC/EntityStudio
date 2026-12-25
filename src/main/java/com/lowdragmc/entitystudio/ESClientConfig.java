package com.lowdragmc.entitystudio;

import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;
import org.jetbrains.annotations.Nullable;

/**
 * Client settings — what this machine spends (video memory, the physics its own copy of the level runs), not
 * about the world.
 *
 * <p>A {@code CLIENT} config, so it lives in the player's own {@code config/} and never travels:
 * two players in one world may have very different machines, and nothing here changes the server's world,
 * only what this machine shows and what that costs.
 */
public final class ESClientConfig {

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue DEFORM_POOL_BUDGET_MIB;
    private static final ModConfigSpec.BooleanValue MATERIAL_CACHE;
    private static final ModConfigSpec.BooleanValue STATIC_BOUNDS_CACHE;
    private static final ModConfigSpec.BooleanValue STATIC_BATCHING;
    private static final ModConfigSpec.DoubleValue SHADER_PACK_FACE_SIZE;
    private static final ModConfigSpec.BooleanValue RIGID_BODY_NODES;
    private static final ModConfigSpec.IntValue MAX_MOVING_RAGDOLLS;
    private static final ModConfigSpec.BooleanValue PRELOAD_ON_SPAWN;
    private static final ModConfigSpec.EnumValue<WorldBarsMode> WORLD_BARS;
    private static final ModConfigSpec.BooleanValue WORLD_BARS_ON_EVERY_BODY;
    private static final ModConfigSpec.ConfigValue<String> WORLD_BARS_STYLE;
    private static final ModConfigSpec.IntValue WORLD_BARS_DISTANCE;
    private static final ModConfigSpec.DoubleValue WORLD_BARS_LINGER;
    private static final ModConfigSpec.DoubleValue VANILLA_HIT_TILT;

    /** What {@link #deformPoolBudgetBytes()} answers before the config file has been read. */
    private static final int DEFAULT_BUDGET_MIB = 64;

    /**
     * Two blocks: under photon's shadow bend, an edge passing half a block from the player puts its middle about 0.013
     * of a block off, well inside the pack's own depth bias (about 0.05); four is off by 0.05 (doc 37 §9).
     */
    private static final double DEFAULT_FACE_SIZE = 2.0;
    /** Finer buys nothing (0.002 of a block off at 1) and multiplies triangles by four a halving. */
    private static final float MIN_FACE_SIZE = 0.5f;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Rendering").push("rendering");
        DEFORM_POOL_BUDGET_MIB = builder.comment(
                        "Video memory, in MiB, for cached deformed vertices.",
                        "",
                        "A skinned character whose vertices are cached costs 16 bytes per vertex"
                                + " here — about 2400 small mobs or 200 detailed characters at 64.",
                        "A character that does not fit is not dropped: it skins in the vertex shader"
                                + " instead, which looks identical.",
                        "",
                        "This matters most with a shader pack, where caching is not optional — the"
                                + " pack's own entity program cannot skin, so a character that does"
                                + " not fit is drawn without the pack's shading.",
                        "With a shader pack the same amount again holds the characters drawn together"
                                + " (52 bytes per vertex); one that does not fit is drawn on its own,"
                                + " which looks identical and costs a draw call. Beside that, each"
                                + " distinct model among them is kept once (its vertices and triangles,"
                                + " some 20 to 40 bytes per vertex), only as much as is in use.",
                        "Raised, it is used the next time more room is needed; lowered, what is held past it is"
                                + " given back as the characters using it leave.")
                .defineInRange("deformPoolBudgetMiB", DEFAULT_BUDGET_MIB, 16, 4096);
        MATERIAL_CACHE = builder.comment(
                        "Whether what each part of a model is drawn with (its material, textures and settings) is",
                        "worked out once and kept until something it depends on changes, instead of every frame.",
                        "",
                        "Off, it is worked out every frame, as it always used to be: the switch to turn if a material",
                        "is ever seen not to update. Takes effect at once.")
                .define("materialCache", true);
        STATIC_BOUNDS_CACHE = builder.comment(
                        "Whether the bounds of a model nothing moves are kept instead of measured every frame.",
                        "They are still checked every frame against where each part stands, so moving one is seen.",
                        "",
                        "Off, every model is measured every frame, as it always used to be: the switch to turn if",
                        "something is ever seen culled where it should be drawn. Takes effect at once.")
                .define("staticBoundsCache", true);
        STATIC_BATCHING = builder.comment(
                        "Whether the parts of a model marked Static Batching are drawn merged, a few draws for many",
                        "parts. The merged copies take as much video memory again as the parts they are made of.",
                        "",
                        "Off, every part is drawn on its own, as it always used to be: the switch to turn if a part",
                        "marked so is ever seen drawn wrong. Takes effect at once.")
                .define("staticBatching", true);
        SHADER_PACK_FACE_SIZE = builder.comment(
                        "Under a shader pack with shadows, the longest edge, in blocks, a model's faces are drawn with.",
                        "",
                        "Most packs bend their shadow map around the player and can only bend a face at its corners,",
                        "so a face much larger than this shades itself and takes shadows in the wrong place: dark",
                        "patches on a large roof or floor that shift as the player moves. A longer face is cut into",
                        "smaller ones, once per model, the first time it is drawn under such a pack. Smaller is more",
                        "exact and costs more triangles, and anything under 0.5 is taken as 0.5; 0 draws every face",
                        "as it is. Takes effect at once.")
                .defineInRange("shaderPackFaceSize", DEFAULT_FACE_SIZE, 0.0, 64.0);
        builder.pop();
        builder.comment("Physics").push("physics");
        RIGID_BODY_NODES = builder.comment(
                        "Whether animation blueprints' Rigid Body nodes simulate: hair, clothes and charms swinging.",
                        "",
                        "Off, every one passes its animation through and holds no physics — what a slow machine",
                        "or a crowded scene may want. Takes effect at once.")
                .define("rigidBodyNodes", true);
        MAX_MOVING_RAGDOLLS = builder.comment(ESServerConfig.MAX_MOVING_RAGDOLLS_COMMENT)
                .defineInRange("maxMovingRagdolls", ESServerConfig.DEFAULT_MOVING_RAGDOLLS, 0, 1024);
        builder.pop();
        builder.comment("Preloading").push("preload");
        PRELOAD_ON_SPAWN =
                builder.comment(ESServerConfig.PRELOAD_ON_SPAWN_COMMENT).define("preloadOnSpawn", true);
        builder.pop();
        builder.comment("Bars over bodies in the world").push("bars");
        WORLD_BARS = builder.comment(
                        "When a body's bars (health, stamina, mana, poise) show over its head on this screen:",
                        "OFF never; HURT for a while after it is hurt; HURT_OR_AIMED also while the crosshair",
                        "is on it; ALWAYS whenever it is near enough. How they look is the body's World Bars",
                        "component's; a body without one shows them only with worldBarsOnEveryBody.")
                .defineEnum("worldBars", WorldBarsMode.HURT_OR_AIMED);
        WORLD_BARS_ON_EVERY_BODY = builder.comment(
                        "Whether every living body shows its bars, vanilla mobs included, in worldBarsStyle;",
                        "off, only a body whose prefab has a World Bars component does.")
                .define("worldBarsOnEveryBody", false);
        WORLD_BARS_STYLE = builder.comment(
                        "The UI of the bars over a body without a World Bars component: es:world_bars/plain, or any",
                        "UI of the library or another mod. One nobody has is plain.")
                .define("worldBarsStyle", BarTemplates.WORLD_PLAIN);
        WORLD_BARS_DISTANCE = builder.comment("How far away, in blocks, a body's bars still show.")
                .defineInRange("worldBarsDistance", 32, 4, 128);
        WORLD_BARS_LINGER = builder.comment(
                        "Seconds the bars stay after the body was last hurt or aimed at, the last half second",
                        "fading out.")
                .defineInRange("worldBarsLinger", 4.0, 0.5, 60.0);
        builder.pop();
        builder.comment("What bodies do when they are hit").push("hitReactions");
        VANILLA_HIT_TILT = builder.comment(
                        "How far a body Minecraft draws (a vanilla mob, another mod's, a player in the vanilla model)",
                        "leans away from a hit and while it is staggered: 1 as made, less for less of it. 0 leaves",
                        "every one standing as it is, knocked down or thrown in the air too. Only what this screen",
                        "shows. A body drawn by an ES prefab is not touched: its Hit Reaction component says.",
                        "A pack leaves single mobs out with the entity type tag es:no_hit_tilt.")
                .defineInRange("vanillaHitTilt", 1.0, 0.0, 1.5);
        builder.pop();
        SPEC = builder.build();
    }

    /** When a body's bars show over its head on this screen. */
    public enum WorldBarsMode implements TranslatableEnum {
        OFF,
        HURT,
        HURT_OR_AIMED,
        ALWAYS;

        @Override
        public Component getTranslatedName() {
            return Component.translatable("es.configuration.worldBars." + name().toLowerCase(Locale.ROOT));
        }
    }

    public static WorldBarsMode worldBars() {
        try {
            return WORLD_BARS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return WorldBarsMode.HURT_OR_AIMED; // not loaded yet
        }
    }

    /** Sets {@link #worldBars} for this session, as editing the file would: a scenario's switch. */
    public static void setWorldBars(WorldBarsMode when) {
        WORLD_BARS.set(when);
    }

    public static boolean worldBarsOnEveryBody() {
        try {
            return WORLD_BARS_ON_EVERY_BODY.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return false;
        }
    }

    public static void setWorldBarsOnEveryBody(boolean on) {
        WORLD_BARS_ON_EVERY_BODY.set(on);
    }

    public static String worldBarsStyle() {
        try {
            return WORLD_BARS_STYLE.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return BarTemplates.WORLD_PLAIN;
        }
    }

    public static void setWorldBarsStyle(String style) {
        WORLD_BARS_STYLE.set(style);
    }

    public static int worldBarsDistance() {
        try {
            return WORLD_BARS_DISTANCE.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return 32;
        }
    }

    public static void setWorldBarsDistance(int blocks) {
        WORLD_BARS_DISTANCE.set(blocks);
    }

    public static void setWorldBarsLinger(double seconds) {
        WORLD_BARS_LINGER.set(seconds);
    }

    public static float worldBarsLinger() {
        try {
            return WORLD_BARS_LINGER.get().floatValue();
        } catch (IllegalStateException | NullPointerException ignored) {
            return 4f;
        }
    }

    /** How far a body Minecraft draws leans when it is hit or staggered, 1 as made; 0 for never tilting one. */
    public static float vanillaHitTilt() {
        try {
            return VANILLA_HIT_TILT.get().floatValue();
        } catch (IllegalStateException | NullPointerException ignored) {
            return 1f; // not loaded yet
        }
    }

    /** Sets {@link #vanillaHitTilt} for this session, as editing the file would: a scenario's switch. */
    public static void setVanillaHitTilt(double strength) {
        VANILLA_HIT_TILT.set(strength);
    }

    /** Whether a prefab arriving here has what it uses later loaded in the background (doc 66 §5.3). */
    public static boolean preloadOnSpawn() {
        try {
            return PRELOAD_ON_SPAWN.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true; // not loaded yet
        }
    }

    /** How many ragdolls of this client's level may move at once; 0 for no limit (doc 56 §20.13). */
    public static int maxMovingRagdolls() {
        try {
            return MAX_MOVING_RAGDOLLS.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return ESServerConfig.DEFAULT_MOVING_RAGDOLLS; // not loaded yet
        }
    }

    /** Whether a model's materials are kept between frames (doc 79 §6.9) — on until the file says otherwise. */
    public static boolean materialCache() {
        Boolean read = materialCacheRead;
        if (read == null) {
            try {
                materialCacheRead = read = MATERIAL_CACHE.get();
            } catch (IllegalStateException | NullPointerException ignored) {
                return true; // not loaded yet
            }
        }
        return read;
    }

    /** Whether the bounds of a model nothing moves are kept between frames (doc 79 §6.9). */
    public static boolean staticBoundsCache() {
        Boolean read = staticBoundsCacheRead;
        if (read == null) {
            try {
                staticBoundsCacheRead = read = STATIC_BOUNDS_CACHE.get();
            } catch (IllegalStateException | NullPointerException ignored) {
                return true; // not loaded yet
            }
        }
        return read;
    }

    /** Whether parts marked Static Batching are drawn merged (doc 86). */
    public static boolean staticBatching() {
        Boolean read = staticBatchingRead;
        if (read == null) {
            try {
                staticBatchingRead = read = STATIC_BATCHING.get();
            } catch (IllegalStateException | NullPointerException ignored) {
                return true; // not loaded yet
            }
        }
        return read;
    }

    /**
     * The longest edge, in blocks, a model's faces are drawn with under a shader pack that has a shadow pass; 0 for
     * faces as they are (doc 37 §9).
     */
    public static float shaderPackFaceSize() {
        Float read = shaderPackFaceSizeRead;
        if (read == null) {
            try {
                float blocks = SHADER_PACK_FACE_SIZE.get().floatValue();
                shaderPackFaceSizeRead = read = blocks > 0f ? Math.max(blocks, MIN_FACE_SIZE) : 0f;
            } catch (IllegalStateException | NullPointerException ignored) {
                return (float) DEFAULT_FACE_SIZE; // not loaded yet
            }
        }
        return read;
    }

    /** Sets {@link #shaderPackFaceSize} for this session, as editing the file would: a scenario's switch. */
    public static void setShaderPackFaceSize(double blocks) {
        SHADER_PACK_FACE_SIZE.set(blocks);
        shaderPackFaceSizeRead = null;
    }

    /**
     * The switches above as last read: they are asked per part drawn, every frame, and reading a config value walks
     * its path through the file's table each time (doc 79 §6.12). Forgotten when the file is loaded or read again, and
     * when a scenario sets one, so either still takes effect at once.
     */
    @Nullable
    private static volatile Boolean materialCacheRead, staticBoundsCacheRead, staticBatchingRead;

    @Nullable
    private static volatile Float shaderPackFaceSizeRead;

    /** Sets {@link #materialCache} for this session, as editing the file would: a scenario's switch. */
    public static void setMaterialCache(boolean on) {
        MATERIAL_CACHE.set(on);
        materialCacheRead = null;
    }

    /** Sets {@link #staticBoundsCache} for this session, as editing the file would: a scenario's switch. */
    public static void setStaticBoundsCache(boolean on) {
        STATIC_BOUNDS_CACHE.set(on);
        staticBoundsCacheRead = null;
    }

    /** Sets {@link #staticBatching} for this session, as editing the file would: a scenario's switch. */
    public static void setStaticBatching(boolean on) {
        STATIC_BATCHING.set(on);
        staticBatchingRead = null;
    }

    @EventBusSubscriber(modid = EntityStudio.MODID, bus = EventBusSubscriber.Bus.MOD)
    static final class Reads {

        private Reads() {}

        @SubscribeEvent
        static void onLoad(ModConfigEvent.Loading event) {
            forget(event);
        }

        @SubscribeEvent
        static void onReload(ModConfigEvent.Reloading event) {
            forget(event);
        }

        private static void forget(ModConfigEvent event) {
            if (event.getConfig().getSpec() == SPEC) {
                materialCacheRead = null;
                staticBoundsCacheRead = null;
                staticBatchingRead = null;
                shaderPackFaceSizeRead = null;
            }
        }
    }

    /** Whether Rigid Body nodes simulate on this machine — on until the file says otherwise. */
    public static boolean rigidBodyNodes() {
        try {
            return RIGID_BODY_NODES.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            return true; // not loaded yet
        }
    }

    private ESClientConfig() {}

    /**
     * The deformation pool's ceiling in bytes.
     *
     * <p>Read through a guard rather than directly: a config value throws until its file has
     * loaded, and this is reachable from a render path that a test can reach earlier than that.
     */
    public static int deformPoolBudgetBytes() {
        int mib = DEFAULT_BUDGET_MIB;
        try {
            mib = DEFORM_POOL_BUDGET_MIB.get();
        } catch (IllegalStateException | NullPointerException ignored) {
            // not loaded yet — the default is the same number the file would have said
        }
        // 2048 and up do not fit an int: shifted as one they came out negative or zero, and nothing was cached
        return (int) Math.min((long) mib << 20, Integer.MAX_VALUE);
    }
}

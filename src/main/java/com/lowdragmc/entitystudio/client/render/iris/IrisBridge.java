package com.lowdragmc.entitystudio.client.render.iris;

import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The class-loading firewall between EntityStudio and Iris.
 *
 * <p>Only {@code com.lowdragmc.entitystudio.client.render.iris.internal.IrisBridgeImpl} may import
 * {@code net.irisshaders.**}. Everything else talks to Iris through this interface, whose signatures
 * mention only primitives and <i>vanilla</i> types — which is what lets a class that calls it verify
 * and load on an installation with no Iris at all.
 *
 * <p>Copied in shape from Photon's {@code IrisBridge}, deliberately: the same author's other mod
 * learned this the hard way, and the note there is worth repeating — referencing Iris types inline
 * only survives because HotSpot resolves constant-pool entries lazily at first <i>execution</i>.
 * That is luck, not design.
 *
 * <p>⭐ {@link #entityShader} returns a vanilla {@link ShaderInstance} rather than anything of Iris's
 * own, and that is not a compromise: Iris's program objects <b>are</b> {@code ShaderInstance}s
 * (its {@code ExtendedShader} extends it), so the firewall costs nothing here.
 */
public interface IrisBridge {

    IrisBridge NOOP = new IrisBridge() {};

    default boolean isModInstalled() {
        return false;
    }

    /** False when no pack is selected, or the selected one failed to compile. */
    default boolean isUsingShaderPack() {
        return false;
    }

    /** True while Iris is re-rendering the scene from the sun's point of view. */
    default boolean isShadowPass() {
        return false;
    }

    /** Whether the pack has a shadow pass at all. */
    default boolean hasShadowPass() {
        return false;
    }

    /**
     * The pack's own {@code shadow.entities} directive — whether it asks for entities in its shadow
     * map at all.
     *
     * <p>⚠️ This is the one signal that separates "we were never asked" from "we declined": a pack
     * that shadows terrain only never calls an entity renderer, and from our side that is the same
     * zero as a bug of ours.
     *
     * <p>⚠️⚠️ <b>Not</b> "does a {@code SHADOW_ENTITIES_CUTOUT} program exist" — measured, that is
     * true even for a pack whose directive is off, because Iris compiles every {@code ShaderKey}
     * from fallback sources.
     */
    default boolean shadowRendersEntities() {
        return false;
    }

    /** The pack's entity shadow distance multiplier; 0 culls every entity out of the shadow map. */
    default float entityShadowDistanceMul() {
        return 0f;
    }

    /** Name of the active pack, or {@code ""} — for logs and the degradation report. */
    default String packName() {
        return "";
    }

    default String irisVersion() {
        return "";
    }

    /**
     * The pack's own program for drawing an entity, which our geometry is then drawn <b>with</b>.
     *
     * <p>This is the whole point of the compatibility layer. Iris exposes the same seam to
     * Immersive Engineering ({@code ShaderAccess#getIEVBOShader}), which like us brings its own
     * vertex buffer: the pack compiles {@code gbuffers_entities} against a fixed vertex format, and
     * anyone who can produce that format can be drawn as real scene geometry — into every render
     * target the pack writes, and into the shadow map.
     *
     * <p>⚠️ Picks the shadow variant by itself when the shadow pass is running. A caller that had to
     * remember would eventually forget, and the symptom is geometry that lights correctly and casts
     * no shadow, which reads as a pack bug rather than ours.
     *
     * @return null when there is no pack, or the pack shipped no usable program
     */
    @Nullable
    default ShaderInstance entityShader(boolean translucent) {
        return null;
    }

    /**
     * The pack's program for the enchantment glint — {@code ShaderKey.GLINT}, {@code gbuffers_armor_glint},
     * the one Iris swaps in for every vanilla glint render type. None in the shadow pass: vanilla's glint
     * never casts a shadow, and Iris has no key for one.
     *
     * @return null when there is no pack, the shadow pass is running, or the pack has no such program
     */
    @Nullable
    default ShaderInstance glintShader() {
        return null;
    }

    /**
     * What a pack reads as "which item is being drawn" ({@code currentRenderedItemId}) for that item:
     * the pack's own number for it from its {@code item.properties}, as Iris sets around an armor piece
     * ({@code MixinHumanoidArmorLayer}). 0 without a pack, or for an item the pack does not list.
     */
    default int itemId(ResourceLocation item) {
        return 0;
    }

    /**
     * ⚠️ Iris masks colour and depth writes while a shader it does not manage is applied. If that
     * lock is still held when we draw, every one of our draws silently writes nothing — so this is
     * checked rather than assumed. (Photon hit exactly this.)
     */
    default boolean isDepthColorLocked() {
        return false;
    }

    default void unlockDepthColorIfLocked() {
    }
}

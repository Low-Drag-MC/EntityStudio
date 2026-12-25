package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * The class-loading firewall between EntityStudio and Iris.
 *
 * <p>Only {@code com.lowdragmc.entitystudio.client.render.iris.internal} may import {@code net.irisshaders.**}.
 * Everything else talks to Iris through this interface, whose signatures mention only primitives, vanilla types and
 * KilaGraph's, so a class that calls it verifies and loads with no Iris installed.
 *
 * <p>Copied in shape from Photon's {@code IrisBridge}: referencing Iris types inline only survives because HotSpot
 * resolves constant-pool entries lazily at first execution. That is luck, not design.
 *
 * <p>{@link #entityShader} returns a vanilla {@link ShaderInstance} at no cost: Iris's programs are
 * {@code ShaderInstance}s (its {@code ExtendedShader} extends it).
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
     * The pack's own {@code shadow.entities} directive: whether it asks for entities in its shadow map at all.
     *
     * <p>The one signal that separates "we were never asked" from "we declined": a pack that shadows terrain only
     * never calls an entity renderer, which from our side is the same zero as a bug of ours.
     *
     * <p>Not "does a {@code SHADOW_ENTITIES_CUTOUT} program exist": measured, that is true even when the directive is
     * off, because Iris compiles every {@code ShaderKey} from fallback sources.
     */
    default boolean shadowRendersEntities() {
        return false;
    }

    /**
     * Whether the pack is drawing the level right now: the shadow pass, or the level into the main target and not the
     * hands. Not "the entities": Iris sets no phase while entities are drawn ({@code WorldRenderingPhase.ENTITIES} is
     * only read, never set, measured on 1.8.12), so {@link IrisBatch} brackets the level's entities itself.
     */
    default boolean drawsLevel() {
        return false;
    }

    /** Whether the pack is drawing the first-person hands right now, which it does before the level's water. */
    default boolean drawsHands() {
        return false;
    }

    /**
     * Whether Iris is drawing the hands for the second time this frame: with a see-through block in one of them it
     * calls Minecraft's hand renderer again after the water, for that hand alone.
     */
    default boolean drawsHandsAgain() {
        return false;
    }

    /**
     * The id a pack's programs read as the entity being drawn ({@code entityId}): what Iris captured for the entity whose
     * renderer is running, from the pack's {@code entity.properties}. Packs choose materials by it, so a batched draw,
     * made after that renderer, puts it back for the program.
     */
    default int currentEntityId() {
        return 0;
    }

    /** Puts {@link #currentEntityId} back to a value captured earlier, for a draw made after that entity's renderer. */
    default void setCurrentEntityId(int id) {}

    /**
     * What the poses of the pass being drawn carry of its view, which the level's entity pass leaves to {@code
     * ModelViewMat}: in the shadow pass its own view, which Iris puts on the pose stack an entity renderer is handed
     * ({@code ShadowRenderer.MODELVIEW}); in the hands' pass the camera's rotation, as Iris draws them with none in
     * {@code ModelViewMat}. A pose with it taken out is where the object stands, camera-relative.
     *
     * @return {@code dest}, set to it; identity in every other pass
     */
    default Matrix4f poseView(Matrix4f dest) {
        return dest.identity();
    }

    /**
     * Whether the pack turns vanilla's round entity shadows off (it casts its own), as Iris does inside
     * {@code EntityRenderDispatcher.renderShadow} — which a shadow drawn our own way never reaches.
     */
    default boolean disablesVanillaEntityShadows() {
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
     * Moves every time programs of a pack's are deleted: Iris its pipelines and every program they compiled (a pack
     * switch, an option change, a reload), or a graph's of its own ({@link #surfacePrograms}) as the graph goes. GL
     * hands the deleted programs' names out again, so anything keyed on a program name is stale once this changes.
     */
    default int pipelineGeneration() {
        return 0;
    }

    /**
     * The pack's own program for drawing an entity, which our geometry is then drawn with.
     *
     * <p>The point of the compatibility layer. Iris exposes the same seam to Immersive Engineering
     * ({@code ShaderAccess#getIEVBOShader}), which also brings its own vertex buffer: the pack compiles
     * {@code gbuffers_entities} against a fixed vertex format, and anything in that format is drawn as real scene
     * geometry, into every render target the pack writes and into the shadow map.
     *
     * <p>Picks the shadow variant itself when the shadow pass is running: a caller that had to remember would
     * eventually forget, and geometry that lights correctly but casts no shadow reads as a pack bug rather than ours.
     * Among the hands, the pack's program for hands: their depth is squeezed toward the eye, and a pack that takes it
     * for the level's lights and fogs them as if they stood somewhere else.
     *
     * @return null when there is no pack, the pack shipped no usable program, or what is being drawn is not the level
     *     into the main target (an editor's viewport), which the pack does not draw either
     */
    @Nullable
    default ShaderInstance entityShader(boolean translucent) {
        return null;
    }

    /**
     * Whether a surface that blends, asked for now, is drawn later in the frame, once the pack starts on what is
     * see-through ({@code PackTranslucentsEvent}): with {@link #waitingEntityShader}, never {@link #entityShader}, whose
     * program would have it cover what is behind it whatever its alpha. The pack's own declarations decide
     * ({@code PackSurfaceKeys}). Not once that program is known to have failed.
     */
    default boolean blendedEntitiesWait() {
        return false;
    }

    /** The program for it then; null while that is still being built. */
    @Nullable
    default ShaderInstance waitingEntityShader() {
        return null;
    }

    /**
     * The pack's program for a surface no light reaches: the one it draws vanilla's glowing eyes with
     * ({@code gbuffers_spidereyes}, which Iris draws with its full-bright lighting model), so neither the sun nor the
     * lightmap nor a shadow darkens it. In the shadow pass, the pack's shadow program, as {@link #entityShader} picks:
     * such a surface still casts.
     *
     * <p>Iris gives that program an additive blend unless the pack names another; {@link #releaseProgramBlend} after
     * applying it puts the material's own back. Measured against the entity program on seven packs, by day and at night
     * (doc 77 §8.3): the only one as bright at both, in its own colour, on most of them.
     *
     * @return null where {@link #entityShader} is
     */
    @Nullable
    default ShaderInstance unlitShader() {
        return null;
    }

    /**
     * Whether the glow of a textured surface is ours to draw once the pack is done, {@link #unlitShader} showing it
     * wrong: a program that reads no tint shows every glow in the colour of its texture alone; one that adds to a
     * surface the pack is still to light only gives it another colour; and over a surface that {@code blends}, one the
     * pack draws in the place of what is there, rather than adding it, leaves nothing of the surface or of what is
     * behind it.
     */
    default boolean glowIsOurs(boolean blends) {
        return false;
    }

    /**
     * Puts back the blend in place before a pack's program was applied, which the program's own default replaced and
     * locked ({@code BlendModeStorage}). Nothing when it left the blend alone.
     */
    default void releaseProgramBlend() {}

    /**
     * Has the pack's program just applied discard below {@code alpha}, 0 for nothing, in the place of the limit Iris
     * gave it: a tenth, or what the pack's own properties say. {@link #cutOutAsBefore} once the draws are done.
     *
     * <p>Nothing changes for a program that tests alpha by itself, or one that reads no tint: that puts out an alpha of
     * its own making, not the material's.
     */
    default void cutOutBelow(ShaderInstance applied, float alpha) {}

    /** Puts back the limit {@link #cutOutBelow} replaced, the program still applied. */
    default void cutOutAsBefore(ShaderInstance applied) {}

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
     * A shader graph's surface as the pack's programs draw it: a program of its own for each of the pack's it is drawn
     * with, compiled from the pack's (design doc 85). Null without Iris. Whoever asks releases it.
     */
    @Nullable
    default GraphSurfacePrograms surfacePrograms(CompiledSurface surface) {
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
     * Iris masks colour and depth writes while a shader it does not manage is applied: with that lock still held,
     * every draw of ours silently writes nothing.
     */
    default void unlockDepthColorIfLocked() {}
}

package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * EntityStudio's single entry point to Iris.
 *
 * <p>Everything Iris-shaped goes through here; the implementation lives behind {@link IrisBridge} so
 * that no {@code net.irisshaders} class is ever named by a class that has to load without Iris.
 */
public final class IrisCompat {

    public static final String MOD_ID = "iris";

    private static final IrisBridge BRIDGE = createBridge();

    /**
     * What the active pack asks for that we cannot reproduce faithfully. Reported once per (pack, code), so a
     * degraded picture is something the log named rather than something a player has to guess at.
     */
    private static final Map<String, String> DEGRADATIONS = new LinkedHashMap<>();

    private static String degradationPack = "";

    private IrisCompat() {}

    private static IrisBridge createBridge() {
        if (!ModList.get().isLoaded(MOD_ID)) {
            return IrisBridge.NOOP;
        }
        try {
            return (IrisBridge) Class.forName("com.lowdragmc.entitystudio.client.render.iris.internal.IrisBridgeImpl")
                    .getDeclaredConstructor()
                    .newInstance();
        } catch (Throwable t) {
            // Loud, because the difference is invisible: without the bridge every character still
            // draws, just on the path that ignores the pack.
            EntityStudio.LOGGER.warn(
                    "Iris is installed but the EntityStudio bridge failed to load; "
                            + "meshes will draw on the unshaded path",
                    t);
            return IrisBridge.NOOP;
        }
    }

    public static boolean isModInstalled() {
        return BRIDGE.isModInstalled();
    }

    /**
     * Whether our meshes have to be drawn through the pack's programs this frame.
     *
     * <p>False with no Iris, with Iris but no pack, and with a pack that failed to compile: all three draw on our own
     * path.
     */
    public static boolean isUsingShaderPack() {
        return BRIDGE.isUsingShaderPack();
    }

    public static boolean isShadowPass() {
        return BRIDGE.isShadowPass();
    }

    /** Whether the pack has a shadow pass. */
    public static boolean hasShadowPass() {
        return BRIDGE.hasShadowPass();
    }

    /** The pack's own {@code shadow.entities} directive; see {@link IrisBridge#shadowRendersEntities}. */
    public static boolean shadowRendersEntities() {
        return BRIDGE.shadowRendersEntities();
    }

    public static float entityShadowDistanceMul() {
        return BRIDGE.entityShadowDistanceMul();
    }

    /** See {@link IrisBridge#disablesVanillaEntityShadows}. */
    public static boolean disablesVanillaEntityShadows() {
        return BRIDGE.disablesVanillaEntityShadows();
    }

    /** See {@link IrisBridge#drawsLevel}. */
    public static boolean drawsLevel() {
        return BRIDGE.drawsLevel();
    }

    /** See {@link IrisBridge#drawsHands}. */
    public static boolean drawsHands() {
        return BRIDGE.drawsHands();
    }

    /** See {@link IrisBridge#drawsHandsAgain}. */
    public static boolean drawsHandsAgain() {
        return BRIDGE.drawsHandsAgain();
    }

    /** See {@link IrisBridge#currentEntityId}. */
    public static int currentEntityId() {
        return BRIDGE.currentEntityId();
    }

    public static void setCurrentEntityId(int id) {
        BRIDGE.setCurrentEntityId(id);
    }

    /** See {@link IrisBridge#poseView}. */
    public static Matrix4f poseView(Matrix4f dest) {
        return BRIDGE.poseView(dest);
    }

    public static String packName() {
        return BRIDGE.packName();
    }

    public static String irisVersion() {
        return BRIDGE.irisVersion();
    }

    /** See {@link IrisBridge#pipelineGeneration}. */
    public static int pipelineGeneration() {
        return BRIDGE.pipelineGeneration();
    }

    @Nullable
    public static ShaderInstance entityShader(boolean translucent) {
        return BRIDGE.entityShader(translucent);
    }

    /** See {@link IrisBridge#blendedEntitiesWait}. */
    public static boolean blendedEntitiesWait() {
        return BRIDGE.blendedEntitiesWait();
    }

    /** See {@link IrisBridge#waitingEntityShader}. */
    @Nullable
    public static ShaderInstance waitingEntityShader() {
        return BRIDGE.waitingEntityShader();
    }

    /** See {@link IrisBridge#unlitShader}. */
    @Nullable
    public static ShaderInstance unlitShader() {
        return BRIDGE.unlitShader();
    }

    /** See {@link IrisBridge#glowIsOurs}. */
    public static boolean glowIsOurs(boolean blends) {
        return BRIDGE.glowIsOurs(blends);
    }

    /** See {@link IrisBridge#releaseProgramBlend}. */
    public static void releaseProgramBlend() {
        BRIDGE.releaseProgramBlend();
    }

    /** See {@link IrisBridge#cutOutBelow}. */
    public static void cutOutBelow(ShaderInstance applied, float alpha) {
        BRIDGE.cutOutBelow(applied, alpha);
    }

    /** See {@link IrisBridge#cutOutAsBefore}. */
    public static void cutOutAsBefore(ShaderInstance applied) {
        BRIDGE.cutOutAsBefore(applied);
    }

    @Nullable
    public static ShaderInstance glintShader() {
        return BRIDGE.glintShader();
    }

    /** See {@link IrisBridge#surfacePrograms}. */
    @Nullable
    public static GraphSurfacePrograms surfacePrograms(CompiledSurface surface) {
        return BRIDGE.surfacePrograms(surface);
    }

    /** See {@link IrisBridge#itemId}; 0 for null. */
    public static int itemId(@Nullable ResourceLocation item) {
        return item == null ? 0 : BRIDGE.itemId(item);
    }

    public static void unlockDepthColorIfLocked() {
        BRIDGE.unlockDepthColorIfLocked();
    }

    /** Before our own programs blend: see Photon's, for a pack may have left another blend function set. */
    public static void settleBlendFunc() {
        if (isUsingShaderPack()) {
            com.lowdragmc.photon.client.compat.iris.IrisCompat.settleBlendFunc();
        }
    }

    /// Degradations

    /** Records something the pack wanted that we approximate; logged the first time per pack. */
    public static void degrade(String code, String message) {
        trackPack();
        if (DEGRADATIONS.put(code, message) == null) {
            EntityStudio.LOGGER.info("[Iris compat] {} — {}: {}", degradationPack, code, message);
        }
    }

    public static Map<String, String> degradations() {
        return DEGRADATIONS;
    }

    private static void trackPack() {
        String name = BRIDGE.packName();
        if (!name.equals(degradationPack)) {
            degradationPack = name;
            DEGRADATIONS.clear();
        }
    }
}

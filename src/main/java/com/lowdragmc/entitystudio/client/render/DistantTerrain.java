package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Terrain another mod draws past the level's own, so that what is seen from afar ({@code client/far}) stands in it:
 * behind its hills, in its fog.
 *
 * <p>Such a mod draws into a picture of its own and lays that under the level, whose depth has nothing there. So its
 * depth is {@link #lay laid} into the level's while ours is drawn and {@link #takeOut taken out} after: what Minecraft
 * and others draw goes by the depth it would without us. Render thread.
 */
public final class DistantTerrain {

    /**
     * What a level was drawn with.
     *
     * @param depth      a texture of its depth over all of the picture
     * @param nothing    what that has where there is nothing: 0 where its depth goes from far to near
     * @param projection what it was drawn through, from where the level is seen
     * @param clear      how far away none of it is laid over what the level's depth has
     * @param fog        what it is seen through
     */
    public record Drawn(int depth, float nothing, Matrix4f projection, float clear, DrawFog fog) {}

    private static final String DISTANT_HORIZONS = "distanthorizons";

    private static final ScreenPass LAY = new ScreenPass("es_lay_depth");
    private static final ScreenPass TAKE_OUT = new ScreenPass("es_give_back_depth");

    private static final SceneCopy BEFORE = new SceneCopy(true);
    private static final SceneCopy LAID = new SceneCopy(true);
    private static final SceneCopy NOW = new SceneCopy(true);

    @Nullable
    private static Drawn drawn;

    private static boolean laid;

    /** Some of ours was drawn in it: more of that may wait ({@link LatePass}). */
    private static boolean stoodIn;

    private DistantTerrain() {}

    /** Has the mods that draw such say what they drew. Once, as the client starts. */
    public static void install() {
        if (!ModList.get().isLoaded(DISTANT_HORIZONS)) {
            return;
        }
        try {
            Class.forName("com.lowdragmc.entitystudio.client.render.dh.DistantHorizonsTerrain")
                    .getMethod("install")
                    .invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            unknown(e);
        }
    }

    /** The version installed lacks something asked of it: it goes on as without. */
    public static void unknown(Throwable missing) {
        EntityStudio.LOGGER.warn(
                "Distant Horizons is installed and not one this knows: bodies seen from afar do not stand in its "
                        + "terrain",
                missing);
    }

    /** The mod has drawn it, in the level being drawn. */
    public static void drawn(Drawn terrain) {
        drawn = terrain;
    }

    /** What was drawn of it in the level being drawn; null for none. */
    @Nullable
    public static Drawn now() {
        return drawn;
    }

    /** Has the level's depth have it, before some of ours is drawn through {@code projection}. */
    public static void lay(Matrix4f projection) {
        ShaderInstance shader = drawn == null || laid ? null : LAY.shader();
        if (shader == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        float scale = LateUnderPack.levelScale();
        shader.setSampler("Level", BEFORE.copy(main.frameBufferId, main.getDepthTextureId()));
        shader.setSampler("Distant", drawn.depth);
        shader.safeGetUniform("Nothing").set(drawn.nothing);
        shader.safeGetUniform("DistantProjInverse").set(drawn.projection.invert(new Matrix4f()));
        shader.safeGetUniform("LevelProj").set(projection);
        shader.safeGetUniform("LevelSize").set(main.width * scale, main.height * scale);
        ScreenPass.drawDepth(shader, main.frameBufferId, main.width, main.height);
        LAID.copy(main.frameBufferId, main.getDepthTextureId());
        laid = true;
        stoodIn = true;
    }

    /** {@link #lay} for what of ours waited, when some of it stands in the terrain. */
    static void layAgain(Matrix4f projection) {
        if (stoodIn) {
            lay(projection);
        }
    }

    /** Has the level's depth without it again, with what was drawn since. */
    public static void takeOut() {
        ShaderInstance shader = laid ? TAKE_OUT.shader() : null;
        laid = false;
        if (shader == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        shader.setSampler("Now", NOW.copy(main.frameBufferId, main.getDepthTextureId()));
        shader.setSampler("Laid", LAID.texture());
        shader.setSampler("Before", BEFORE.texture());
        ScreenPass.drawDepth(shader, main.frameBufferId, main.width, main.height);
    }

    static void forgetLevel() {
        drawn = null;
        laid = false;
        stoodIn = false;
    }

    static void endFrame() {
        forgetLevel();
        BEFORE.endFrame();
        LAID.endFrame();
        NOW.endFrame();
    }

    static void reloadShaders() {
        LAY.release();
        TAKE_OUT.release();
    }

    static void release() {
        forgetLevel();
        reloadShaders();
        BEFORE.release();
        LAID.release();
        NOW.release();
    }
}

package com.lowdragmc.entitystudio.client.render.light;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.nio.ByteBuffer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * The level's light on the GPU for meshes lit where their vertices are (design doc 82): the sections they stand in, kept
 * by {@link LightCache}, in two textures a shader reads through {@code es_light_volume.glsl}. The bricks: a 16³ block of
 * {@code R8UI} a section, {@link LightBricks}' bytes as they are. The pages: one {@code R16UI} a section of a window
 * around the camera, 0 where none is kept and the brick plus one otherwise. Render thread only.
 *
 * <p>Nothing is held until a mesh asks. A section is let go when its chunk unloads, when the window leaves it, and when
 * nothing has asked for it for {@link #IDLE_MS}; the pool shrinks with what is left, and the textures go with the last.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class LevelLightVolume {

    /**
     * Set in a packed light's block half (bit 15; block light uses up to 240) on a mesh lit where each vertex is: the
     * shader takes the light there, and the rest of the value where none is kept. Never handed to vanilla.
     */
    public static final int PER_VERTEX = 0x8000;

    /** Past the twelve a program of ours binds its samplers to, beside the instance buffer's 15. */
    public static final int PAGES_UNIT = 13;

    public static final int BRICKS_UNIT = 14;

    static final int LOAD_BUDGET = 96;
    static final int CHECK_BUDGET = 256;
    /** Sections past the render distance, for the blocks around a vertex at its edge. */
    static final int RENDER_DISTANCE_MARGIN = 1;
    /** 4³ bricks (256 KB) to start, 16³ (4096 sections, 16 MB) at most. */
    static final int FIRST_PER_SIDE = 4;

    static final int MAX_PER_SIDE = 16;
    static final long IDLE_MS = 10_000;
    private static final long MAINTAIN_EVERY_MS = 1_000;

    /** A program not asked about yet; one asked about holds its origin's location, -1 when it reads no volume. */
    private static final int UNKNOWN = Integer.MIN_VALUE;

    private static final LightCache CACHE = new LightCache(FIRST_PER_SIDE, MAX_PER_SIDE, LOAD_BUDGET, CHECK_BUDGET);
    private static final LevelSource SOURCE = new LevelSource();
    private static final Int2IntOpenHashMap ORIGINS = new Int2IntOpenHashMap();

    static {
        ORIGINS.defaultReturnValue(UNKNOWN);
    }

    @Nullable
    private static ClientLevel level;

    private static double cameraX, cameraY, cameraZ;
    private static long maintainedAt;

    private static int texturePerSide;
    private static int bricksTexture;
    private static int pagesTexture;
    private static int pagesW, pagesH;

    @Nullable
    private static ByteBuffer brickUpload;

    @Nullable
    private static ByteBuffer pagesUpload;

    private static boolean computeBound;
    private static int computePages, computeBricks;

    private LevelLightVolume() {}

    /**
     * Asks for the light of the blocks in a box of world positions this frame: where a mesh lit where its vertices are
     * stands.
     *
     * @return whether the volume serves it: false with no level, off the render thread, or while nothing at all is held
     *     (the box outside the window, say)
     */
    public static boolean require(
            @Nullable ClientLevel at, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (at == null || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        if (at != level) {
            releaseAll();
            level = at;
            SOURCE.at(at);
        }
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        cameraX = camera.x;
        cameraY = camera.y;
        cameraZ = camera.z;
        LevelLightEngine engine = at.getLightEngine();
        int sizeXZ = 2 * (Minecraft.getInstance().options.getEffectiveRenderDistance() + RENDER_DISTANCE_MARGIN) + 1;
        CACHE.beginFrame(ESFrameDriver.frame(), SOURCE);
        CACHE.place(
                SectionPos.blockToSectionCoord(cameraX) - sizeXZ / 2,
                engine.getMinLightSection(),
                SectionPos.blockToSectionCoord(cameraZ) - sizeXZ / 2,
                sizeXZ,
                engine.getLightSectionCount());
        CACHE.require(SOURCE, Util.getMillis(), minX, minY, minZ, maxX, maxY, maxZ);
        return CACHE.capacity() > 0;
    }

    /**
     * Points a program of ours, in use, at the volume: the two textures on their units ({@link #pointSamplers} pointed
     * its samplers there when it was linked) and the camera's place in the window. Nothing when nothing asked this frame.
     */
    public static void bind(int program) {
        if (!live()) {
            return;
        }
        int origin = ORIGINS.get(program);
        if (origin == UNKNOWN) {
            // a program reading the volume reads its origin: the lookup needs it
            origin = GL20.glGetUniformLocation(program, "ESLightOrigin");
            ORIGINS.put(program, origin);
        }
        if (origin < 0) {
            return;
        }
        upload();
        bindTextures();
        GL20.glUniform3f(origin, originX(), originY(), originZ());
    }

    /**
     * Points a newly linked program's samplers at the volume's units, once for its life. Left unset they read unit 0,
     * where the 2D {@code Sampler0} is, and two sampler types on one unit make GL refuse every draw with the program.
     */
    public static void pointSamplers(int program) {
        int pages = GL20.glGetUniformLocation(program, "ESLightPages");
        int bricks = GL20.glGetUniformLocation(program, "ESLightBricks");
        if (pages < 0 && bricks < 0) {
            return;
        }
        int current = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL20.glUseProgram(program);
        if (pages >= 0) {
            GL20.glUniform1i(pages, PAGES_UNIT);
        }
        if (bricks >= 0) {
            GL20.glUniform1i(bricks, BRICKS_UNIT);
        }
        GL20.glUseProgram(current);
    }

    /**
     * {@link #bind} for a compute program in use, whose samplers {@link ComputeProgram#load} pointed. What the units held
     * is handed back by {@link #unbindCompute}: a shader pack's programs read whatever their own units hold.
     *
     * @return false when nothing asked this frame
     */
    public static boolean bindCompute(ComputeProgram program) {
        if (!live()) {
            return false;
        }
        // before the upload, which leaves a texture on the bricks' unit
        int active = GlStateManager._getActiveTexture();
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + PAGES_UNIT);
        computePages = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        computeBricks = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        RenderSystem.activeTexture(active);
        computeBound = true;
        upload();
        bindTextures();
        program.setFloats("ESLightOrigin", originX(), originY(), originZ());
        return true;
    }

    public static void unbindCompute() {
        if (!computeBound) {
            return;
        }
        computeBound = false;
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + PAGES_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, computePages);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, computeBricks);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }

    /**
     * The light at a camera-relative point on a surface facing ({@code nx}, {@code ny}, {@code nz}), packed as vanilla
     * packs it: what the shader takes there, for a draw the CPU lights. {@code fallback} where nothing around is kept.
     */
    public static int sample(float x, float y, float z, float nx, float ny, float nz, int fallback) {
        return live() ? CACHE.window.sample(x + cameraX, y + cameraY, z + cameraZ, nx, ny, nz, fallback) : fallback;
    }

    /** Whether anything asked this frame. */
    public static boolean live() {
        return level != null && CACHE.capacity() > 0 && CACHE.frame() == ESFrameDriver.frame();
    }

    /** Sections read for the first time in the last whole frame. */
    public static int loadsLastFrame() {
        return CACHE.loadsLastFrame();
    }

    /** Kept sections read again in the last whole frame, their light having changed. */
    public static int reloadsLastFrame() {
        return CACHE.reloadsLastFrame();
    }

    public static int kept() {
        return CACHE.kept();
    }

    /** Sections the pool has room for, on the GPU and in memory: 0 when nothing is held. */
    public static int capacity() {
        return CACHE.capacity();
    }

    /** Programs were deleted, and GL hands their names to the next ones. */
    public static void invalidateProgramCache() {
        ORIGINS.clear();
    }

    /** Lets go of what nothing asks for any more. Once a frame. */
    public static void sweep() {
        if (level == null) {
            return;
        }
        if (level != Minecraft.getInstance().level) {
            releaseAll();
            return;
        }
        long now = Util.getMillis();
        if (now - maintainedAt < MAINTAIN_EVERY_MS) {
            return;
        }
        maintainedAt = now;
        CACHE.maintain(now, IDLE_MS);
        if (CACHE.capacity() == 0) {
            releaseAll();
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (level != null && event.getLevel() == level) {
            ChunkPos pos = event.getChunk().getPos();
            CACHE.releaseColumn(pos.x, pos.z);
        }
    }

    public static void releaseAll() {
        if (pagesTexture != 0) {
            GL11.glDeleteTextures(pagesTexture);
            pagesTexture = 0;
        }
        if (bricksTexture != 0) {
            GL11.glDeleteTextures(bricksTexture);
            bricksTexture = 0;
        }
        if (brickUpload != null) {
            MemoryUtil.memFree(brickUpload);
            brickUpload = null;
        }
        if (pagesUpload != null) {
            MemoryUtil.memFree(pagesUpload);
            pagesUpload = null;
        }
        CACHE.reset();
        ORIGINS.clear();
        texturePerSide = 0;
        pagesW = pagesH = 0;
        level = null;
        SOURCE.at(null);
    }

    private static float originX() {
        return (float) (cameraX - SectionPos.sectionToBlockCoord(CACHE.window.originX));
    }

    private static float originY() {
        return (float) (cameraY - SectionPos.sectionToBlockCoord(CACHE.window.originY));
    }

    private static float originZ() {
        return (float) (cameraZ - SectionPos.sectionToBlockCoord(CACHE.window.originZ));
    }

    private static void bindTextures() {
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + PAGES_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, pagesTexture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, bricksTexture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }

    /**
     * Sends what changed. The bricks' unit is left holding whichever texture was sent last, for {@link #bindTextures} to
     * set; the unpack state is left as GL starts, which every upload of vanilla's sets its own of before it reads.
     */
    private static void upload() {
        LightCache cache = CACHE;
        LightWindow window = cache.window;
        boolean remake = texturePerSide != cache.perSide();
        boolean pagesRemade = pagesW != window.sizeXZ || pagesH != window.sizeY;
        if (!remake && !pagesRemade && !cache.hasPending() && !cache.pagesDirty()) {
            return;
        }
        int active = GlStateManager._getActiveTexture();
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        if (unpackBuffer != 0) {
            GL30.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        }
        // a pages row is an odd count of shorts; vanilla's uploads leave a row length and skips behind
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);

        if (remake) {
            if (bricksTexture == 0) {
                bricksTexture = GL11.glGenTextures();
            }
            int texels = cache.perSide() * LightBricks.SIZE;
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, bricksTexture);
            parameters();
            GL12.glTexImage3D(
                    GL12.GL_TEXTURE_3D,
                    0,
                    GL30.GL_R8UI,
                    texels,
                    texels,
                    texels,
                    0,
                    GL30.GL_RED_INTEGER,
                    GL11.GL_UNSIGNED_BYTE,
                    (ByteBuffer) null);
            texturePerSide = cache.perSide();
            cache.queueAll();
        }
        if (cache.hasPending()) {
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, bricksTexture);
            if (brickUpload == null) {
                brickUpload = MemoryUtil.memAlloc(LightBricks.BYTES);
            }
            cache.drainPending(LevelLightVolume::sendBrick);
        }
        int w = window.sizeXZ;
        int h = window.sizeY;
        if (pagesRemade) {
            if (pagesTexture == 0) {
                pagesTexture = GL11.glGenTextures();
            }
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, pagesTexture);
            parameters();
            GL12.glTexImage3D(
                    GL12.GL_TEXTURE_3D,
                    0,
                    GL30.GL_R16UI,
                    w,
                    w,
                    h,
                    0,
                    GL30.GL_RED_INTEGER,
                    GL11.GL_UNSIGNED_SHORT,
                    (ByteBuffer) null);
            pagesW = w;
            pagesH = h;
        }
        if (cache.pagesDirty()) {
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, pagesTexture);
            int bw = cache.dirtyX1 - cache.dirtyX0 + 1;
            int bd = cache.dirtyZ1 - cache.dirtyZ0 + 1;
            int bh = cache.dirtyY1 - cache.dirtyY0 + 1;
            int bytes = bw * bd * bh * Short.BYTES;
            if (pagesUpload == null || pagesUpload.capacity() < bytes) {
                if (pagesUpload != null) {
                    MemoryUtil.memFree(pagesUpload);
                }
                pagesUpload = MemoryUtil.memAlloc(bytes);
            }
            ByteBuffer out = pagesUpload;
            out.clear();
            short[] pages = window.pages;
            for (int y = cache.dirtyY0; y <= cache.dirtyY1; y++) {
                for (int z = cache.dirtyZ0; z <= cache.dirtyZ1; z++) {
                    int row = cache.dirtyX0 + w * (z + w * y);
                    for (int x = 0; x < bw; x++) {
                        out.putShort(pages[row + x]);
                    }
                }
            }
            out.flip();
            GL12.glTexSubImage3D(
                    GL12.GL_TEXTURE_3D,
                    0,
                    cache.dirtyX0,
                    cache.dirtyZ0,
                    cache.dirtyY0,
                    bw,
                    bd,
                    bh,
                    GL30.GL_RED_INTEGER,
                    GL11.GL_UNSIGNED_SHORT,
                    out);
            cache.clean();
        }

        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        if (unpackBuffer != 0) {
            GL30.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        }
        RenderSystem.activeTexture(active);
    }

    private static void sendBrick(int brick) {
        ByteBuffer out = brickUpload;
        out.clear();
        out.put(CACHE.window.bricks, brick * LightBricks.BYTES, LightBricks.BYTES)
                .flip();
        int side = texturePerSide;
        GL12.glTexSubImage3D(
                GL12.GL_TEXTURE_3D,
                0,
                brick % side * LightBricks.SIZE,
                brick / side % side * LightBricks.SIZE,
                brick / (side * side) * LightBricks.SIZE,
                LightBricks.SIZE,
                LightBricks.SIZE,
                LightBricks.SIZE,
                GL30.GL_RED_INTEGER,
                GL11.GL_UNSIGNED_BYTE,
                out);
    }

    /** Integer textures are read texel by texel: anything but nearest leaves them incomplete. */
    private static void parameters() {
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
    }

    /** The client level's light as the engine stores it: nothing for a section it has no light state for. */
    private static final class LevelSource implements LightBricks.Source {

        @Nullable
        private LevelLightEngine engine;

        private boolean sky;
        private int top;

        void at(@Nullable ClientLevel level) {
            engine = level == null ? null : level.getLightEngine();
            sky = level != null && level.dimensionType().hasSkyLight();
            top = engine == null ? 0 : engine.getMaxLightSection();
        }

        @Nullable
        @Override
        public DataLayer layer(LightLayer layer, int x, int y, int z) {
            SectionPos pos = SectionPos.of(x, y, z);
            // data the engine was sent but does not store yet is not what vanilla's getLightValue reads
            if (engine.getDebugSectionType(layer, pos) == LayerLightSectionStorage.SectionType.EMPTY) {
                return null;
            }
            return engine.getLayerListener(layer).getDataLayerData(pos);
        }

        @Override
        public boolean hasSkyLight() {
            return sky;
        }

        @Override
        public int topSection() {
            return top;
        }
    }
}

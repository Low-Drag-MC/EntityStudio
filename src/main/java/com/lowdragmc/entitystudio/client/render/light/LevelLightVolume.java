package com.lowdragmc.entitystudio.client.render.light;

import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * The level's light around the camera on the GPU, for a mesh lit where each of its vertices is ({@code LightSampling},
 * design doc 82): only the sections such a mesh stands in, read when one first asks and again when the light there
 * changes. Render thread only.
 *
 * <p>Two textures. The bricks: one 16³ block of {@code R8UI} a section, {@link LightBricks}' bytes as they are. The pages:
 * one {@code R16UI} a section of a window around the camera, {@link #RENDER_DISTANCE_MARGIN} past the render distance
 * across and the light engine's whole height up, 0 where no brick is kept and otherwise the brick plus one. A shader
 * reads them in {@code es_light_volume.glsl}; the CPU reads the same in {@link LightWindow}.
 *
 * <p>Nothing is kept until a mesh asks ({@link #require}), and all of it is let go once none has for a while. A frame
 * reads at most {@link #LOAD_BUDGET} new sections and checks at most {@link #CHECK_BUDGET} kept ones for a change: a mesh
 * whose sections are not read yet takes its one place's light where they are missing, for the frames it takes.
 *
 * <p>A change is seen without listening for one: the light engine never writes a section's layer once it has handed it
 * out (it copies first, {@code LayerLightSectionStorage.setStoredLevel}), so a section whose layer is another object than
 * the one read may have changed, and one whose layer is the same has not. A section the engine stores nothing for is
 * read as vanilla's {@code getLightValue} reads it ({@link LightBricks}); one whose sky light is borrowed from a section
 * above is watched through that one.
 */
public final class LevelLightVolume {

    /**
     * Set in a packed light (its block half, bit 15: block light uses up to 240) on a mesh lit where each vertex is: the
     * shader takes the light there, and what the rest of the value says where none is kept. Never seen by vanilla.
     */
    public static final int PER_VERTEX = 0x8000;

    /** Texture units: past the twelve a program of ours binds its samplers to, beside the instance buffer's 15. */
    public static final int PAGES_UNIT = 13;

    public static final int BRICKS_UNIT = 14;

    static final int LOAD_BUDGET = 96;
    static final int CHECK_BUDGET = 256;
    /** Sections past the render distance on each side: a mesh reaching past it still finds the light at its far end. */
    static final int RENDER_DISTANCE_MARGIN = 1;
    /** How many frames nobody asks before all of it is let go: about half a minute. */
    static final int RELEASE_FRAMES = 1800;
    /** Bricks a side of the bricks texture: 4 to start, 16 at most (4096 sections, 16 MB). */
    static final int FIRST_PER_SIDE = 4;

    static final int MAX_PER_SIDE = 16;

    private static final long NONE = Long.MIN_VALUE;
    /** A program not asked about yet; one asked about holds its origin's location, -1 when it reads no volume. */
    private static final int UNKNOWN = Integer.MIN_VALUE;

    private static final LightWindow WINDOW = new LightWindow();
    private static final Long2IntOpenHashMap KEPT = new Long2IntOpenHashMap();
    private static final IntArrayList PENDING = new IntArrayList();
    private static final Int2IntOpenHashMap ORIGINS = new Int2IntOpenHashMap();

    static {
        KEPT.defaultReturnValue(-1);
        ORIGINS.defaultReturnValue(UNKNOWN);
    }

    @Nullable
    private static ClientLevel level;

    private static final LevelSource SOURCE = new LevelSource();

    /** The frame asked in last, and the window cells asked for in it. */
    private static int frame = Integer.MIN_VALUE;

    private static int[] asked = new int[0];
    private static int loadsThisFrame;
    private static int checkCursor;
    /** The frame no brick could be had in: every one held a section asked for in it. */
    private static int fullFrame = Integer.MIN_VALUE;

    private static double cameraX, cameraY, cameraZ;

    /** Per brick: the section it holds (or NONE), the frame it was last asked for, what it was read from. */
    private static long[] brickSection = new long[0];

    private static int[] brickUsed = new int[0];
    private static Object[] brickBlock = new Object[0];
    private static Object[] brickSky = new Object[0];
    private static int[] brickSkyFrom = new int[0];
    private static boolean[] brickPending = new boolean[0];
    private static int brickCount;
    /** Bricks a side the arrays are sized for, and the one the texture was made at (0 = none made). */
    private static int perSide;

    private static int texturePerSide;
    private static int pagesTexture;
    private static int bricksTexture;
    private static int pagesW, pagesH;
    /** The window cells whose page changed since the upload, a box of them; empty while the low corner is past the high. */
    private static int dirtyX0, dirtyY0, dirtyZ0, dirtyX1 = -1, dirtyY1 = -1, dirtyZ1 = -1;

    /** What a compute program's dispatch found on the two units, handed back after it. */
    private static boolean computeBound;

    private static int computePages, computeBricks;

    @Nullable
    private static ByteBuffer brickUpload;

    @Nullable
    private static ByteBuffer pagesUpload;

    // what the last frame did, for tests and the profiler
    private static int loadsLastFrame, reloadsThisFrame, reloadsLastFrame;

    private LevelLightVolume() {}

    /**
     * Asks for the light of the blocks in a box of world positions this frame: what a mesh lit where its vertices are
     * stands in. Read now if it is not kept and the frame's budget allows; otherwise the shader finds it missing.
     *
     * @return whether the volume can serve this level: false with no level, off the render thread
     */
    public static boolean require(
            @Nullable ClientLevel at, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (at == null || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        begin(at);
        LightWindow window = WINDOW;
        // a block out on every side: the half-block step along the normal, then the blocks around the point
        int x0 = Math.max(SectionPos.blockToSectionCoord(minX - 1.5), window.originX);
        int y0 = Math.max(SectionPos.blockToSectionCoord(minY - 1.5), window.originY);
        int z0 = Math.max(SectionPos.blockToSectionCoord(minZ - 1.5), window.originZ);
        int x1 = Math.min(SectionPos.blockToSectionCoord(maxX + 1.5), window.originX + window.sizeXZ - 1);
        int y1 = Math.min(SectionPos.blockToSectionCoord(maxY + 1.5), window.originY + window.sizeY - 1);
        int z1 = Math.min(SectionPos.blockToSectionCoord(maxZ + 1.5), window.originZ + window.sizeXZ - 1);
        for (int sy = y0; sy <= y1; sy++) {
            for (int sz = z0; sz <= z1; sz++) {
                for (int sx = x0; sx <= x1; sx++) {
                    int page = window.page(sx, sy, sz);
                    if (asked[page] == frame) {
                        continue;
                    }
                    asked[page] = frame;
                    long key = SectionPos.asLong(sx, sy, sz);
                    int brick = KEPT.get(key);
                    if (brick >= 0) {
                        // not asked for last frame, so not among those checked for a change: checked now
                        if (brickUsed[brick] < frame - 1) {
                            checkOne(brick);
                        }
                        brickUsed[brick] = frame;
                        continue;
                    }
                    if (loadsThisFrame >= LOAD_BUDGET) {
                        asked[page] = Integer.MIN_VALUE; // asked again by the next mesh, or the next frame
                        continue;
                    }
                    brick = allocate();
                    if (brick < 0) {
                        continue;
                    }
                    loadsThisFrame++;
                    brickSection[brick] = key;
                    brickUsed[brick] = frame;
                    read(brick, sx, sy, sz);
                    KEPT.put(key, brick);
                    window.pages[page] = (short) (brick + 1);
                    dirty(sx - window.originX, sy - window.originY, sz - window.originZ);
                }
            }
        }
        return true;
    }

    /**
     * Points a program of ours at the volume: the two textures on their units ({@link #pointSamplers} pointed its
     * samplers there when it was linked) and the camera's place in the window. The program in use; nothing when nothing
     * asked this frame. Before a draw of a mesh lit where its vertices are.
     */
    public static void bind(int program) {
        if (!live() || level == null) {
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
     * Points a newly linked program's two samplers at the volume's units, once for its life. Left unset they read unit
     * 0, where the program's 2D {@code Sampler0} is, and two sampler types on one unit make GL refuse every draw with
     * the program, lit where its vertices are or not.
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
     * The same for a compute program in use, whose samplers {@link ComputeProgram#load} pointed. What the units held is
     * handed back by {@link #unbindCompute}: a shader pack's programs read whatever their own units hold.
     *
     * @return whether it was bound: false when nothing asked this frame
     */
    public static boolean bindCompute(ComputeProgram program) {
        if (!live() || level == null) {
            return false;
        }
        // before the upload, which leaves its texture on the bricks' unit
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

    /** Hands back what {@link #bindCompute} found on the two units; nothing when it bound nothing. */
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

    private static void bindTextures() {
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + PAGES_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, pagesTexture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, bricksTexture);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
    }

    /**
     * The light at a camera-relative point on a surface facing {@code (nx, ny, nz)}, packed as vanilla packs it: what the
     * shader takes there, for a draw the CPU lights. {@code fallback} where nothing around it is kept.
     */
    public static int sample(float x, float y, float z, float nx, float ny, float nz, int fallback) {
        if (perSide == 0 || frame != ESFrameDriver.frame()) {
            return fallback;
        }
        return WINDOW.sample(x + cameraX, y + cameraY, z + cameraZ, nx, ny, nz, fallback);
    }

    /** Whether anything asked this frame: what {@link #bind} binds for. */
    public static boolean live() {
        return perSide != 0 && frame == ESFrameDriver.frame();
    }

    /** Sections read for the first time last frame. */
    public static int loadsLastFrame() {
        return frame == ESFrameDriver.frame() ? loadsLastFrame : loadsThisFrame;
    }

    /** Kept sections read again because their light changed, last frame. */
    public static int reloadsLastFrame() {
        return reloadsLastFrame;
    }

    /** Sections kept now. */
    public static int kept() {
        return KEPT.size();
    }

    /** Programs were deleted, and GL hands their names to the next ones: the uniform locations go with them. */
    public static void invalidateProgramCache() {
        ORIGINS.clear();
    }

    /** Lets go of everything once nobody has asked for a while. Once a frame. */
    public static void sweep() {
        if (perSide != 0 && ESFrameDriver.frame() - frame > RELEASE_FRAMES) {
            releaseAll();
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
        KEPT.clear();
        PENDING.clear();
        ORIGINS.clear();
        WINDOW.place(0, 0, 0, 0, 0);
        WINDOW.bricks = new byte[0];
        asked = new int[0];
        brickSection = new long[0];
        brickUsed = new int[0];
        brickBlock = new Object[0];
        brickSky = new Object[0];
        brickSkyFrom = new int[0];
        brickPending = new boolean[0];
        brickCount = 0;
        checkCursor = 0;
        fullFrame = Integer.MIN_VALUE;
        perSide = 0;
        texturePerSide = 0;
        pagesW = pagesH = 0;
        clean();
        level = null;
        frame = Integer.MIN_VALUE;
    }

    // ---- the frame

    private static void begin(ClientLevel at) {
        if (at != level) {
            releaseAll();
            level = at;
        }
        int now = ESFrameDriver.frame();
        if (now != frame) {
            int previous = frame;
            loadsLastFrame = previous == now - 1 ? loadsThisFrame : 0;
            reloadsLastFrame = previous == now - 1 ? reloadsThisFrame : 0;
            frame = now;
            loadsThisFrame = 0;
            reloadsThisFrame = 0;
            // the level's light is up to date for the frame by the first mesh to ask: the client applies its updates
            // before it draws entities
            if (previous == now - 1) {
                check(previous);
            }
        }
        if (perSide == 0) {
            grow(FIRST_PER_SIDE);
        }
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        cameraX = camera.x;
        cameraY = camera.y;
        cameraZ = camera.z;
        int sizeXZ = 2 * (Minecraft.getInstance().options.getEffectiveRenderDistance() + RENDER_DISTANCE_MARGIN) + 1;
        int sizeY = at.getLightEngine().getLightSectionCount();
        int originX = SectionPos.blockToSectionCoord(cameraX) - sizeXZ / 2;
        int originY = at.getLightEngine().getMinLightSection();
        int originZ = SectionPos.blockToSectionCoord(cameraZ) - sizeXZ / 2;
        LightWindow window = WINDOW;
        if (originX != window.originX
                || originY != window.originY
                || originZ != window.originZ
                || sizeXZ != window.sizeXZ
                || sizeY != window.sizeY) {
            moveWindow(originX, originY, originZ, sizeXZ, sizeY);
        }
    }

    private static void moveWindow(int originX, int originY, int originZ, int sizeXZ, int sizeY) {
        LightWindow window = WINDOW;
        window.place(originX, originY, originZ, sizeXZ, sizeY);
        if (asked.length != window.pages.length) {
            asked = new int[window.pages.length];
        }
        Arrays.fill(asked, Integer.MIN_VALUE);
        for (var entry : KEPT.long2IntEntrySet()) {
            long key = entry.getLongKey();
            int page = window.page(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
            if (page >= 0) {
                window.pages[page] = (short) (entry.getIntValue() + 1);
            }
        }
        // every page, and only this window's: a box left from a larger one would reach past it
        clean();
        dirty(0, 0, 0);
        dirty(sizeXZ - 1, sizeY - 1, sizeXZ - 1);
    }

    /** Marks a window cell's page changed. */
    private static void dirty(int x, int y, int z) {
        if (dirtyX0 > dirtyX1) {
            dirtyX0 = dirtyX1 = x;
            dirtyY0 = dirtyY1 = y;
            dirtyZ0 = dirtyZ1 = z;
            return;
        }
        dirtyX0 = Math.min(dirtyX0, x);
        dirtyY0 = Math.min(dirtyY0, y);
        dirtyZ0 = Math.min(dirtyZ0, z);
        dirtyX1 = Math.max(dirtyX1, x);
        dirtyY1 = Math.max(dirtyY1, y);
        dirtyZ1 = Math.max(dirtyZ1, z);
    }

    private static void clean() {
        dirtyX0 = dirtyY0 = dirtyZ0 = 0;
        dirtyX1 = dirtyY1 = dirtyZ1 = -1;
    }

    private static float originX() {
        return (float) (cameraX - SectionPos.sectionToBlockCoord(WINDOW.originX));
    }

    private static float originY() {
        return (float) (cameraY - SectionPos.sectionToBlockCoord(WINDOW.originY));
    }

    private static float originZ() {
        return (float) (cameraZ - SectionPos.sectionToBlockCoord(WINDOW.originZ));
    }

    /**
     * Up to the budget of the sections asked for in the frame before, in turn: read again those whose light is no longer
     * what was read. Once a frame, before any mesh is drawn, so whichever way a mesh is drawn it finds the change; one
     * not asked for then is checked when it is asked for again ({@link #require}).
     */
    private static void check(int asked) {
        int count = brickCount;
        if (count == 0) {
            return;
        }
        if (checkCursor >= count) {
            checkCursor = 0;
        }
        int checked = 0;
        for (int n = count; n > 0 && checked < CHECK_BUDGET; n--) {
            int brick = checkCursor;
            checkCursor = checkCursor + 1 >= count ? 0 : checkCursor + 1;
            if (brickSection[brick] == NONE || brickUsed[brick] != asked) {
                continue;
            }
            checked++;
            checkOne(brick);
        }
    }

    private static void checkOne(int brick) {
        long key = brickSection[brick];
        int sx = SectionPos.x(key);
        int sy = SectionPos.y(key);
        int sz = SectionPos.z(key);
        SOURCE.at(level);
        DataLayer block = SOURCE.layer(LightLayer.BLOCK, sx, sy, sz);
        int skyFrom = LightBricks.skyFrom(SOURCE, sx, sy, sz);
        DataLayer sky = skyFrom == LightBricks.SKY_NONE || skyFrom == LightBricks.SKY_FROM_TOP
                ? null
                : SOURCE.layer(LightLayer.SKY, sx, skyFrom, sz);
        if (block != brickBlock[brick] || sky != brickSky[brick] || skyFrom != brickSkyFrom[brick]) {
            store(brick, sy, block, sky, skyFrom);
            reloadsThisFrame++;
        }
    }

    private static void read(int brick, int sx, int sy, int sz) {
        SOURCE.at(level);
        DataLayer block = SOURCE.layer(LightLayer.BLOCK, sx, sy, sz);
        int skyFrom = LightBricks.skyFrom(SOURCE, sx, sy, sz);
        DataLayer sky = skyFrom == LightBricks.SKY_NONE || skyFrom == LightBricks.SKY_FROM_TOP
                ? null
                : SOURCE.layer(LightLayer.SKY, sx, skyFrom, sz);
        store(brick, sy, block, sky, skyFrom);
    }

    private static void store(int brick, int sy, @Nullable DataLayer block, @Nullable DataLayer sky, int skyFrom) {
        LightBricks.pack(WINDOW.bricks, brick * LightBricks.BYTES, sy, block, sky, skyFrom);
        brickBlock[brick] = block;
        brickSky[brick] = sky;
        brickSkyFrom[brick] = skyFrom;
        if (!brickPending[brick]) {
            brickPending[brick] = true;
            PENDING.add(brick);
        }
    }

    // ---- bricks

    /** A brick to read a section into: a new one (growing the texture), or the one longest not asked for. */
    private static int allocate() {
        if (brickCount == perSide * perSide * perSide) {
            if (perSide < MAX_PER_SIDE) {
                grow(perSide * 2);
            } else if (fullFrame == frame) {
                return -1;
            } else {
                int brick = evict();
                if (brick < 0) {
                    fullFrame = frame;
                }
                return brick;
            }
        }
        return brickCount++;
    }

    private static int evict() {
        int oldest = -1;
        for (int b = 0; b < brickCount; b++) {
            if (brickUsed[b] != frame && (oldest < 0 || brickUsed[b] < brickUsed[oldest])) {
                oldest = b;
            }
        }
        if (oldest < 0) {
            return -1;
        }
        long key = brickSection[oldest];
        KEPT.remove(key);
        LightWindow window = WINDOW;
        int sx = SectionPos.x(key);
        int sy = SectionPos.y(key);
        int sz = SectionPos.z(key);
        int page = window.page(sx, sy, sz);
        if (page >= 0) {
            window.pages[page] = 0;
            dirty(sx - window.originX, sy - window.originY, sz - window.originZ);
        }
        brickSection[oldest] = NONE;
        return oldest;
    }

    /** Sizes the arrays for {@code side}³ bricks; the texture is made again, every brick sent again, at the upload. */
    private static void grow(int side) {
        int capacity = side * side * side;
        int was = brickSection.length;
        brickSection = Arrays.copyOf(brickSection, capacity);
        Arrays.fill(brickSection, was, capacity, NONE);
        brickUsed = Arrays.copyOf(brickUsed, capacity);
        brickBlock = Arrays.copyOf(brickBlock, capacity);
        brickSky = Arrays.copyOf(brickSky, capacity);
        brickSkyFrom = Arrays.copyOf(brickSkyFrom, capacity);
        brickPending = Arrays.copyOf(brickPending, capacity);
        WINDOW.bricks = Arrays.copyOf(WINDOW.bricks, capacity * LightBricks.BYTES);
        perSide = side;
    }

    // ---- GL

    /**
     * Sends what changed: bricks read since, and the box of pages changed since. The bricks' unit is left holding
     * whichever texture was sent last, for {@link #bindTextures} to set; the unpack state is left as GL starts, which
     * every upload of vanilla's sets its own of before it reads.
     */
    private static void upload() {
        boolean remake = texturePerSide != perSide;
        boolean pagesRemade = pagesW != WINDOW.sizeXZ || pagesH != WINDOW.sizeY;
        boolean pagesDirty = dirtyX0 <= dirtyX1;
        if (!remake && !pagesRemade && PENDING.isEmpty() && !pagesDirty) {
            return;
        }
        int active = GlStateManager._getActiveTexture();
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + BRICKS_UNIT);
        int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        if (unpackBuffer != 0) {
            GL30.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        }
        // a pages row is an odd count of shorts; vanilla's own uploads leave a row length and skips behind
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
            int texels = perSide * LightBricks.SIZE;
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
            texturePerSide = perSide;
            PENDING.clear();
            for (int b = 0; b < brickCount; b++) {
                brickPending[b] = brickSection[b] != NONE;
                if (brickPending[b]) {
                    PENDING.add(b);
                }
            }
        }
        if (!PENDING.isEmpty()) {
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, bricksTexture);
            if (brickUpload == null) {
                brickUpload = MemoryUtil.memAlloc(LightBricks.BYTES);
            }
            for (int i = 0; i < PENDING.size(); i++) {
                int brick = PENDING.getInt(i);
                brickPending[brick] = false;
                brickUpload.clear();
                brickUpload
                        .put(WINDOW.bricks, brick * LightBricks.BYTES, LightBricks.BYTES)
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
                        brickUpload);
            }
            PENDING.clear();
        }
        int w = WINDOW.sizeXZ;
        int h = WINDOW.sizeY;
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
            // the window was placed when it changed size: every page is in the box
        }
        if (pagesDirty) {
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, pagesTexture);
            int bw = dirtyX1 - dirtyX0 + 1;
            int bd = dirtyZ1 - dirtyZ0 + 1;
            int bh = dirtyY1 - dirtyY0 + 1;
            int bytes = bw * bd * bh * Short.BYTES;
            if (pagesUpload == null || pagesUpload.capacity() < bytes) {
                if (pagesUpload != null) {
                    MemoryUtil.memFree(pagesUpload);
                }
                pagesUpload = MemoryUtil.memAlloc(Math.max(bytes, w * w * h * Short.BYTES));
            }
            ByteBuffer out = pagesUpload;
            out.clear();
            short[] pages = WINDOW.pages;
            for (int y = dirtyY0; y <= dirtyY1; y++) {
                for (int z = dirtyZ0; z <= dirtyZ1; z++) {
                    int row = dirtyX0 + w * (z + w * y);
                    for (int x = 0; x < bw; x++) {
                        out.putShort(pages[row + x]);
                    }
                }
            }
            out.flip();
            GL12.glTexSubImage3D(
                    GL12.GL_TEXTURE_3D,
                    0,
                    dirtyX0,
                    dirtyZ0,
                    dirtyY0,
                    bw,
                    bd,
                    bh,
                    GL30.GL_RED_INTEGER,
                    GL11.GL_UNSIGNED_SHORT,
                    out);
            clean();
        }

        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        if (unpackBuffer != 0) {
            GL30.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        }
        RenderSystem.activeTexture(active);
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

    /** The client level's light, as the engine stores it: nothing for a section it has no light state for. */
    private static final class LevelSource implements LightBricks.Source {

        private LevelLightEngine engine;
        private boolean sky;
        private int top;

        void at(ClientLevel level) {
            engine = level.getLightEngine();
            sky = level.dimensionType().hasSkyLight();
            top = engine.getMaxLightSection();
        }

        @Nullable
        @Override
        public DataLayer layer(LightLayer layer, int x, int y, int z) {
            SectionPos pos = SectionPos.of(x, y, z);
            // what the engine has been sent but does not store yet is not what vanilla's getLightValue reads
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

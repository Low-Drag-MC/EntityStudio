package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.mojang.blaze3d.platform.GlStateManager;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * What {@link IrisBatch} hands the GPU for each of its subjects, a row each: its transform, which the posing kernel puts
 * its vertices in place by, and its custom primitive data. The kernel reads the table as a storage buffer; a pack's
 * program with a shader graph in it reads the same one as a buffer texture ({@code es_pack_subject.glsl}), as a pack
 * may keep every storage binding for itself.
 *
 * <p>Such a program finds its subject's row in a vertex attribute that is the same for the whole of a subject's draw:
 * an instanced one over a buffer that counts 0, 1, 2..., each draw being one instance whose base instance is its row.
 * {@code gl_DrawID} says the same, and needs a GLSL version packs do not ask for. A multi-draw takes a base instance
 * from an indirect table only, so these are drawn from one ({@link #multiDraw}). Render thread.
 */
final class IrisSubjectRows {

    /** Texels of a row before its custom data: the transform's three rows, then the normal matrix's three. */
    static final int TRANSFORM_TEXELS = 6;

    private static final int FLOATS_PER_TEXEL = 4;

    /** Index count, instance count, first index, base vertex, base instance. */
    private static final int COMMAND_INTS = 5;

    /** In texels. */
    private final ScratchCapacity tableRoom = new ScratchCapacity(8192);

    private final ScratchCapacity commandRoom = new ScratchCapacity(256);

    @Nullable
    private FloatBuffer table;

    private int tableBuffer;
    private int tableTexture;
    /** The buffer was given new storage since the texture was last attached to it. */
    private boolean tableMoved;

    private int stride;
    private int rows;

    @Nullable
    private IntBuffer commands;

    private int commandBuffer;

    /** Never made smaller: four bytes a subject, and vertex arrays name it. */
    private int rowNumbers;

    private int rowNumbersHeld;

    private static int maxTexels;

    /** The most subjects whose rows, at their longest, one buffer texture can hold. */
    static int maxSubjects() {
        if (maxTexels == 0) {
            maxTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        }
        return maxTexels / (TRANSFORM_TEXELS + GraphSurfaceUniforms.CUSTOM_TEXELS);
    }

    // ---- the table

    /** Starts a table of {@code subjects} rows with {@code customTexels} texels of custom data each. */
    void begin(int subjects, int customTexels) {
        rows = subjects;
        stride = TRANSFORM_TEXELS + customTexels;
        if (tableRoom.request(rows * stride) || table == null) {
            freeTable();
            table = MemoryUtil.memAllocFloat(tableRoom.capacity() * FLOATS_PER_TEXEL);
        }
        table.clear();
    }

    /** Texels a row takes. */
    int stride() {
        return stride;
    }

    /**
     * Writes a subject's row.
     *
     * @param placed     object to camera-relative
     * @param normal     what turns its normals there
     * @param customData its custom primitive data, 0 past its end, or null for none
     */
    void put(int row, Matrix4f placed, Matrix3f normal, @Nullable float[] customData) {
        int at = row * stride * FLOATS_PER_TEXEL;
        texel(at, placed.m00(), placed.m10(), placed.m20(), placed.m30());
        texel(at + 4, placed.m01(), placed.m11(), placed.m21(), placed.m31());
        texel(at + 8, placed.m02(), placed.m12(), placed.m22(), placed.m32());
        texel(at + 12, normal.m00(), normal.m10(), normal.m20(), 0f);
        texel(at + 16, normal.m01(), normal.m11(), normal.m21(), 0f);
        texel(at + 20, normal.m02(), normal.m12(), normal.m22(), 0f);
        at += TRANSFORM_TEXELS * FLOATS_PER_TEXEL;
        int floats = (stride - TRANSFORM_TEXELS) * FLOATS_PER_TEXEL;
        for (int i = 0; i < floats; i++) {
            table.put(at + i, customData != null && i < customData.length ? customData[i] : 0f);
        }
    }

    private void texel(int at, float x, float y, float z, float w) {
        table.put(at, x).put(at + 1, y).put(at + 2, z).put(at + 3, w);
    }

    void upload() {
        if (tableBuffer == 0) {
            tableBuffer = GlStateManager._glGenBuffers();
        }
        table.position(0).limit(rows * stride * FLOATS_PER_TEXEL);
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, tableBuffer);
        // orphaned first: the other pass's draws may still be reading it, and writing over that waits for them
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, tableBytes(), GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, table);
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        tableMoved = true;
    }

    private long tableBytes() {
        return (long) tableRoom.capacity() * FLOATS_PER_TEXEL * Float.BYTES;
    }

    int buffer() {
        return tableBuffer;
    }

    /** The table as {@code es_SubjectData} reads it. */
    int texture() {
        if (tableTexture == 0) {
            tableTexture = GL11.glGenTextures();
            tableMoved = true;
        }
        if (tableMoved) {
            tableMoved = false;
            int active = GlStateManager._getActiveTexture();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, tableTexture);
            GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, tableBuffer);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, 0);
            GlStateManager._activeTexture(active);
        }
        return tableTexture;
    }

    // ---- draws that say their row

    /** Points the bound vertex array's {@code location} at the row numbers. Leaves the array buffer bound to them. */
    void rowAttribute(int location) {
        if (rowNumbers == 0) {
            rowNumbers = GlStateManager._glGenBuffers();
        }
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, rowNumbers);
        GlStateManager._enableVertexAttribArray(location);
        GL30.glVertexAttribIPointer(location, 1, GL11.GL_INT, 0, 0L);
        GlCaps.attributeDivisor(location, 1);
    }

    void beginDraws(int count) {
        if (commandRoom.request(count) || commands == null) {
            freeCommands();
            commands = MemoryUtil.memAllocInt(commandRoom.capacity() * COMMAND_INTS);
        }
        commands.clear();
    }

    /** Adds a subject's draw, after those added before it. */
    void addDraw(int indexCount, long indexByteOffset, int baseVertex, int row) {
        commands.put(indexCount)
                .put(1)
                .put((int) (indexByteOffset / Integer.BYTES))
                .put(baseVertex)
                .put(row);
    }

    void uploadDraws() {
        commands.flip();
        if (commandBuffer == 0) {
            commandBuffer = GlStateManager._glGenBuffers();
        }
        GlStateManager._glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, commandBuffer);
        GL15.glBufferData(GL40.GL_DRAW_INDIRECT_BUFFER, commands, GL15.GL_STREAM_DRAW);
        GlStateManager._glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0);
        holdRowNumbers();
    }

    private void holdRowNumbers() {
        if (rowNumbersHeld >= rows) {
            return;
        }
        if (rowNumbers == 0) {
            rowNumbers = GlStateManager._glGenBuffers();
        }
        int held = Math.max(1024, Integer.highestOneBit(rows - 1) << 1);
        IntBuffer numbers = MemoryUtil.memAllocInt(held);
        try {
            for (int i = 0; i < held; i++) {
                numbers.put(i, i);
            }
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, rowNumbers);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, numbers, GL15.GL_STATIC_DRAW);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(numbers);
        }
        rowNumbersHeld = held;
    }

    /** Draws {@code count} of the draws added, from the {@code first}, out of the bound array and its indices. */
    void multiDraw(int first, int count) {
        GlStateManager._glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, commandBuffer);
        GL43.glMultiDrawElementsIndirect(
                GL11.GL_TRIANGLES, GL11.GL_UNSIGNED_INT, (long) first * COMMAND_INTS * Integer.BYTES, count, 0);
        GlStateManager._glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0);
    }

    // ---- upkeep

    /** Shrinks what is held to what the passes have needed lately. */
    void endFrame() {
        if (tableRoom.endFrame()) {
            freeTable();
        }
        if (commandRoom.endFrame()) {
            freeCommands();
        }
    }

    long gpuBytes() {
        return (tableBuffer == 0 ? 0L : tableBytes())
                + (commandBuffer == 0 ? 0L : (long) commandRoom.capacity() * COMMAND_INTS * Integer.BYTES)
                + (long) rowNumbersHeld * Integer.BYTES;
    }

    /** Frees everything. Vertex arrays naming the row numbers go first. */
    void close() {
        freeTable();
        freeCommands();
        tableRoom.reset();
        commandRoom.reset();
        if (rowNumbers != 0) {
            GlStateManager._glDeleteBuffers(rowNumbers);
            rowNumbers = 0;
            rowNumbersHeld = 0;
        }
    }

    private void freeTable() {
        if (table != null) {
            MemoryUtil.memFree(table);
            table = null;
        }
        if (tableTexture != 0) {
            GL11.glDeleteTextures(tableTexture);
            tableTexture = 0;
        }
        if (tableBuffer != 0) {
            GlStateManager._glDeleteBuffers(tableBuffer);
            tableBuffer = 0;
        }
    }

    private void freeCommands() {
        if (commands != null) {
            MemoryUtil.memFree(commands);
            commands = null;
        }
        if (commandBuffer != 0) {
            GlStateManager._glDeleteBuffers(commandBuffer);
            commandBuffer = 0;
        }
    }
}

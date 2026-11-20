package com.lowdragmc.entitystudio.core.controlrig;

import java.util.Arrays;
import org.joml.Vector3fc;

/**
 * What a rig asked to have drawn this evaluation: lines and points in rig space, for seeing what the logic is doing.
 * Cleared before each evaluation and read by whoever shows the rig; nothing is drawn unless somebody looks.
 *
 * <p>Vertices and instructions are kept in arrays that only ever grow, so a rig that draws the same things every
 * frame allocates nothing after the first.
 *
 * @implNote Unreal's {@code FRigVMDrawInterface} and its {@code FRigVMDrawInstruction}.
 */
public final class RigDrawInterface {

    /** How an instruction's vertices are joined. */
    public enum Primitive {
        POINTS,
        /** Vertices in pairs. */
        LINES,
        /** Each vertex to the next. */
        LINE_STRIP
    }

    private static final Primitive[] PRIMITIVES = Primitive.values();

    private float[] vertices = new float[3 * 64];
    private int vertexCount;
    // per instruction: primitive, first vertex, vertex count, colour (ARGB)
    private int[] instructions = new int[4 * 16];
    private float[] thickness = new float[16];
    private int instructionCount;
    private boolean enabled = true;

    /** Whether anything is recorded at all; off, every call here returns at once. */
    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void reset() {
        vertexCount = 0;
        instructionCount = 0;
    }

    public void line(Vector3fc a, Vector3fc b, int argb, float thickness) {
        if (!enabled) {
            return;
        }
        begin(Primitive.LINES, argb, thickness);
        vertex(a.x(), a.y(), a.z());
        vertex(b.x(), b.y(), b.z());
    }

    public void point(Vector3fc p, int argb, float size) {
        if (!enabled) {
            return;
        }
        begin(Primitive.POINTS, argb, size);
        vertex(p.x(), p.y(), p.z());
    }

    /**
     * Starts an instruction; {@link #vertex} then adds to it until the next one starts.
     *
     * @param thickness line width or point size, in pixels
     */
    public void begin(Primitive primitive, int argb, float thickness) {
        if (!enabled) {
            return;
        }
        if (instructionCount == this.thickness.length) {
            instructions = Arrays.copyOf(instructions, instructions.length * 2);
            this.thickness = Arrays.copyOf(this.thickness, this.thickness.length * 2);
        }
        int at = instructionCount * 4;
        instructions[at] = primitive.ordinal();
        instructions[at + 1] = vertexCount;
        instructions[at + 2] = 0;
        instructions[at + 3] = argb;
        this.thickness[instructionCount++] = thickness;
    }

    public void vertex(float x, float y, float z) {
        if (!enabled || instructionCount == 0) {
            return;
        }
        if ((vertexCount + 1) * 3 > vertices.length) {
            vertices = Arrays.copyOf(vertices, vertices.length * 2);
        }
        int at = vertexCount++ * 3;
        vertices[at] = x;
        vertices[at + 1] = y;
        vertices[at + 2] = z;
        instructions[(instructionCount - 1) * 4 + 2]++;
    }

    public int instructionCount() {
        return instructionCount;
    }

    public Primitive primitive(int instruction) {
        return PRIMITIVES[instructions[instruction * 4]];
    }

    /** The index of an instruction's first vertex; see {@link #vertices}. */
    public int firstVertex(int instruction) {
        return instructions[instruction * 4 + 1];
    }

    public int vertexCount(int instruction) {
        return instructions[instruction * 4 + 2];
    }

    public int color(int instruction) {
        return instructions[instruction * 4 + 3];
    }

    public float thickness(int instruction) {
        return thickness[instruction];
    }

    /** Every vertex, three floats each, in rig space. Valid up to the last instruction's last vertex. */
    public float[] vertices() {
        return vertices;
    }
}

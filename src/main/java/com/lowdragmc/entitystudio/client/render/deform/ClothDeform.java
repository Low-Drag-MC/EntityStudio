package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

/**
 * Cloth as a deformation stage, the second writer of the pool after {@link SkinDeform} (doc 72 §4.7): the simulated
 * particles in, each cloth's section rebuilt from them and blended into what skinning just wrote, in place. Every draw
 * that reads the pool — instanced, a shader pack's, its shadow pass, a second drawing of the same body — then draws the
 * cloth without knowing there is one.
 *
 * <p>A frame is one upload of every cloth's particles (sixteen bytes a particle for the position, sixteen for the
 * normal: a 11 × 17 cape is six kilobytes) and one dispatch per cloth. What a drawn vertex is made of — its
 * triangle, its barycentric coordinates, its offsets — is the cloth's build's, uploaded once and kept while it is used.
 */
public final class ClothDeform implements AutoCloseable {

    /** Storage buffer binding points, matching es_cloth.comp. */
    private static final int BINDING_PARTICLES = 0;

    private static final int BINDING_MAPPING = 1;
    private static final int BINDING_POOL = 2;

    /** Ints a mapping slot takes: four vec4s. */
    static final int SLOT_INTS = 16;
    /** Floats a particle takes: its position and its normal, a vec4 each. */
    static final int PARTICLE_FLOATS = 8;

    /** Frames a build's mapping survives without being drawn, as a pool slot does. */
    private static final int KEEP_FRAMES = 60;

    @Nullable
    private ComputeProgram program;

    private boolean attempted;

    @Nullable
    private ShaderSSBO particles;

    private FloatBuffer staging = BufferUtils.createFloatBuffer(0);
    private int particleFloats;
    private int particleCapacity;
    /** Floats the particles hold room for, staged here and on the GPU. */
    private final ScratchCapacity particleRoom = new ScratchCapacity(4096);

    private final Map<ClothBuild, Mapping> mappings = new IdentityHashMap<>();
    private final List<Subject> subjects = new ArrayList<>();
    private int subjectCount;
    private long frame;

    private static final class Mapping {
        final ShaderSSBO buffer;
        final int vertices;
        final int influences;
        long usedInFrame;

        Mapping(ShaderSSBO buffer, int vertices, int influences) {
            this.buffer = buffer;
            this.vertices = vertices;
            this.influences = influences;
        }
    }

    /** One cloth queued this frame. Reused from frame to frame. */
    private static final class Subject {
        Mapping mapping;
        int particleBase;
        int outputBase;
        float scale;
        float blendWeight;
    }

    /** Whether this client can run it. Compiles on first ask, and at most once. */
    public boolean isAvailable() {
        if (!attempted) {
            attempted = true;
            program = ComputeProgram.load(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shaders/es_cloth.comp"));
        }
        return program != null;
    }

    /** Forgets the frame's particles and cloths. */
    public void beginFrame() {
        particleFloats = 0;
        subjectCount = 0;
    }

    /**
     * Queues one cloth to be blended into the pool this frame, its particles copied now.
     *
     * @param outputBase where its section starts in the pool, in vertices
     * @return false when it cannot be: nothing simulated yet, or this client has no compute stage
     */
    public boolean add(ClothInstance cloth, int outputBase) {
        ClothBuild build = cloth.build();
        if (build == null || !cloth.hasResult()) {
            return false;
        }
        return add(build, cloth.positions(), cloth.normals(), cloth.scale(), cloth.blendWeight(), outputBase);
    }

    /**
     * The same for a build and particles given directly: what a cloth's instance hands over, by hand.
     *
     * @param positions the particles, the space the pool's vertices are in; {@code normals} unit, the same space
     * @param scale     a mesh unit in that space
     */
    public boolean add(
            ClothBuild build, float[] positions, float[] normals, float scale, float blendWeight, int outputBase) {
        if (!isAvailable()) {
            return false;
        }
        Mapping mapping = mappings.get(build);
        if (mapping == null) {
            mapping = upload(build.renderMapping());
            mappings.put(build, mapping);
        }
        mapping.usedInFrame = frame;
        int count = positions.length / 3;
        int base = particleFloats / PARTICLE_FLOATS;
        ensureStaging(particleFloats + count * PARTICLE_FLOATS);
        int at = particleFloats;
        for (int i = 0; i < count; i++) {
            staging.put(at++, positions[3 * i]);
            staging.put(at++, positions[3 * i + 1]);
            staging.put(at++, positions[3 * i + 2]);
            staging.put(at++, 0f);
            staging.put(at++, normals[3 * i]);
            staging.put(at++, normals[3 * i + 1]);
            staging.put(at++, normals[3 * i + 2]);
            staging.put(at++, 0f);
        }
        particleFloats = at;
        if (subjects.size() <= subjectCount) {
            subjects.add(new Subject());
        }
        Subject subject = subjects.get(subjectCount++);
        subject.mapping = mapping;
        subject.particleBase = base;
        subject.outputBase = outputBase;
        subject.scale = scale;
        subject.blendWeight = blendWeight;
        return true;
    }

    /** Whether anything is queued: the skinning before it then needs a barrier between. */
    public boolean hasWork() {
        return subjectCount > 0;
    }

    /**
     * Blends every queued cloth into the pool: after the skinning dispatches and {@link
     * ComputeProgram#barrierBetweenStages()}, before the frame's one barrier before drawing.
     */
    public void run(DeformPool pool) {
        RenderSystem.assertOnRenderThread();
        if (subjectCount == 0 || !isAvailable() || pool.buffer() == null) {
            return;
        }
        uploadParticles();
        ComputeProgram compute = program;
        compute.use();
        bind(BINDING_PARTICLES, particles.id);
        bind(BINDING_POOL, pool.bufferId());
        for (int i = 0; i < subjectCount; i++) {
            Subject subject = subjects.get(i);
            bind(BINDING_MAPPING, subject.mapping.buffer.id);
            compute.setInt("VertexCount", subject.mapping.vertices);
            compute.setInt("Influences", subject.mapping.influences);
            compute.setInt("ParticleBase", subject.particleBase);
            compute.setInt("OutputBase", subject.outputBase);
            compute.setFloat("Scale", subject.scale);
            compute.setFloat("BlendWeight", subject.blendWeight);
            compute.dispatch(subject.mapping.vertices);
        }
        compute.release();
    }

    /**
     * Ends the frame: a build no cloth drew for a while gives its buffer back, and the particles' buffers shrink to
     * what frames have needed lately, going once no cloth is drawn ({@link ScratchCapacity}).
     */
    public void endFrame() {
        if (particleRoom.endFrame()) {
            if (particles != null) {
                particles.close();
                particles = null;
            }
            particleCapacity = 0;
            staging = BufferUtils.createFloatBuffer(0);
        }
        frame++;
        Iterator<Map.Entry<ClothBuild, Mapping>> it = mappings.entrySet().iterator();
        while (it.hasNext()) {
            Mapping mapping = it.next().getValue();
            if (frame - mapping.usedInFrame > KEEP_FRAMES) {
                mapping.buffer.close();
                it.remove();
            }
        }
    }

    /** The mapping slots as the kernel reads them: what a test's oracle reads too. */
    public static int[] packMapping(ClothRenderMapping mapping) {
        int slots = mapping.vertexCount() * mapping.influences();
        int[] packed = new int[slots * SLOT_INTS];
        int[] triangles = mapping.triangles();
        float[] position = mapping.positionBary();
        float[] normal = mapping.normalBary();
        float[] weights = mapping.weights();
        float[] skinned = mapping.skinned();
        for (int s = 0; s < slots; s++) {
            int at = s * SLOT_INTS;
            packed[at] = triangles[3 * s];
            packed[at + 1] = triangles[3 * s + 1];
            packed[at + 2] = triangles[3 * s + 2];
            for (int c = 0; c < 4; c++) {
                packed[at + 4 + c] = Float.floatToRawIntBits(position[4 * s + c]);
                packed[at + 8 + c] = Float.floatToRawIntBits(normal[4 * s + c]);
            }
            packed[at + 12] = Float.floatToRawIntBits(weights[s]);
            packed[at + 13] = Float.floatToRawIntBits(skinned[s]);
        }
        return packed;
    }

    private Mapping upload(ClothRenderMapping mapping) {
        int[] packed = packMapping(mapping);
        ShaderSSBO buffer = new ShaderSSBO();
        buffer.createBufferData((long) Math.max(packed.length, SLOT_INTS) * Integer.BYTES, GL15.GL_STATIC_DRAW);
        if (packed.length > 0) {
            buffer.bufferSubData(0L, packed);
        }
        return new Mapping(buffer, mapping.vertexCount(), mapping.influences());
    }

    private void ensureStaging(int floats) {
        if (!particleRoom.request(floats) && staging.capacity() >= floats) {
            return;
        }
        FloatBuffer grown = BufferUtils.createFloatBuffer(particleRoom.capacity());
        for (int i = 0; i < particleFloats; i++) {
            grown.put(i, staging.get(i));
        }
        staging = grown;
    }

    private void uploadParticles() {
        if (particles == null || particleCapacity != particleRoom.capacity()) {
            if (particles != null) {
                particles.close();
            }
            particles = new ShaderSSBO();
            particleCapacity = particleRoom.capacity();
            particles.createBufferData((long) particleCapacity * Float.BYTES, GL15.GL_STREAM_DRAW);
        }
        staging.position(0).limit(particleFloats);
        particles.bufferSubData(0L, staging);
        staging.clear();
    }

    private static void bind(int index, int buffer) {
        GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, buffer);
    }

    @Override
    public void close() {
        if (program != null) {
            program.close();
            program = null;
        }
        if (particles != null) {
            particles.close();
            particles = null;
        }
        for (Mapping mapping : mappings.values()) {
            mapping.buffer.close();
        }
        mappings.clear();
        attempted = false;
        particleCapacity = 0;
        particleFloats = 0;
        particleRoom.reset();
        staging = BufferUtils.createFloatBuffer(0);
        subjectCount = 0;
    }
}

package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.ints.IntComparator;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Collects every draw of a frame and issues one call per (mesh section, material) group
 * (design doc 08 §4).
 *
 * <p>Rigid and deformed geometry are grouped the same way: a crowd of props and a crowd of characters differ only in
 * whether a bone palette rides along in the per-instance data and which program reads it.
 *
 * <p>The non-instanced path got the per-entity cost down to ~3µs, all of it per-draw overhead rather than geometry:
 * binding a shader, re-uploading its whole uniform set and issuing a draw, N times over. Instancing removes the N, in
 * exchange for per-entity data no longer being uniforms; hence the buffer texture, the one place per-instance data can
 * live and still be reachable from a vertex shader on Minecraft's GL baseline.
 *
 * <p>Instancing only merges copies of one mesh, as Unreal's dynamic instancing does. A level built of many different
 * meshes is still a draw per section, and what keeps that affordable is what each draw costs (doc 79): the whole
 * frame's instance data goes up in one buffer, and the draws are ordered so that a program and a material are set up
 * once for every draw that follows with the same, the way Unreal sorts its mesh draw commands and skips the state a
 * command shares with the one before it.
 *
 * <p>The level flushes at {@code AFTER_ENTITIES} and its late passes after that ({@code LatePass}); an editor's viewport
 * flushes what it queued when it has drawn its prefab ({@code PrefabSceneAdapter.drawContent}).
 */
public final class InstanceBatcher {

    /** Texels of per-instance data before the palette: 3 model rows + tint + light/overlay. */
    private static final int HEADER_TEXELS = 5;

    private static final int FLOATS_PER_TEXEL = 4;
    /**
     * Texture unit for the instance buffer: the last of the sixteen GL guarantees. A program binds its samplers to
     * units 0, 1, 2… in the order its description lists them, and a shader with two texture parameters already reaches
     * unit 3 (doc 48 §5.3).
     */
    private static final int INSTANCE_TEXTURE_UNIT = 15;
    /** Storage buffer binding for the deformation pool, matching es_deformed_instanced.vsh. */
    private static final int POOL_BINDING = 4;

    /**
     * What can go out in one call: one section of one mesh's buffers, under one material's state.
     *
     * <p>The mesh is part of the key, not just the section, because a morphed renderer draws a private copy of the same
     * section (same geometry by value, different buffers), and merging the two would draw the crowd with one entity's
     * face.
     *
     * <p>The whole material is in the key, not only its texture: its shader, every texture as resolved, every
     * parameter but the tint, its state and its place among the section's passes ({@link DrawMaterial#batchKey()}).
     * They are set once per call, so batching two instances that disagree about any of them would silently give the
     * whole group the first one's answer.
     *
     * <p>The stride too: one section skinned by two skeletons of different sizes (two prefabs binding the same mesh to
     * different rigs) is two groups, where one would read every instance after the first at the wrong offset.
     *
     * <p>One key per value ({@link #KEYS}), which holds its group: kept on the pass it was made for
     * ({@link DrawMaterial#groupKey}), a pass kept between frames ({@code MaterialPassCache}) finds its group without
     * making, hashing or looking up a key. Per section per frame, the lookup was a tenth of a level's render thread
     * (doc 79 §6.12).
     */
    static final class GroupKey {
        // not final: a key let go stops naming them ({@link #forget}), as a pass keeping it may outlive both
        private MeshRenderData mesh;
        private final int section;
        private Object material;
        private final MeshRenderData.Binding binding;
        private final int paletteTexels;
        /** Whether its instances mirror, which turns the front winding round for the group ({@link Winding}). */
        private final boolean mirrored;

        private final int hash;
        /** What a flush sorts it by ({@link DrawOrder}), worked out once: a material's hash reads all of it. */
        private final int materialHash, meshId;

        /** Whether {@link #KEYS} holds this one for its value; false once let go, and a pass keeping it asks again. */
        private boolean held;

        /**
         * Its instances' storage, kept with the key: a group's size is its key's, so storage handed out by the order
         * the groups were opened in grew and was cut back whenever that order shifted (a prop culled near the start).
         */
        @Nullable
        private Group group;

        /** The flush its group was last opened in: it holds this flush's instances only when that is the current one. */
        private int openedIn = -1;

        private int usedInFrame;

        private GroupKey(
                MeshRenderData mesh,
                int section,
                Object material,
                MeshRenderData.Binding binding,
                int paletteTexels,
                boolean mirrored) {
            this.mesh = mesh;
            this.section = section;
            this.material = material;
            this.binding = binding;
            this.paletteTexels = paletteTexels;
            this.mirrored = mirrored;
            this.materialHash = material.hashCode();
            this.meshId = mesh.id();
            int h = meshId;
            h = 31 * h + section;
            h = 31 * h + materialHash;
            h = 31 * h + binding.ordinal();
            h = 31 * h + Boolean.hashCode(mirrored);
            this.hash = 31 * h + paletteTexels;
        }

        static GroupKey of(
                MeshRenderData mesh,
                MeshSection section,
                DrawMaterial material,
                MeshRenderData.Binding binding,
                int paletteTexels,
                boolean mirrored) {
            GroupKey kept = material.groupKey;
            if (kept != null
                    && kept.held
                    && kept.mesh == mesh
                    && kept.section == section.index()
                    && kept.binding == binding
                    && kept.paletteTexels == paletteTexels
                    && kept.mirrored == mirrored) {
                return kept;
            }
            GroupKey made = new GroupKey(mesh, section.index(), material.batchKey(), binding, paletteTexels, mirrored);
            GroupKey held = KEYS.putIfAbsent(made, made);
            if (held == null) {
                held = made;
                made.held = true;
            }
            material.groupKey = held;
            return held;
        }

        MeshRenderData mesh() {
            return mesh;
        }

        int section() {
            return section;
        }

        /** The pass's {@link DrawMaterial#batchKey}. */
        Object material() {
            return material;
        }

        MeshRenderData.Binding binding() {
            return binding;
        }

        @Override
        public boolean equals(Object o) {
            return this == o
                    || o instanceof GroupKey other
                            && hash == other.hash
                            && mesh == other.mesh
                            && section == other.section
                            && binding == other.binding
                            && paletteTexels == other.paletteTexels
                            && mirrored == other.mirrored
                            && material.equals(other.material);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /**
     * One group's per-instance data, packed end to end. Growable, and kept with its key between frames, so a steady
     * scene allocates nothing here rather than a {@code float[]} per instance per frame.
     */
    private static final class Group {
        private final GroupKey key;
        private float[] data = new float[0];
        /**
         * How much of {@link #data} its flushes have needed lately. Sized from two rigid instances up: a level of
         * meshes each used once is thousands of groups of one.
         */
        private final ScratchCapacity room = new ScratchCapacity(2 * HEADER_TEXELS * FLOATS_PER_TEXEL);

        private int floats;
        private int paletteTexels = -1;
        /** Its material's custom primitive data texels, each instance's last: the same for the group, by the key. */
        private int customTexels;
        /** The first instance's material: everything but its tint is the whole group's, by the key. */
        private DrawMaterial material;

        // what the flush works out for the frame it draws the group in (resolve)
        private ShaderInstance shader;
        /** {@link #material}, or the plain lit pass it is drawn as when its own shader's program could not be built. */
        private DrawMaterial drawnAs;
        /**
         * Its place in the queue, among the groups and the loose sections, which is its place in the drawing order when
         * the order is not free.
         */
        private int queued;
        /** {@link #orderFree(DrawMaterial)} for its material. */
        private boolean orderFree;

        // what DRAWING_ORDER compares, worked out once a flush rather than once a comparison
        private int order;
        private int program;
        private int materialHash;
        private int meshId;
        /** Where its instances start in the frame's buffer, in texels. */
        private int base;
        /** For one whose order is not free, how far its farthest instance is from the eye, squared ({@link #farFirst}). */
        private float depth;

        private Group(GroupKey key) {
            this.key = key;
        }

        /** {@link #paletteTexels} is only meaningful once something has been written. */
        int instanceCount() {
            return floats == 0 ? 0 : floats / (stride() * FLOATS_PER_TEXEL);
        }

        /** An instance's texels: the header, its palette or pool base, its custom primitive data. */
        int stride() {
            return HEADER_TEXELS + paletteTexels + customTexels;
        }
    }

    /**
     * A section that cannot join a group (sorted, morphed, a World UI panel, instancing switched off) and whose first
     * pass is not {@linkplain #orderFree free to be drawn in any order}. Drawn there and then, it would go out before
     * every group queued around it, and the groups' opaque surfaces behind it after it: hidden where it writes depth,
     * painted over where it does not. So the flush draws it, after its phase's free groups, among the rest by how far it
     * is from the eye, as the groups that blend are (doc 79 §6.3, doc 77 §8.15.2).
     */
    private record Loose(
            MeshRenderData mesh,
            MeshSection section,
            @Nullable DeformPool.Slot slot,
            Matrix4f pose,
            Matrix3f normal,
            List<DrawMaterial> passes,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            @Nullable float[] customData,
            int queued,
            float depth) {

        int order() {
            return passes.get(0).order();
        }
    }

    /**
     * One key for each value met lately, each holding its group. A key not queued in {@link ScratchCapacity#KEEP_FRAMES}
     * frames is let go, its storage and the {@link MeshRenderData} it names with it ({@link #endFrame}): a reload may
     * have closed that, and a key naming closed buffers is never met again.
     */
    private static final Map<GroupKey, GroupKey> KEYS = new HashMap<>();

    /** The keys whose groups this flush has opened, in the order it opened them. */
    private static final List<GroupKey> OPENED = new ArrayList<>();

    /** Counts the flushes: a group holds the current one's instances only when it was opened in it. */
    private static int flushes;

    private static int keysSweptInFrame;

    /** The loose sections queued since the last flush, in their order. */
    private static final List<Loose> LOOSE = new ArrayList<>();
    /** The next place in the queue, shared by groups and loose sections. */
    private static int queuedSoFar;

    private static final PoseStack LOOSE_POSE = new PoseStack();

    /** Floats {@link #uploadBuffer} holds room for. */
    private static final ScratchCapacity UPLOAD_ROOM = new ScratchCapacity(4096);
    /** The pass order of each group the last flush drew, in drawing order ({@link #drawnOrdersLastFlush()}). */
    private static final IntArrayList DRAWN_ORDERS = new IntArrayList();

    /**
     * The groups of a flush and the order they are drawn in: by phase first, every first pass before any second one
     * (doc 48 §5.4) — groups are keyed in the order they were first queued, and a subject's overlay can join a group an
     * earlier subject opened before this subject's own base group was; drawn in that order, the glint lands before the
     * armor under it and is painted over. Within a phase, the groups whose order the depth buffer decides go first,
     * next to the ones sharing their program, then their material, then their mesh, which is what lets each be set up
     * once (doc 79 §4.2). The rest after them, farthest first ({@link #farthestFirst}).
     *
     * <p>Materials are brought together by their hashes, which equal ones share: two that differ and hash alike are
     * drawn next to each other and set up each in turn, as two that differ always are. Meshes by their numbers.
     *
     * <p>Sorted by those numbers laid out in flat arrays, not by comparing the groups: a level of thousands of groups
     * sorted by reading each wherever it lies was a tenth of its render thread (doc 79 §6.12). And not sorted at all
     * when the flush opened the same groups, in the same order, with the same numbers as the one before: a level
     * standing still, or one the eye moves through, as only the few that blend are put in order again.
     */
    private static final class DrawOrder implements IntComparator {
        /** In {@link #first}, a group whose order is not free, in place of its program. */
        private static final long KEEPS_PLACE = 1L << 32;

        private Group[] groups = new Group[0];
        /** The phase, whether the group keeps its place among the queued, and its program. */
        private long[] first = new long[0];
        /** Its material's hash and its mesh's number. */
        private long[] second = new long[0];

        private int[] queued = new int[0];
        /** How far from the eye, for a group whose order is not free. */
        private float[] depth = new float[0];
        /** Indices into the above in drawing order. */
        private int[] sorted = new int[0];

        private final IntComparator farthestFirst = (a, b) -> {
            int c = Float.compare(depth[b], depth[a]);
            return c != 0 ? c : Integer.compare(queued[a], queued[b]);
        };

        private int count;
        /** What all of them hold together. */
        private long floats;

        private void add(Group group) {
            if (count == groups.length) {
                int size = Math.max(64, count * 2);
                groups = Arrays.copyOf(groups, size);
                first = Arrays.copyOf(first, size);
                second = Arrays.copyOf(second, size);
                queued = Arrays.copyOf(queued, size);
                depth = Arrays.copyOf(depth, size);
                sorted = Arrays.copyOf(sorted, size);
            }
            groups[count] = group;
            first[count] = (long) group.order << 33 | (group.orderFree ? group.program & 0xFFFFFFFFL : KEEPS_PLACE);
            second[count] = group.orderFree ? (long) group.materialHash << 32 | group.meshId & 0xFFFFFFFFL : 0L;
            queued[count] = group.queued;
            depth[count] = group.depth;
            floats += group.floats;
            count++;
        }

        /** Puts {@link #sorted} in drawing order, as {@code before} had it when it holds the same. */
        private void order(DrawOrder before) {
            if (sameAs(before)) {
                System.arraycopy(before.sorted, 0, sorted, 0, count);
            } else {
                for (int i = 0; i < count; i++) {
                    sorted[i] = i;
                }
                IntArrays.quickSort(sorted, 0, count, this);
            }
            farthestFirst();
        }

        /**
         * Puts each phase's groups whose order is not free farthest first, by their farthest instance, as Unreal and
         * Unity order what blends. A group is one call and is not split around the others, so there the order is only
         * near right (doc 77 §8.15.2). A pass tested EQUAL lands on what an earlier phase drew, so its place among
         * them does not matter. They lie together: they compare alike but for their place in the queue.
         */
        private void farthestFirst() {
            int k = 0;
            while (k < count) {
                long phase = first[sorted[k]];
                int end = k + 1;
                if ((phase & KEEPS_PLACE) != 0) {
                    while (end < count && first[sorted[end]] == phase) {
                        end++;
                    }
                    if (end - k > 1) {
                        IntArrays.quickSort(sorted, k, end, farthestFirst);
                    }
                }
                k = end;
            }
        }

        private boolean sameAs(DrawOrder other) {
            if (count != other.count) {
                return false;
            }
            for (int i = 0; i < count; i++) {
                if (groups[i] != other.groups[i]
                        || first[i] != other.first[i]
                        || second[i] != other.second[i]
                        || queued[i] != other.queued[i]) {
                    return false;
                }
            }
            return true;
        }

        private Group drawn(int k) {
            return groups[sorted[k]];
        }

        @Override
        public int compare(int a, int b) {
            int c = Long.compare(first[a], first[b]);
            if (c == 0) {
                c = Long.compare(second[a], second[b]);
            }
            // every group's place in the queue is its own, so no two compare equal and the sort need not be stable
            return c != 0 ? c : Integer.compare(queued[a], queued[b]);
        }

        private void clear() {
            Arrays.fill(groups, 0, count, null);
            count = 0;
            floats = 0;
        }
    }

    /** This flush's groups, and the last flush's, kept to be compared with. */
    private static DrawOrder drawing = new DrawOrder(), drawnBefore = new DrawOrder();

    /** The loose sections in the order {@link DrawOrder} draws the groups whose order is not free: phase, farthest first. */
    private static final Comparator<Loose> LOOSE_ORDER = (x, y) -> {
        int c = Integer.compare(x.order(), y.order());
        if (c == 0) {
            c = Float.compare(y.depth(), x.depth());
        }
        return c != 0 ? c : Integer.compare(x.queued(), y.queued());
    };

    // what farFirst puts a group's instances in order with, sized as the upload buffer is
    private static final ScratchCapacity SORT_ROOM = new ScratchCapacity(64);
    private static float[] instanceDepths = new float[0];
    private static int[] instanceOrder = new int[0];
    private static float[] heldInstance = new float[0];

    private static final IntComparator FARTHEST_INSTANCE_FIRST = (a, b) -> {
        int c = Float.compare(instanceDepths[b], instanceDepths[a]);
        return c != 0 ? c : Integer.compare(a, b);
    };

    private static FloatBuffer uploadBuffer;
    private static int instanceBuffer = -1;
    private static int instanceTexture = -1;
    /** {@code GL_MAX_TEXTURE_BUFFER_SIZE}, asked once; 0 until then. */
    private static int maxTexels;

    private static int strideLocation = -1;
    /** The stride the program in use was last given; -1 once an apply() has put it back at its default. */
    private static int strideSet = -1;

    private static int baseLocation = -1;
    private static int samplerLocation = -1;
    private static int boundProgram = -1;

    private InstanceBatcher() {}

    /** True when instanced drawing is usable; callers fall back to the per-draw path otherwise. */
    public static boolean isAvailable() {
        return ESShaders.instanced() != null && ESShaders.meshInstanced() != null;
    }

    /**
     * Queues one instance. Nothing is drawn until {@link #flush()}.
     *
     * @param modelMatrix the model transform for this instance, camera-relative
     * @param palette     the bone matrices, or null for rigid geometry: a static prop, or a section of a rigged model
     *                    that carries no weights
     * @param customData  the drawn object's custom primitive data, as many floats as it has (0 past them), or null for
     *                    none; copied, and only as much as the material's program reads
     */
    public static void enqueue(
            MeshRenderData mesh,
            MeshSection section,
            DrawMaterial material,
            Matrix4f modelMatrix,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            int packedLight,
            int packedOverlay,
            @Nullable float[] customData) {
        // A subject already deformed into the pool carries no palette here: the palette did its work
        // in the compute pass. For a twenty-five bone rig that is six texels an instance rather than
        // eighty, uploaded every frame; the deformation path's second saving after not skinning the
        // same vertex once per pass.
        MeshRenderData.Binding binding = slot != null
                ? MeshRenderData.Binding.DEFORMED
                : palette != null ? MeshRenderData.Binding.SKINNED : MeshRenderData.Binding.RIGID;
        int paletteTexels = binding == MeshRenderData.Binding.SKINNED
                ? palette.size() * 3
                : binding == MeshRenderData.Binding.DEFORMED ? 1 : 0;
        GroupKey key = GroupKey.of(mesh, section, material, binding, paletteTexels, Winding.mirrored(modelMatrix));
        Group group = key.openedIn == flushes ? key.group : open(key, material, paletteTexels);
        float r = material.r();
        float g = material.g();
        float b = material.b();
        float a = material.a();
        // straight into the group's own storage, grown to a power of two; no per-instance array
        int needed = group.floats + group.stride() * FLOATS_PER_TEXEL;
        if (group.room.request(needed) || group.data.length < needed) {
            group.data = Arrays.copyOf(group.data, group.room.capacity());
        }
        float[] data = group.data;
        int at = group.floats;
        // model matrix as three affine rows; JOML's mNM is column N, row M
        at = putRow(data, at, modelMatrix.m00(), modelMatrix.m10(), modelMatrix.m20(), modelMatrix.m30());
        at = putRow(data, at, modelMatrix.m01(), modelMatrix.m11(), modelMatrix.m21(), modelMatrix.m31());
        at = putRow(data, at, modelMatrix.m02(), modelMatrix.m12(), modelMatrix.m22(), modelMatrix.m32());
        at = putRow(data, at, r, g, b, a);
        at = putRow(
                data,
                at,
                packedLight & 0xFFFF,
                packedLight >> 16 & 0xFFFF,
                packedOverlay & 0xFFFF,
                packedOverlay >> 16 & 0xFFFF);
        if (binding == MeshRenderData.Binding.DEFORMED) {
            at = putRow(data, at, slot.offset(), 0f, 0f, 0f);
        } else if (binding == MeshRenderData.Binding.SKINNED) {
            for (int i = 0; i < palette.size(); i++) {
                Matrix4f m = palette.matrix(i);
                at = putRow(data, at, m.m00(), m.m10(), m.m20(), m.m30());
                at = putRow(data, at, m.m01(), m.m11(), m.m21(), m.m31());
                at = putRow(data, at, m.m02(), m.m12(), m.m22(), m.m32());
            }
        }
        // last in the row: what comes before it is laid out as for a program that reads none
        int customFloats = group.customTexels * FLOATS_PER_TEXEL;
        if (customFloats > 0) {
            int given = customData == null ? 0 : Math.min(customData.length, customFloats);
            if (given > 0) {
                System.arraycopy(customData, 0, data, at, given);
            }
            Arrays.fill(data, at + given, at + customFloats, 0f);
            at += customFloats;
        }
        group.floats = at;
    }

    /** Opens the key's group for this flush, with {@code first}'s material: its storage from before, when it has one. */
    private static Group open(GroupKey key, DrawMaterial first, int paletteTexels) {
        Group group = key.group;
        if (group == null) {
            group = new Group(key);
            key.group = group;
        }
        group.floats = 0;
        group.paletteTexels = paletteTexels;
        group.customTexels = first.customDataTexels();
        group.material = first;
        group.queued = queuedSoFar++;
        key.openedIn = flushes;
        key.usedInFrame = ESFrameDriver.drawnFrame();
        OPENED.add(key);
        return group;
    }

    /**
     * Whether a pass may be drawn before or after any other of its phase and the picture is the same: it neither
     * blends nor reads what is under it, and the depth buffer decides which surface wins. Or it is a refraction, whose
     * offsets come out the same in any order.
     */
    public static boolean orderFree(DrawMaterial pass) {
        return pass.purpose() == ShaderPrograms.Purpose.REFRACTION
                || !pass.blends() && pass.depthWrite() && pass.depthTest() == ShaderDescription.DepthTest.LEQUAL;
    }

    /**
     * Queues a section that cannot join a group to be drawn by the next flush ({@link Loose}), its passes one after
     * the other as a draw of its own would. For a pass that is not {@link #orderFree}, where the caller would otherwise
     * draw it at once and a flush will follow under the same matrices. Not with a bone palette: the one a mesh's
     * subjects share is refilled for the next subject before the flush.
     *
     * @param customData the drawn object's custom primitive data, or null for none; copied
     */
    public static void defer(
            MeshRenderData mesh,
            MeshSection section,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            List<DrawMaterial> passes,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            @Nullable float[] customData) {
        LOOSE.add(new Loose(
                mesh,
                section,
                slot,
                new Matrix4f(pose.pose()),
                new Matrix3f(pose.normal()),
                List.copyOf(passes),
                packedLight,
                packedOverlay,
                sortedIndices,
                customData == null ? null : customData.clone(),
                queuedSoFar++,
                fromEye(
                        RenderSystem.getModelViewMatrix(),
                        orthographic(),
                        pose.pose().m30(),
                        pose.pose().m31(),
                        pose.pose().m32())));
    }

    /**
     * How far a point is from the eye, to put what blends in order by: the distance squared, or along the view under
     * an orthographic projection (the editor's axis views), which looks from everywhere at once, as Unity sorts.
     * {@code view} is the model-view the draws are queued and flushed under: in the level only the camera's turn (its
     * model matrices are camera-relative), in an editor viewport its whole camera. To the object's origin, not its
     * bounds' centre as Unreal measures: the draw data carries no bounds.
     */
    static float fromEye(Matrix4fc view, boolean orthographic, float x, float y, float z) {
        float ez = view.m02() * x + view.m12() * y + view.m22() * z + view.m32();
        if (orthographic) {
            return -ez;
        }
        float ex = view.m00() * x + view.m10() * y + view.m20() * z + view.m30();
        float ey = view.m01() * x + view.m11() * y + view.m21() * z + view.m31();
        return ex * ex + ey * ey + ez * ez;
    }

    static boolean orthographic() {
        return RenderSystem.getProjectionMatrix().m23() == 0f;
    }

    /**
     * Puts a group's instances farthest first, as one call draws them in the order they lie in its block, and returns
     * how far the farthest is.
     */
    private static float farFirst(Group group, Matrix4fc view, boolean orthographic) {
        int perInstance = group.stride() * FLOATS_PER_TEXEL;
        int count = group.instanceCount();
        if (SORT_ROOM.request(count) || instanceDepths.length < count) {
            instanceDepths = new float[SORT_ROOM.capacity()];
            instanceOrder = new int[SORT_ROOM.capacity()];
        }
        float[] data = group.data;
        float farthest = Float.NEGATIVE_INFINITY; // along an orthographic view it can be behind the eye
        boolean inOrder = true;
        for (int i = 0; i < count; i++) {
            // the translation is the last of each of the three model rows
            int at = i * perInstance;
            float depth = fromEye(view, orthographic, data[at + 3], data[at + 7], data[at + 11]);
            instanceDepths[i] = depth;
            instanceOrder[i] = i;
            inOrder &= i == 0 || depth <= instanceDepths[i - 1];
            farthest = Math.max(farthest, depth);
        }
        if (!inOrder) {
            IntArrays.quickSort(instanceOrder, 0, count, FARTHEST_INSTANCE_FIRST);
            moveInto(instanceOrder, count, data, perInstance);
        }
        return farthest;
    }

    /**
     * Rearranges {@code count} records of {@code size} floats in place so that the record at {@code k} is the one that
     * was at {@code order[k]}, a cycle at a time: one record held aside rather than a copy of the whole block. Leaves
     * {@code order} spent.
     */
    static void moveInto(int[] order, int count, float[] data, int size) {
        if (heldInstance.length < size) {
            heldInstance = new float[size];
        }
        for (int start = 0; start < count; start++) {
            if (order[start] < 0 || order[start] == start) {
                continue;
            }
            System.arraycopy(data, start * size, heldInstance, 0, size);
            int to = start;
            while (true) {
                int from = order[to];
                order[to] = -1;
                if (from == start) {
                    System.arraycopy(heldInstance, 0, data, to * size, size);
                    break;
                }
                System.arraycopy(data, from * size, data, to * size, size);
                to = from;
            }
        }
    }

    private static int putRow(float[] out, int at, float x, float y, float z, float w) {
        out[at] = x;
        out[at + 1] = y;
        out[at + 2] = z;
        out[at + 3] = w;
        return at + 4;
    }

    /** Draws everything queued this frame and clears the queue. */
    public static void flush() {
        if (OPENED.isEmpty() && LOOSE.isEmpty()) {
            releaseIdle();
            return;
        }
        if (!isAvailable()) {
            releaseGroups();
            return;
        }
        // timed as submit, as the per-draw path's draws are
        StudioProfiler.beginSubmit();
        DRAWN_ORDERS.clear();
        resolve();
        drawing.order(drawnBefore);
        if (summing) {
            lastSum = sum();
        }
        LOOSE.sort(LOOSE_ORDER);
        // before any program's samplers are bound: making the buffer texture binds texture 0 on the active unit
        ensureBuffers();
        boolean uploaded = uploadAll();

        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
        ShaderInstance program = null;
        DrawMaterial state = null;
        Object stateKey = null;
        int loose = 0;
        // a group's vertex array stays bound for the next group's draw, and is let go before anything else is set up
        MeshRenderData.beginBatch();
        for (int k = 0; k < drawing.count; k++) {
            Group group = drawing.drawn(k);
            boolean looseFirst = loose < LOOSE.size() && before(LOOSE.get(loose), group);
            boolean sameState = !looseFirst
                    && group.shader == program
                    && group.key.material().equals(stateKey);
            if (!sameState) {
                MeshRenderData.endBatch();
            }
            if (looseFirst) {
                if (program != null) {
                    program.clear();
                    state.clearState();
                    program = null;
                }
                while (loose < LOOSE.size() && before(LOOSE.get(loose), group)) {
                    drawLoose(LOOSE.get(loose++), minecraft);
                }
            }
            if (group.shader != program) {
                if (program != null) {
                    program.clear();
                    state.clearState();
                }
                program = group.shader;
                state = group.drawnAs;
                stateKey = group.key.material();
                useProgram(program, state, minecraft);
            } else if (!sameState) {
                state.clearState();
                state = group.drawnAs;
                stateKey = group.key.material();
                useMaterial(program, state);
            }
            if (!uploaded) {
                // too much for one buffer texture: each group uploads its own
                upload(group.data, group.floats);
                group.base = 0;
            }
            drawGroup(group);
            DRAWN_ORDERS.add(group.material.order());
        }
        MeshRenderData.endBatch();
        if (program != null) {
            program.clear();
            state.clearState();
        }
        while (loose < LOOSE.size()) {
            drawLoose(LOOSE.get(loose++), minecraft);
        }

        releaseGroups();
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.enableCull();
        RenderSystem.enableBlend();
        RenderSystem.activeTexture(GL15.GL_TEXTURE0);
        StudioProfiler.endSubmit();
    }

    /**
     * The groups to draw this flush, each with its program and what decides its place: the program it is drawn with
     * (the pass's own, or {@code es:lit}'s when that could not be built, as the per-draw path falls back), whether its
     * order is free, and the numbers its place is decided by, into {@link #drawing}. Unsorted.
     */
    private static void resolve() {
        drawing.clear();
        Matrix4fc view = RenderSystem.getModelViewMatrix();
        boolean orthographic = orthographic();
        for (int i = 0; i < OPENED.size(); i++) {
            GroupKey key = OPENED.get(i);
            Group group = key.group;
            ShaderPrograms.Variant variant = ShaderPrograms.Variant.of(key.binding(), true);
            DrawMaterial material = group.material;
            ShaderInstance shader = ShaderPrograms.get(material.shader(), material.purpose(), variant);
            if (shader == null && material.purpose() != ShaderPrograms.Purpose.REFRACTION) {
                material = material.asLit(MaterialDrawContext.NONE);
                shader = ShaderPrograms.get(material.shader(), variant);
            }
            if (shader == null || group.floats == 0) {
                continue;
            }
            group.shader = shader;
            group.drawnAs = material;
            group.orderFree = orderFree(material);
            group.order = group.material.order();
            group.program = shader.getId();
            group.materialHash = key.materialHash;
            group.meshId = key.meshId;
            group.depth = group.orderFree ? 0f : farFirst(group, view, orthographic);
            drawing.add(group);
        }
    }

    /**
     * Whether a loose section goes out before a group: in an earlier phase, or among the unfree farther from the eye, or
     * as far and queued before it.
     */
    private static boolean before(Loose loose, Group group) {
        int order = group.material.order();
        if (loose.order() != order) {
            return loose.order() < order;
        }
        if (group.orderFree) {
            return false;
        }
        int c = Float.compare(loose.depth(), group.depth);
        return c != 0 ? c > 0 : loose.queued() < group.queued;
    }

    /**
     * A loose section, its passes as the draw it would have been: the rest only over a first pass that was drawn. That
     * draw turns the light map and overlay off behind it, and the groups after it need them on.
     */
    private static void drawLoose(Loose loose, Minecraft minecraft) {
        PoseStack.Pose pose = LOOSE_POSE.last();
        pose.pose().set(loose.pose());
        pose.normal().set(loose.normal());
        List<DrawMaterial> passes = loose.passes();
        boolean drawn = MeshDrawCall.draw(
                loose.mesh(),
                loose.section(),
                null,
                loose.slot(),
                pose,
                passes.get(0),
                loose.packedLight(),
                loose.packedOverlay(),
                loose.sortedIndices(),
                loose.customData());
        for (int p = 1; drawn && p < passes.size(); p++) {
            if (MeshDrawCall.draw(
                    loose.mesh(),
                    loose.section(),
                    null,
                    loose.slot(),
                    pose,
                    passes.get(p),
                    loose.packedLight(),
                    loose.packedOverlay(),
                    loose.sortedIndices(),
                    loose.customData())) {
                RenderPaths.countDrawCall();
            }
        }
        if (drawn) {
            StudioProfiler.countDraw();
            RenderPaths.countDrawCall();
        }
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
    }

    /**
     * The whole flush's instance data in one buffer, each group's block after the one before in drawing order, and
     * where each starts. False, with nothing uploaded, when it is more than a buffer texture can address: then each
     * group goes up alone before its draw.
     */
    private static boolean uploadAll() {
        long floats = drawing.floats;
        if (floats == 0) {
            return true;
        }
        if (floats / FLOATS_PER_TEXEL > maxTexels()) {
            return false;
        }
        ensureUploadBuffer((int) floats);
        int texel = 0;
        for (int k = 0; k < drawing.count; k++) {
            Group group = drawing.drawn(k);
            group.base = texel;
            uploadBuffer.put(group.data, 0, group.floats);
            texel += group.floats / FLOATS_PER_TEXEL;
        }
        uploadBuffer.flip();
        upload(uploadBuffer);
        return true;
    }

    private static void upload(float[] data, int floats) {
        ensureUploadBuffer(floats);
        uploadBuffer.put(data, 0, floats);
        uploadBuffer.flip();
        upload(uploadBuffer);
    }

    private static void ensureUploadBuffer(int floats) {
        if (UPLOAD_ROOM.request(floats) || uploadBuffer == null) {
            if (uploadBuffer != null) {
                MemoryUtil.memFree(uploadBuffer);
            }
            uploadBuffer = MemoryUtil.memAllocFloat(UPLOAD_ROOM.capacity());
        }
        uploadBuffer.clear();
    }

    private static void upload(FloatBuffer data) {
        ensureBuffers();
        GlStateManager._glBindBuffer(GL31.GL_TEXTURE_BUFFER, instanceBuffer);
        // orphan then refill: the driver hands back fresh storage instead of stalling on the
        // previous frame's draw still reading the old contents
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, (long) data.remaining() * Float.BYTES, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, 0, data);
        RenderSystem.activeTexture(GL15.GL_TEXTURE0 + INSTANCE_TEXTURE_UNIT);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, instanceTexture);
        GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, instanceBuffer);
        RenderSystem.activeTexture(GL15.GL_TEXTURE0);
    }

    private static int maxTexels() {
        if (maxTexels == 0) {
            maxTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        }
        return maxTexels;
    }

    private static boolean summing;
    private static long lastSum;

    /**
     * For a scenario: from now on, sum up what each flush draws ({@link #lastFlushSum}). Off by default; a sum reads
     * every float queued.
     */
    public static void sumFlushes(boolean on) {
        summing = on;
        lastSum = 0;
    }

    /**
     * What the last flush that drew anything drew, summed up while {@link #sumFlushes} is on (0 before): its groups in
     * the order drawn, each by its key and every float of its instances in the order queued, then the sections it drew
     * on their own. Equal for two flushes that queued the same instances of the same groups in the same order.
     */
    public static long lastFlushSum() {
        return lastSum;
    }

    private static long sum() {
        long sum = 1;
        for (int k = 0; k < drawing.count; k++) {
            Group group = drawing.drawn(k);
            // interned, so one key for as long as its group is used
            sum = sum * 31 + System.identityHashCode(group.key);
            sum = sum * 31 + group.floats;
            float[] data = group.data;
            for (int i = 0; i < group.floats; i++) {
                sum = sum * 31 + Float.floatToRawIntBits(data[i]);
            }
        }
        for (int i = 0; i < LOOSE.size(); i++) {
            Loose loose = LOOSE.get(i);
            sum = sum * 31 + System.identityHashCode(loose.mesh());
            sum = sum * 31 + loose.passes().size();
            sum = sum * 31 + loose.pose().hashCode();
            sum = sum * 31 + loose.packedLight();
        }
        return sum;
    }

    /**
     * The pass order of each group the last flush that drew anything drew, in the order it drew them: how a scenario
     * sees that the batch drew at all, and that a frame's passes went out in phases.
     */
    public static int[] drawnOrdersLastFlush() {
        return DRAWN_ORDERS.toIntArray();
    }

    /**
     * Forgets this flush's grouping, each group's storage cut back to what its flushes have needed lately
     * ({@link ScratchCapacity}), and lets go of the keys not queued lately ({@link #KEYS}). Here rather than at the end
     * of the level's frame: an editor with no level open flushes too, and its keys would pile up.
     */
    private static void releaseGroups() {
        // what the groups were drawn with goes with the flush: a reload may close a program, and a material holds its
        // textures
        for (int i = 0; i < OPENED.size(); i++) {
            Group group = OPENED.get(i).group;
            group.shader = null;
            group.material = null;
            group.drawnAs = null;
            if (group.room.endFrame()) {
                group.data = new float[0];
            }
        }
        OPENED.clear();
        // what was drawn is kept to be compared with the next flush's
        DrawOrder drawn = drawing;
        drawing = drawnBefore;
        drawnBefore = drawn;
        drawing.clear();
        LOOSE.clear();
        flushes++;
        queuedSoFar = 0;
        sweepKeys();
    }

    /**
     * A flush with nothing queued still lets go of what the last one that drew kept to compare with, and of the keys no
     * flush queues any more: both hold the buffers of meshes that may be gone, which a level whose instanced draws all
     * stopped (its last body unloaded) would otherwise hold for good.
     */
    private static void releaseIdle() {
        drawnBefore.clear();
        sweepKeys();
    }

    /** Every so often, lets go of the keys not queued lately, and their groups' storage. */
    private static void sweepKeys() {
        int now = ESFrameDriver.drawnFrame();
        if (now - keysSweptInFrame >= ScratchCapacity.KEEP_FRAMES) {
            keysSweptInFrame = now;
            KEYS.values().removeIf(key -> {
                boolean idle = now - key.usedInFrame > ScratchCapacity.KEEP_FRAMES;
                if (idle) {
                    forget(key);
                }
                return idle;
            });
        }
    }

    /**
     * A key let go: the passes that keep it make or find another when next drawn, and its storage goes, and so does
     * what it names. A pass outlives its key wherever it is held: a scratch list of the last section drawn, a renderer
     * not drawn since. Holding the mesh's buffers there kept a discarded body's from being collected.
     */
    private static void forget(GroupKey key) {
        key.held = false;
        key.group = null;
        key.openedIn = -1;
        key.mesh = null;
        key.material = null;
    }

    /**
     * Ends the frame: the upload buffer shrinks to what the flushes have needed lately ({@link ScratchCapacity}), and
     * goes once nothing is batched. After the level's flush.
     */
    public static void endFrame() {
        if (UPLOAD_ROOM.endFrame()) {
            freeUploadBuffer();
            if (UPLOAD_ROOM.capacity() == 0) {
                freeInstanceBuffer();
            }
        }
        if (SORT_ROOM.endFrame()) {
            freeSortScratch();
        }
    }

    private static void freeSortScratch() {
        instanceDepths = new float[0];
        instanceOrder = new int[0];
        heldInstance = new float[0];
    }

    private static void freeUploadBuffer() {
        if (uploadBuffer != null) {
            MemoryUtil.memFree(uploadBuffer);
            uploadBuffer = null;
        }
    }

    /** The GL side, sized to each upload, so let go only once nothing is uploaded any more. */
    private static void freeInstanceBuffer() {
        if (instanceBuffer >= 0) {
            GlStateManager._glDeleteBuffers(instanceBuffer);
            instanceBuffer = -1;
        }
        if (instanceTexture >= 0) {
            GlStateManager._deleteTexture(instanceTexture);
            instanceTexture = -1;
        }
    }

    /** Frees everything this class holds, through {@code ESRenderCaches} (logging out, re-import). */
    public static void releaseAll() {
        RenderSystem.assertOnRenderThread();
        releaseGroups();
        drawnBefore.clear();
        KEYS.values().forEach(InstanceBatcher::forget);
        KEYS.clear();
        UPLOAD_ROOM.reset();
        freeUploadBuffer();
        freeInstanceBuffer();
        SORT_ROOM.reset();
        freeSortScratch();
        invalidateProgramCache();
    }

    /**
     * Sets a program up for the groups after it that use it: the state and values of the first one's material, and
     * the uniforms vanilla fills, once rather than once a group — those are the frame's, not the group's.
     */
    private static void useProgram(ShaderInstance shader, DrawMaterial material, Minecraft minecraft) {
        material.applyState();
        RenderSystem.setShader(() -> shader);
        shader.setDefaultUniforms(
                VertexFormat.Mode.TRIANGLES,
                RenderSystem.getModelViewMatrix(),
                RenderSystem.getProjectionMatrix(),
                minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        material.upload(shader);
        LatePass.beforeApply(shader);
        shader.apply();
        strideSet = -1;
        LatePass.afterApply(material);
        bindInstanceData(shader);
        // for an instance lit where its vertices are, which any group may hold (doc 82); nothing when none asked
        LevelLightVolume.bind(shader.getId());
    }

    /** Another material on the program already in use: its state, textures and values. */
    private static void useMaterial(ShaderInstance shader, DrawMaterial material) {
        material.applyState();
        material.upload(shader);
        shader.apply();
        strideSet = -1;
        LatePass.afterApply(material);
    }

    private static void drawGroup(Group group) {
        GroupKey key = group.key;
        MeshRenderData mesh = key.mesh();
        // the stride when it changes, and after every apply(), which uploads every uniform the program declares and so
        // puts these two back at their declared defaults
        int stride = group.stride();
        if (strideLocation >= 0 && stride != strideSet) {
            GL20.glUniform1i(strideLocation, stride);
            strideSet = stride;
        }
        if (baseLocation >= 0) {
            GL20.glUniform1i(baseLocation, group.base);
        }
        boolean fromPool = key.binding() == MeshRenderData.Binding.DEFORMED;
        int borrowed = 0;
        if (fromPool) {
            // the pool, bound as a storage buffer for the draw: the same buffer the compute pass
            // wrote through, with no copy in between
            borrowed = StorageBindings.at(POOL_BINDING);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, DeformScheduler.poolBufferId());
        }
        Winding.begin(key.mirrored);
        if (BackThenFront.splits(group.drawnAs, false)) {
            BackThenFront.back();
            mesh.drawInBatch(mesh.streams().section(key.section()), key.binding(), group.instanceCount());
            BackThenFront.front();
            mesh.drawInBatch(mesh.streams().section(key.section()), key.binding(), group.instanceCount());
            BackThenFront.end();
        } else {
            mesh.drawInBatch(mesh.streams().section(key.section()), key.binding(), group.instanceCount());
        }
        Winding.end(key.mirrored);
        if (fromPool) {
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, borrowed);
        }
        StudioProfiler.countDraw(); // one draw call for the whole group, which is the point
        // and the always-on counter, so a scenario can prove the batching happened by comparing
        // this against the submeshes that queued (RenderPaths.count)
        RenderPaths.countDrawCall();
    }

    private static void ensureBuffers() {
        if (instanceBuffer < 0) {
            instanceBuffer = GlStateManager._glGenBuffers();
            instanceTexture = GlStateManager._genTexture();
            GlStateManager._bindTexture(0);
        }
    }

    /** Forgets the cached uniform locations: GL recycles program names (see {@code ShaderPrograms.close}). */
    public static void invalidateProgramCache() {
        boundProgram = -1;
        strideLocation = -1;
        baseLocation = -1;
        samplerLocation = -1;
    }

    /**
     * Looks up the three uniforms this class owns, and points the program's instance sampler at the frame's buffer.
     * When the program changes, not once a group.
     */
    private static void bindInstanceData(ShaderInstance shader) {
        int program = shader.getId();
        if (program != boundProgram) {
            boundProgram = program;
            strideLocation = GL20.glGetUniformLocation(program, "InstanceStride");
            baseLocation = GL20.glGetUniformLocation(program, "InstanceBase");
            samplerLocation = GL20.glGetUniformLocation(program, "InstanceData");
        }
        if (samplerLocation >= 0) {
            RenderSystem.activeTexture(GL15.GL_TEXTURE0 + INSTANCE_TEXTURE_UNIT);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, instanceTexture);
            GL20.glUniform1i(samplerLocation, INSTANCE_TEXTURE_UNIT);
            RenderSystem.activeTexture(GL15.GL_TEXTURE0);
        }
    }
}

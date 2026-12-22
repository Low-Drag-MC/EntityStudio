package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.lowdraglib2.core.mixins.accessor.CompositeRenderTypeAccessor;
import com.lowdragmc.lowdraglib2.core.mixins.accessor.CompositeStateAccessor;
import com.lowdragmc.lowdraglib2.core.mixins.accessor.EmptyTextureStateShardAccessor;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.objects.Object2ObjectSortedMaps;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The surface of a body somebody else draws — Minecraft, another mod: the faces its renderer hands over, kept as they go
 * by. Whatever its model is made of, those are what is seen.
 */
final class DrawnSurface extends MultiBufferSource.BufferSource implements BodySurface {

    private static final int PER_CORNER = 5;
    /** Ticks what was drawn is good for: the most the game runs between two frames, and then some. */
    static final int DRAWN_TICKS = 12;
    /** Drawn with a body's own faces, from it to somewhere else. */
    private static final Set<ResourceLocation> BEAMS = Set.of(
            EnderDragonRenderer.CRYSTAL_BEAM_LOCATION,
            ResourceLocation.withDefaultNamespace("textures/entity/guardian_beam.png"));

    private final Entity entity;
    private final List<Kept> kept = new ArrayList<>(2);
    private int used;

    private MultiBufferSource into;
    private boolean keeping;
    /** The running sum of the triangles' areas. */
    private float[] upTo = new float[128];

    private int triangles;
    /** How much of the triangles' area can be seen, and what that was found from: not while drawing. */
    private float share;

    private int shareOf = -1;
    private int shareFrom;
    /** From what the corners were measured from, the camera, to the body's own place. */
    private final Vector3f shift = new Vector3f();

    /** The tick it was last asked for, and last drawn in. */
    int wantedAt;

    int drawnAt = BodySurfaces.NEVER;

    private final Vector3f shares = new Vector3f();

    DrawnSurface(Entity entity) {
        super(null, Object2ObjectSortedMaps.emptyMap());
        this.entity = entity;
    }

    // ---- while it is drawn

    /** What to draw it into in place of {@code into}: passes everything on, and keeps the faces. */
    MultiBufferSource begin(MultiBufferSource into) {
        this.into = into;
        keeping = true;
        used = 0;
        triangles = 0;
        return this;
    }

    /** Drawn, its own place being {@code x, y, z} from the camera. */
    void end(double x, double y, double z, int now) {
        keeping = false;
        shift.set((float) -x, (float) -y, (float) -z);
        measure();
        drawnAt = now;
    }

    /** Also after {@link #end}, for what a renderer puts off until the body is drawn (a panel seen through it). */
    @Override
    public VertexConsumer getBuffer(RenderType type) {
        VertexConsumer next = into.getBuffer(type);
        VertexFormat.Mode mode = type.mode();
        // what entities' models are drawn with; not a name tag, a leash, an enchantment's glint
        if (!keeping
                || type.format() != DefaultVertexFormat.NEW_ENTITY
                || (mode != VertexFormat.Mode.QUADS && mode != VertexFormat.Mode.TRIANGLES)) {
            return next;
        }
        ResourceLocation texture = textureOf(type);
        if (texture != null && BEAMS.contains(texture)) {
            return next;
        }
        if (used == kept.size()) {
            kept.add(new Kept());
        }
        Kept one = kept.get(used++);
        one.start(next, texture, mode == VertexFormat.Mode.QUADS ? 4 : 3);
        return one;
    }

    // a renderer handed the game's own source may flush it, or take it for one that can be

    @Override
    public void endLastBatch() {
        if (into instanceof MultiBufferSource.BufferSource source) {
            source.endLastBatch();
        }
    }

    @Override
    public void endBatch() {
        if (into instanceof MultiBufferSource.BufferSource source) {
            source.endBatch();
        }
    }

    @Override
    public void endBatch(RenderType type) {
        if (into instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(type);
        }
    }

    @Nullable
    private static ResourceLocation textureOf(RenderType type) {
        if (!(type instanceof CompositeRenderTypeAccessor composite)) {
            return null;
        }
        var state = ((CompositeStateAccessor) (Object) composite.ldlib2$getState()).ldlib2$getTextureState();
        return ((EmptyTextureStateShardAccessor) state).ldlib2$cutoutTexture().orElse(null);
    }

    /** The faces drawn with one type. */
    private static final class Kept implements VertexConsumer {
        private VertexConsumer next;
        private float[] corners = new float[1024];
        private int size;

        @Nullable
        private ResourceLocation texture;

        private int perFace;
        /** The way its first corner was said to face, to tell which side of a triangle is out. */
        private final Vector3f facing = new Vector3f();

        private int firstTriangle;
        private int outward = 1;

        void start(VertexConsumer next, @Nullable ResourceLocation texture, int perFace) {
            this.next = next;
            this.texture = texture;
            this.perFace = perFace;
            size = 0;
            facing.zero();
        }

        int triangles() {
            int faces = size / (perFace * PER_CORNER);
            return perFace == 4 ? faces * 2 : faces;
        }

        /** Where corner {@code c} of triangle {@code t} is in {@link #corners}. */
        int corner(int t, int c) {
            if (perFace == 3) {
                return (t * 3 + c) * PER_CORNER;
            }
            int inQuad = c == 0 ? 0 : (t & 1) + c;
            return ((t >> 1) * 4 + inQuad) * PER_CORNER;
        }

        private void face(float x, float y, float z) {
            if (size <= PER_CORNER && facing.x == 0f && facing.y == 0f && facing.z == 0f) {
                facing.set(x, y, z);
            }
        }

        /** 1 when its triangles' corners go round their outside, else -1. */
        private int winding(Vector3f scratch) {
            Triangles.across(corners, 0, corner(0, 1), corner(0, 2), scratch);
            return scratch.dot(facing) < 0f ? -1 : 1;
        }

        private void keep(float x, float y, float z, float u, float v) {
            if (size + PER_CORNER > corners.length) {
                corners = Arrays.copyOf(corners, corners.length * 2);
            }
            float[] to = corners;
            int i = size;
            to[i] = x;
            to[i + 1] = y;
            to[i + 2] = z;
            to[i + 3] = u;
            to[i + 4] = v;
            size = i + PER_CORNER;
        }

        @Override
        public void addVertex(
                float x,
                float y,
                float z,
                int color,
                float u,
                float v,
                int packedOverlay,
                int packedLight,
                float normalX,
                float normalY,
                float normalZ) {
            face(normalX, normalY, normalZ);
            keep(x, y, z, u, v);
            next.addVertex(x, y, z, color, u, v, packedOverlay, packedLight, normalX, normalY, normalZ);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            keep(x, y, z, 0f, 0f);
            next.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            next.setColor(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            if (size >= PER_CORNER) {
                corners[size - 2] = u;
                corners[size - 1] = v;
            }
            next.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            next.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            next.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float normalX, float normalY, float normalZ) {
            face(normalX, normalY, normalZ);
            next.setNormal(normalX, normalY, normalZ);
            return this;
        }
    }

    private void measure() {
        triangles = 0;
        for (int k = 0; k < used; k++) {
            kept.get(k).firstTriangle = triangles;
            triangles += kept.get(k).triangles();
        }
        if (upTo.length < triangles) {
            upTo = new float[Math.max(triangles, upTo.length * 2)];
        }
        float sum = 0;
        for (int k = 0; k < used; k++) {
            Kept one = kept.get(k);
            if (one.triangles() > 0) {
                one.outward = one.winding(shares);
            }
            for (int t = 0, count = one.triangles(); t < count; t++) {
                sum += Triangles.area(one.corners, one.corner(t, 0), one.corner(t, 1), one.corner(t, 2), shares);
                upTo[one.firstTriangle + t] = sum;
            }
        }
    }

    private float seenShare() {
        if (triangles == 0 || upTo[triangles - 1] <= 0f) {
            return 0f;
        }
        RandomSource random = RandomSource.create(triangles);
        Vector3f point = new Vector3f();
        Vector3f normal = new Vector3f();
        int met = 0;
        for (int i = 0; i < Triangles.TRIED_FOR_SHARE; i++) {
            if (tryOnce(random, point, normal)) {
                met++;
            }
        }
        return met / (float) Triangles.TRIED_FOR_SHARE;
    }

    // ---- asked

    boolean isDrawn(int now) {
        return now - drawnAt <= DRAWN_TICKS;
    }

    /** Drawn, but by other means than an entity's model: nothing of it went by. */
    boolean isUnknown() {
        return triangles == 0;
    }

    @Override
    public float area() {
        if (triangles == 0 || !isDrawn(wantedAt)) {
            return 0f;
        }
        if (shareOf != triangles || shareFrom != SeenPixels.version()) {
            share = seenShare();
            shareOf = triangles;
            shareFrom = SeenPixels.version();
        }
        return upTo[triangles - 1] * share;
    }

    @Override
    public Vec3 origin() {
        return entity.position().add(MoverVisualOffset.of(entity, 1f));
    }

    @Override
    public boolean sample(RandomSource random, Vector3f point, Vector3f normal) {
        if (!isDrawn(wantedAt)) {
            // what an effect gives off once and not again is not lost for the body not having been drawn just then
            return BoxSurface.of(entity).sample(random, point, normal);
        }
        if (area() <= 0f) {
            return false;
        }
        for (int i = 0; i < Triangles.TRIES; i++) {
            if (tryOnce(random, point, normal)) {
                return true;
            }
        }
        return false;
    }

    private boolean tryOnce(RandomSource random, Vector3f point, Vector3f normal) {
        int at = Triangles.pick(upTo, triangles, random);
        int k = used - 1;
        while (kept.get(k).firstTriangle > at) {
            k--;
        }
        Kept one = kept.get(k);
        float[] p = one.corners;
        int a = one.corner(at - one.firstTriangle, 0);
        int b = one.corner(at - one.firstTriangle, 1);
        int c = one.corner(at - one.firstTriangle, 2);
        Triangles.place(random, shares);
        SeenPixels pixels = SeenPixels.of(one.texture);
        if (pixels != null
                && !pixels.at(
                        Triangles.mix(shares, p[a + 3], p[b + 3], p[c + 3]),
                        Triangles.mix(shares, p[a + 4], p[b + 4], p[c + 4]))) {
            return false;
        }
        point.set(
                        Triangles.mix(shares, p[a], p[b], p[c]),
                        Triangles.mix(shares, p[a + 1], p[b + 1], p[c + 1]),
                        Triangles.mix(shares, p[a + 2], p[b + 2], p[c + 2]))
                .add(shift);
        Triangles.across(p, a, b, c, normal);
        if (!(normal.lengthSquared() > 0f) || !point.isFinite()) {
            return false;
        }
        normal.normalize(one.outward);
        return true;
    }
}

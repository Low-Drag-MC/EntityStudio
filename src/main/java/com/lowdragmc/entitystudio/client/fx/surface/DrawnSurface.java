package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.ClientFrames;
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
import java.util.Objects;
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
import org.joml.Vector3fc;

/**
 * The surface of a body somebody else draws — Minecraft, another mod: the faces its renderer hands over, kept as they go
 * by. Whatever its model is made of, those are what is seen.
 */
final class DrawnSurface extends MultiBufferSource.BufferSource implements BodySurface {

    /** Where it is, its place on the texture, and the way it was said to face. */
    private static final int PER_CORNER = 8;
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
    /** One number for how many triangles there are and which textures are on them. */
    private int looks;
    /** How much of the triangles' area can be seen, and what that was found from: not while drawing. */
    private float share;

    private int shareOf = -1;
    private int shareFrom;
    /** From what the corners were measured from, the camera, to the body's own place. */
    private final Vector3f shift = new Vector3f();

    private final Vector3f faced = new Vector3f();

    int wantedAt;
    int drawnAt = BodySurfaces.NEVER;

    private final Vector3f shares = new Vector3f();
    private final Vector3f from = new Vector3f();
    private final Vector3f upToHere = new Vector3f();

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
        BodySurfaces.facing(entity, ClientFrames.partialTicks(), faced);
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
        private int firstTriangle;

        /** What is seen of each face, and where on the texture its corners were when that was found. */
        private float[][] seen = {};

        private float[][] seenAt = {};
        private int seenVersion;
        private int seenPerFace;

        @Nullable
        private ResourceLocation seenOf;

        private final float[] uv = new float[8];

        void start(VertexConsumer next, @Nullable ResourceLocation texture, int perFace) {
            this.next = next;
            this.texture = texture;
            this.perFace = perFace;
            size = 0;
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

        /** What can be seen of a face; most have the same place on the same texture each time. */
        float[] seen(int face, SeenPixels pixels) {
            if (seenVersion != SeenPixels.version() || seenPerFace != perFace || !Objects.equals(seenOf, texture)) {
                seenVersion = SeenPixels.version();
                seenPerFace = perFace;
                seenOf = texture;
                Arrays.fill(seen, null);
            }
            if (face >= seen.length) {
                int faces = Math.max(face + 1, size / (perFace * PER_CORNER));
                seen = Arrays.copyOf(seen, faces);
                seenAt = Arrays.copyOf(seenAt, faces);
            }
            for (int c = 0; c < perFace; c++) {
                int at = (face * perFace + c) * PER_CORNER;
                uv[c * 2] = corners[at + 3];
                uv[c * 2 + 1] = corners[at + 4];
            }
            if (seen[face] == null || !Arrays.equals(seenAt[face], uv)) {
                seen[face] = SeenCorners.of(pixels, uv, perFace);
                seenAt[face] = uv.clone();
            }
            return seen[face];
        }

        private void keep(float x, float y, float z, float u, float v, float nx, float ny, float nz) {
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
            to[i + 5] = nx;
            to[i + 6] = ny;
            to[i + 7] = nz;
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
            keep(x, y, z, u, v, normalX, normalY, normalZ);
            next.addVertex(x, y, z, color, u, v, packedOverlay, packedLight, normalX, normalY, normalZ);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            keep(x, y, z, 0f, 0f, 0f, 0f, 0f);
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
                corners[size - 5] = u;
                corners[size - 4] = v;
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
            if (size >= PER_CORNER) {
                corners[size - 3] = normalX;
                corners[size - 2] = normalY;
                corners[size - 1] = normalZ;
            }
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
        looks = triangles;
        float sum = 0;
        for (int k = 0; k < used; k++) {
            Kept one = kept.get(k);
            looks = 31 * looks + Objects.hashCode(one.texture);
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
        return triangles == 0 || !isDrawn(wantedAt) ? 0f : lastArea();
    }

    @Override
    public float knownArea() {
        return triangles == 0 ? BoxSurface.of(entity).area() : lastArea();
    }

    private float lastArea() {
        if (shareOf != looks || shareFrom != SeenPixels.version()) {
            share = seenShare();
            shareOf = looks;
            shareFrom = SeenPixels.version();
        }
        return upTo[triangles - 1] * share;
    }

    @Override
    public Vec3 origin() {
        return entity.position().add(MoverVisualOffset.of(entity, 1f));
    }

    @Override
    @Nullable
    public Vector3fc faced() {
        return triangles == 0 ? null : faced;
    }

    @Override
    public void edges(Edges to) {
        // out of view it keeps the shape it was last seen in: what is round it may still be in view
        if (triangles == 0) {
            BoxSurface.of(entity).edges(to);
            return;
        }
        for (int k = 0; k < used; k++) {
            Kept one = kept.get(k);
            SeenPixels pixels = SeenPixels.of(one.texture);
            if (pixels != null) {
                seenEdges(one, pixels, to);
                continue;
            }
            float[] p = one.corners;
            int perFace = one.perFace * PER_CORNER;
            for (int face = 0; face + perFace <= one.size; face += perFace) {
                int a = face + perFace - PER_CORNER;
                for (int b = face; b < face + perFace; b += PER_CORNER) {
                    to.edge(
                            p[a] + shift.x,
                            p[a + 1] + shift.y,
                            p[a + 2] + shift.z,
                            p[b] + shift.x,
                            p[b + 1] + shift.y,
                            p[b + 2] + shift.z);
                    a = b;
                }
            }
        }
    }

    /** Those of what is seen of each face, where not all of the texture can be. */
    private void seenEdges(Kept one, SeenPixels pixels, Edges to) {
        int perFace = one.perFace * PER_CORNER;
        for (int face = 0, i = 0; face + perFace <= one.size; face += perFace, i++) {
            float[] seen = one.seen(i, pixels);
            if (seen.length == 0) {
                continue;
            }
            place(one, face, seen[seen.length - 2], seen[seen.length - 1], from);
            for (int c = 0; c < seen.length; c += 2) {
                place(one, face, seen[c], seen[c + 1], upToHere);
                to.edge(from.x, from.y, from.z, upToHere.x, upToHere.y, upToHere.z);
                from.set(upToHere);
            }
        }
    }

    /** Where the place {@code s, t} of {@link SeenCorners} is on the face whose corners start at {@code face}. */
    private void place(Kept one, int face, float s, float t, Vector3f dest) {
        float[] p = one.corners;
        int b = face + PER_CORNER;
        int c = face + 2 * PER_CORNER;
        int d = face + (one.perFace - 1) * PER_CORNER;
        float far = one.perFace == 4 ? s * t : 0f;
        float atA = 1f - s - t + far;
        float atB = s - far;
        float atD = t - far;
        dest.set(
                        atA * p[face] + atB * p[b] + far * p[c] + atD * p[d],
                        atA * p[face + 1] + atB * p[b + 1] + far * p[c + 1] + atD * p[d + 1],
                        atA * p[face + 2] + atB * p[b + 2] + far * p[c + 2] + atD * p[d + 2])
                .add(shift);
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
        // some corners go round their face the other way
        normal.normalize(normal.dot(p[a + 5], p[a + 6], p[a + 7]) < 0f ? -1f : 1f);
        return true;
    }
}

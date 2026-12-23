package com.lowdragmc.entitystudio.client.fx.surface;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The surface of a body drawn as a prefab: its skinned meshes in the pose they are in, or the still ones of a body with
 * none (a weapon in a skinned body's hand is not the body). Only the three corners of a triangle picked are ever posed.
 */
final class ModelSurface implements BodySurface {

    /** How often what is drawn is looked for again: armour put on, a section hidden. */
    private static final int LIST_TICKS = 10;
    /** Triangles posed to tell how much larger or smaller a section is drawn than its mesh was made. */
    private static final int TRIED_FOR_POSE = 32;
    /** Square blocks of the smallest triangle there is anything to see of: those of a hidden bone are drawn to a point. */
    private static final float LEAST_SEEN = 1e-9f;
    /** Places spread over a body of a player's size. */
    private static final int SPREAD = 400;

    private static final int MOST_SPREAD = 1600;

    /** The running sums of the areas of a section's triangles, as its mesh was made. */
    private static final Map<SubMesh, float[]> AREAS = new MapMaker().weakKeys().makeMap();
    /** How much of a section can be seen, for all the bodies that wear it alike. */
    private static final Map<SubMesh, Share> SHARES = new MapMaker().weakKeys().makeMap();

    /** @param from the {@link SeenPixels#version} it was found from */
    private record Share(ResolvedTexture texture, int from, float share) {}

    private final PrefabInstance tree;
    private List<Posed> posed = List.of();
    private final List<Section> sections = new ArrayList<>();
    /** The running sum of the sections' areas that can be seen. */
    private float[] upTo = new float[0];

    private float lastArea;

    private int listedAt = BodySurfaces.NEVER;
    /** Since when one of its renderers has been in no pose. */
    private int lostAt = BodySurfaces.NEVER;

    int wantedAt;
    int moment;

    private final Matrix4f toLevel = new Matrix4f();
    private int placedAt = BodySurfaces.NEVER;
    private Vec3 origin = Vec3.ZERO;

    @Nullable
    private BoxSurface box;

    private int boxedAt;

    private List<Spread> spread = List.of();
    private float[] spreadAt = new float[0];
    private int spreadPosedAt = BodySurfaces.NEVER;

    private final Vector3f shares = new Vector3f();
    private final Vector3f[] corners = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f scratch = new Vector3f();

    ModelSurface(PrefabInstance tree) {
        this.tree = tree;
    }

    /** The bones of one renderer, worked out for a {@link BodySurfaces#moment} when the first place on it is asked for. */
    private static final class Posed {
        final MeshRendererBase renderer;
        final Mesh mesh;

        @Nullable
        final SkinPalette palette;

        final Matrix4f still = new Matrix4f();
        int at = BodySurfaces.NEVER;

        Posed(MeshRendererBase renderer, Mesh mesh) {
            this.renderer = renderer;
            this.mesh = mesh;
            palette =
                    renderer instanceof SkinnedMeshRendererComponent && mesh.isSkinned() ? new SkinPalette(mesh) : null;
        }

        /** Whether it is still what it was listed as: a renderer may be taken off, or given another mesh, at any time. */
        boolean isStill(MeshRendererBase renderer) {
            return this.renderer == renderer && renderer.owner() != null && renderer.mesh() == mesh;
        }

        /** False when it has no pose to be in, or is not what it was listed as. */
        boolean pose(int moment) {
            if (at == moment) {
                return true;
            }
            if (!isStill(renderer)) {
                return false;
            }
            if (palette == null) {
                still.set(renderer.owner().transform().localToWorld());
            } else {
                Matrix4f[] bones = ((SkinnedMeshRendererComponent) renderer).boneMatrices(false);
                if (bones == null) {
                    return false;
                }
                palette.update(bones);
            }
            at = moment;
            return true;
        }
    }

    private static final class Section {
        final Posed posed;
        final SubMesh mesh;
        final float[] areas;

        @Nullable
        final ResolvedTexture texture;

        Section(Posed posed, SubMesh mesh, float[] areas, @Nullable ResolvedTexture texture) {
            this.posed = posed;
            this.mesh = mesh;
            this.areas = areas;
            this.texture = texture;
        }

        boolean isMirrored(int vertex) {
            if (posed.palette == null) {
                return posed.still.determinant3x3() < 0f;
            }
            return mesh.isSkinned()
                    && posed.palette.matrix(mesh.joints()[vertex * 4] & 0xFF).determinant3x3() < 0f;
        }

        boolean seen(int triangle, Vector3f shares) {
            if (texture == null) {
                return true;
            }
            SeenPixels pixels = SeenPixels.of(texture.texture());
            if (pixels == null) {
                return true;
            }
            int a = mesh.indices()[triangle * 3] * 2;
            int b = mesh.indices()[triangle * 3 + 1] * 2;
            int c = mesh.indices()[triangle * 3 + 2] * 2;
            float[] uv = mesh.uv0();
            float u = Triangles.mix(shares, uv[a], uv[b], uv[c]);
            float v = Triangles.mix(shares, uv[a + 1], uv[b + 1], uv[c + 1]);
            return pixels.at(
                    texture.u0() + (texture.u1() - texture.u0()) * u, texture.v0() + (texture.v1() - texture.v0()) * v);
        }
    }

    /**
     * Places spread evenly over a section, which stand for the edges of a mesh of many thousand. The same ones for as long
     * as it is drawn, so what is drawn round them does not tremble.
     */
    private static final class Spread {
        /** Irrational steps: however many are taken, their places are as far apart as they can be. */
        private static final float STEP_R = 0.7548777f;

        private static final float STEP_Q = 0.5698403f;

        /** As many times as large as it was made for, a section has too few. */
        private static final float OUTGROWN = 4f;

        private final MeshRendererBase renderer;
        private final SubMesh mesh;

        @Nullable
        private final ResolvedTexture texture;

        private final int from;
        private final float area;
        final int[] triangles;
        final float[] shares;
        int size;

        Spread(Section section, float area, int count) {
            renderer = section.posed.renderer;
            mesh = section.mesh;
            texture = section.texture;
            from = SeenPixels.version();
            this.area = area;
            triangles = new int[count];
            shares = new float[count * 3];
            Vector3f share = new Vector3f();
            for (int i = 0; i < count; i++) {
                int triangle = Triangles.at(section.areas, section.areas.length, (i + 0.5f) / count);
                Triangles.place((i * STEP_R) % 1f, (i * STEP_Q) % 1f, share);
                if (section.seen(triangle, share)) {
                    triangles[size] = triangle;
                    shares[size * 3] = share.x;
                    shares[size * 3 + 1] = share.y;
                    shares[size * 3 + 2] = share.z;
                    size++;
                }
            }
        }

        boolean isOf(Section section, float area) {
            return mesh == section.mesh
                    && renderer == section.posed.renderer
                    && Objects.equals(texture, section.texture)
                    && (texture == null || from == SeenPixels.version())
                    && area <= OUTGROWN * this.area;
        }
    }

    // ---- what is drawn

    private void list(int now) {
        if (now - listedAt < LIST_TICKS && now >= listedAt) {
            return;
        }
        // a pose still being worked out on the frame's workers
        ESAnimParallel.await();
        List<MeshRendererBase> drawn = new ArrayList<>();
        collect(tree.root(), drawn, true);
        if (drawn.isEmpty()) {
            collect(tree.root(), drawn, false);
        }
        List<Posed> posed = new ArrayList<>(drawn.size());
        for (MeshRendererBase renderer : drawn) {
            Posed one = posedOf(renderer, renderer.mesh());
            if (one.pose(moment)) {
                posed.add(one);
            }
        }
        if (posed.size() == drawn.size()) {
            lostAt = BodySurfaces.NEVER;
        } else if (!sections.isEmpty()) {
            if (lostAt == BodySurfaces.NEVER) {
                lostAt = now;
            }
            // one just given another mesh has no pose for a moment, and that is no reason to forget the body
            if (now - lostAt <= LIST_TICKS) {
                listedAt = BodySurfaces.NEVER;
                return;
            }
        }
        listedAt = now;
        sections.clear();
        for (Posed one : posed) {
            MeshRendererBase renderer = one.renderer;
            Mesh mesh = one.mesh;
            for (int s = 0; s < mesh.submeshCount(); s++) {
                SubMesh submesh = mesh.submesh(s);
                if (submesh.indices().length < 3 || !shows(renderer, mesh, s)) {
                    continue;
                }
                DrawMaterial pass = MeshDrawing.slotPass(renderer, submesh.materialSlot());
                if (pass != null) {
                    boolean cutOut = pass.blends() || pass.cutoff() > 0f;
                    sections.add(new Section(one, submesh, areasOf(submesh), cutOut ? pass.packTexture() : null));
                }
            }
        }
        this.posed = posed;
        if (upTo.length < sections.size()) {
            upTo = new float[sections.size()];
        }
        float sum = 0;
        for (int i = 0; i < sections.size(); i++) {
            sum += seenArea(sections.get(i));
            upTo[i] = sum;
        }
        if (sum > 0f) {
            lastArea = sum;
        }
        // a frame may have listed them, and the pose of a frame is not that of the tick after it
        posed.forEach(each -> each.at = BodySurfaces.NEVER);
    }

    private Posed posedOf(MeshRendererBase renderer, Mesh mesh) {
        for (Posed each : posed) {
            if (each.isStill(renderer)) {
                return each;
            }
        }
        return new Posed(renderer, mesh);
    }

    private static boolean shows(MeshRendererBase renderer, Mesh mesh, int section) {
        return renderer instanceof SkinnedMeshRendererComponent skinned
                ? PoseCopy.Sections.SHOWN.drawn(skinned, mesh, section)
                : renderer.isSectionShown(section);
    }

    private static void collect(ESObject object, List<MeshRendererBase> out, boolean skinned) {
        if (!object.isEnabled() || !object.isVisible()) {
            return;
        }
        for (ESComponent component : object.components()) {
            if ((skinned
                            ? component instanceof SkinnedMeshRendererComponent
                            : component instanceof MeshRendererComponent)
                    && component instanceof MeshRendererBase renderer
                    && renderer.isEnabled()
                    && renderer.thirdPersonRender() == ThirdPersonRender.DRAW
                    && renderer.mesh() != null) {
                out.add(renderer);
            }
        }
        for (ESObject child : object.childObjects()) {
            collect(child, out, skinned);
        }
    }

    private static float[] areasOf(SubMesh mesh) {
        return AREAS.computeIfAbsent(mesh, key -> {
            float[] areas = new float[key.indices().length / 3];
            Vector3f scratch = new Vector3f();
            float sum = 0;
            for (int t = 0; t < areas.length; t++) {
                sum += madeArea(key, t, scratch);
                areas[t] = sum;
            }
            return areas;
        });
    }

    private static float madeArea(SubMesh mesh, int triangle, Vector3f scratch) {
        int[] corner = mesh.indices();
        int t = triangle * 3;
        return Triangles.area(mesh.positions(), corner[t] * 3, corner[t + 1] * 3, corner[t + 2] * 3, scratch);
    }

    private float seenArea(Section section) {
        float whole = section.areas[section.areas.length - 1];
        if (!(whole > 0f)) {
            return 0f;
        }
        float scale = tree.hostScale();
        float area = whole * posedTimes(section) * scale * scale * seenShare(section);
        return Float.isFinite(area) ? area : 0f;
    }

    /** How many times its made area a section has as it is posed: any of its bones may be scaled, or hidden. */
    private float posedTimes(Section section) {
        RandomSource random = RandomSource.create(section.areas.length);
        float sum = 0;
        for (int i = 0; i < TRIED_FOR_POSE; i++) {
            int triangle = Triangles.pick(section.areas, section.areas.length, random);
            float made = madeArea(section.mesh, triangle, scratch);
            pose(section, triangle);
            float times = across(scratch).length() / 2f / made;
            if (Float.isFinite(times)) {
                sum += times;
            }
        }
        return sum / TRIED_FOR_POSE;
    }

    private float seenShare(Section section) {
        if (section.texture == null || SeenPixels.of(section.texture.texture()) == null) {
            return 1f;
        }
        Share known = SHARES.get(section.mesh);
        if (known != null && known.from == SeenPixels.version() && known.texture.equals(section.texture)) {
            return known.share;
        }
        RandomSource random = RandomSource.create(section.areas.length);
        int met = 0;
        for (int i = 0; i < Triangles.TRIED_FOR_SHARE; i++) {
            int triangle = Triangles.pick(section.areas, section.areas.length, random);
            Triangles.place(random, shares);
            if (section.seen(triangle, shares)) {
                met++;
            }
        }
        float share = met / (float) Triangles.TRIED_FOR_SHARE;
        SHARES.put(section.mesh, new Share(section.texture, SeenPixels.version(), share));
        return share;
    }

    // ---- asked

    boolean isDestroyed() {
        return tree.isDestroyed();
    }

    /** Nothing of it is a mesh: a body made of pictures, or of nothing. */
    boolean isUnknown() {
        return sections.isEmpty();
    }

    /** What stands for it on {@code host} while it is unknown: the host's box, or what is drawn when it has none. */
    BoxSurface box(Entity host) {
        if (host.getBbHeight() > 0f) {
            return BoxSurface.of(host);
        }
        if (box == null || boxedAt != moment) {
            boxedAt = moment;
            box = BoxSurface.drawnBy(tree, host);
        }
        return box;
    }

    @Override
    public float area() {
        list(wantedAt);
        return sections.isEmpty() ? 0f : upTo[sections.size() - 1];
    }

    @Override
    public float knownArea() {
        float area = area();
        return area > 0f ? area : lastArea;
    }

    @Override
    public Vec3 origin() {
        place();
        return origin;
    }

    private void place() {
        if (placedAt != moment) {
            placedAt = moment;
            origin = tree.levelOrigin(1f);
            tree.hostToWorld(toLevel, 1f, origin.x, origin.y, origin.z);
            Entity host = tree.host();
            if (host != null) {
                origin = origin.add(MoverVisualOffset.of(host, 1f));
            }
        }
    }

    @Override
    public void edges(Edges to) {
        int count = -1;
        // a renderer given another mesh since they were listed is found out about here, and listed anew
        for (int tries = 0; tries < 2 && count < 0; tries++) {
            if (!(area() > 0f)) {
                return;
            }
            spreadOut();
            count = poseSpread();
        }
        for (int i = 0; i < count; i += 3) {
            float x = spreadAt[i];
            float y = spreadAt[i + 1];
            float z = spreadAt[i + 2];
            to.edge(x, y, z, x, y, z);
        }
    }

    private float areaOf(int section) {
        return upTo[section] - (section == 0 ? 0f : upTo[section - 1]);
    }

    private void spreadOut() {
        boolean same = spread.size() == sections.size();
        for (int i = 0; same && i < spread.size(); i++) {
            same = spread.get(i).isOf(sections.get(i), areaOf(i));
        }
        if (same) {
            return;
        }
        spreadPosedAt = BodySurfaces.NEVER;
        float all = upTo[sections.size() - 1];
        // as close on a large body as on a small one, by what is put round it: which is larger too, and further apart
        float count = Math.min(MOST_SPREAD, SPREAD * Mth.sqrt(Math.max(1f, all / SurfaceAmount.PLAYER_AREA)));
        List<Spread> spread = new ArrayList<>(sections.size());
        for (int i = 0; i < sections.size(); i++) {
            float area = areaOf(i);
            spread.add(new Spread(sections.get(i), area, area > 0f ? Mth.ceil(count * area / all) : 0));
        }
        this.spread = spread;
    }

    /** Puts {@link #spreadAt} where they are drawn now; how many numbers of it there are, -1 when all is to be listed anew. */
    private int poseSpread() {
        int most = 0;
        for (Spread each : spread) {
            most += each.size * 3;
        }
        if (spreadPosedAt == moment) {
            return most;
        }
        if (spreadAt.length < most) {
            spreadAt = new float[most];
        }
        place();
        int at = 0;
        for (int s = 0; s < spread.size(); s++) {
            Spread each = spread.get(s);
            Section section = sections.get(s);
            if (!section.posed.pose(moment)) {
                listedAt = BodySurfaces.NEVER;
                return -1;
            }
            for (int i = 0; i < each.size; i++) {
                pose(section, each.triangles[i]);
                shares.set(each.shares[i * 3], each.shares[i * 3 + 1], each.shares[i * 3 + 2]);
                scratch.set(
                        Triangles.mix(shares, corners[0].x, corners[1].x, corners[2].x),
                        Triangles.mix(shares, corners[0].y, corners[1].y, corners[2].y),
                        Triangles.mix(shares, corners[0].z, corners[1].z, corners[2].z));
                toLevel.transformPosition(scratch);
                spreadAt[at++] = scratch.x;
                spreadAt[at++] = scratch.y;
                spreadAt[at++] = scratch.z;
            }
        }
        spreadPosedAt = moment;
        return most;
    }

    @Override
    public boolean sample(RandomSource random, Vector3f point, Vector3f normal) {
        if (!(area() > 0f)) {
            return false;
        }
        for (int i = 0; i < Triangles.TRIES; i++) {
            Section section = sections.get(Triangles.pick(upTo, sections.size(), random));
            int triangle = Triangles.pick(section.areas, section.areas.length, random);
            Triangles.place(random, shares);
            if (!section.posed.pose(moment)) {
                listedAt = BodySurfaces.NEVER;
                return false;
            }
            if (section.seen(triangle, shares) && put(section, triangle, point, normal)) {
                return true;
            }
        }
        return false;
    }

    private boolean put(Section section, int triangle, Vector3f point, Vector3f normal) {
        place();
        pose(section, triangle);
        for (Vector3f corner : corners) {
            toLevel.transformPosition(corner);
        }
        Vector3f a = corners[0];
        Vector3f b = corners[1];
        Vector3f c = corners[2];
        point.set(
                Triangles.mix(shares, a.x, b.x, c.x),
                Triangles.mix(shares, a.y, b.y, c.y),
                Triangles.mix(shares, a.z, b.z, c.z));
        if (!(across(normal).length() / 2f > LEAST_SEEN) || !point.isFinite()) {
            return false;
        }
        // a mirrored part's corners go round the other way
        normal.normalize(section.isMirrored(section.mesh.indices()[triangle * 3]) ? -1f : 1f);
        return true;
    }

    /** Puts {@link #corners} where the triangle's are drawn now, in the tree's space. */
    private void pose(Section section, int triangle) {
        for (int c = 0; c < 3; c++) {
            corner(section, section.mesh.indices()[triangle * 3 + c], corners[c]);
        }
    }

    private Vector3f across(Vector3f dest) {
        Vector3f a = corners[0];
        Vector3f b = corners[1];
        Vector3f c = corners[2];
        return Triangles.across(a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z, dest);
    }

    private void corner(Section section, int vertex, Vector3f dest) {
        SubMesh mesh = section.mesh;
        float[] p = mesh.positions();
        float x = p[vertex * 3];
        float y = p[vertex * 3 + 1];
        float z = p[vertex * 3 + 2];
        if (section.posed.palette == null) {
            section.posed.still.transformPosition(x, y, z, dest);
            return;
        }
        // a section with no weights is drawn where the mesh has it (MeshDrawing)
        if (!mesh.isSkinned()) {
            dest.set(x, y, z);
            return;
        }
        dest.zero();
        for (int j = 0; j < 4; j++) {
            float weight = mesh.weights()[vertex * 4 + j];
            if (weight > 0f) {
                section.posed
                        .palette
                        .matrix(mesh.joints()[vertex * 4 + j] & 0xFF)
                        .transformPosition(x, y, z, scratch);
                dest.fma(weight, scratch);
            }
        }
    }
}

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

    private int listedAt = BodySurfaces.NEVER;
    int wantedAt;

    private final Matrix4f toLevel = new Matrix4f();
    private int placedAt = BodySurfaces.NEVER;
    private Vec3 origin = Vec3.ZERO;

    private final Vector3f shares = new Vector3f();
    private final Vector3f[] corners = {new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f scratch = new Vector3f();

    ModelSurface(PrefabInstance tree) {
        this.tree = tree;
    }

    /** The bones of one renderer, worked out for a tick when the first place on it is asked for. */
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
        boolean pose(int now) {
            if (at == now) {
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
            at = now;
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

        /** How many times larger than in its mesh what is at {@code vertex} is drawn; below 0 where it is mirrored. */
        float volume(int vertex) {
            if (posed.palette == null) {
                return posed.still.determinant3x3();
            }
            return mesh.isSkinned()
                    ? posed.palette.matrix(mesh.joints()[vertex * 4] & 0xFF).determinant3x3()
                    : 1f;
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

    // ---- what is drawn

    private void list(int now) {
        if (now - listedAt < LIST_TICKS && now >= listedAt) {
            return;
        }
        listedAt = now;
        // a pose still being worked out on the frame's workers
        ESAnimParallel.await();
        sections.clear();
        List<MeshRendererBase> drawn = new ArrayList<>();
        collect(tree.root(), drawn, true);
        if (drawn.isEmpty()) {
            collect(tree.root(), drawn, false);
        }
        List<Posed> posed = new ArrayList<>(drawn.size());
        for (MeshRendererBase renderer : drawn) {
            Mesh mesh = renderer.mesh();
            Posed one = posedOf(renderer, mesh);
            if (!one.pose(now)) {
                continue;
            }
            posed.add(one);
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
            float[] p = key.positions();
            int[] corner = key.indices();
            float[] areas = new float[corner.length / 3];
            Vector3f scratch = new Vector3f();
            float sum = 0;
            for (int t = 0; t < areas.length; t++) {
                sum += Triangles.area(p, corner[t * 3] * 3, corner[t * 3 + 1] * 3, corner[t * 3 + 2] * 3, scratch);
                areas[t] = sum;
            }
            return areas;
        });
    }

    private float seenArea(Section section) {
        float whole = section.areas[section.areas.length - 1];
        float scale = (float) Math.cbrt(Math.abs(section.volume(section.mesh.indices()[0]))) * tree.hostScale();
        float area = whole * scale * scale * seenShare(section);
        return Float.isFinite(area) ? area : 0f;
    }

    private float seenShare(Section section) {
        if (section.texture == null
                || !(section.areas[section.areas.length - 1] > 0f)
                || SeenPixels.of(section.texture.texture()) == null) {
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

    @Override
    public float area() {
        list(wantedAt);
        return sections.isEmpty() ? 0f : upTo[sections.size() - 1];
    }

    @Override
    public Vec3 origin() {
        place();
        return origin;
    }

    private void place() {
        if (placedAt != wantedAt) {
            placedAt = wantedAt;
            origin = tree.levelOrigin(1f);
            tree.hostToWorld(toLevel, 1f, origin.x, origin.y, origin.z);
            Entity host = tree.host();
            if (host != null) {
                origin = origin.add(MoverVisualOffset.of(host, 1f));
            }
        }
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
            if (!section.posed.pose(wantedAt)) {
                listedAt = BodySurfaces.NEVER;
                return false;
            }
            if (section.seen(triangle, shares)) {
                return put(section, triangle, point, normal);
            }
        }
        return false;
    }

    private boolean put(Section section, int triangle, Vector3f point, Vector3f normal) {
        place();
        for (int c = 0; c < 3; c++) {
            corner(section, section.mesh.indices()[triangle * 3 + c], corners[c]);
            toLevel.transformPosition(corners[c]);
        }
        Vector3f a = corners[0];
        Vector3f b = corners[1];
        Vector3f c = corners[2];
        point.set(
                Triangles.mix(shares, a.x, b.x, c.x),
                Triangles.mix(shares, a.y, b.y, c.y),
                Triangles.mix(shares, a.z, b.z, c.z));
        Triangles.across(a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z, normal);
        if (!(normal.lengthSquared() > 0f) || !point.isFinite()) {
            return false;
        }
        // a mirrored part's corners go round the other way
        normal.normalize(section.volume(section.mesh.indices()[triangle * 3]) < 0f ? -1f : 1f);
        return true;
    }

    /** A corner where it is drawn now, in the tree's space. */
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

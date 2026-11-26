package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import org.joml.Matrix4f;

/**
 * Deforms a mesh by its component's bone matrices — the client half of
 * {@link SkinnedMeshRendererComponent}.
 *
 * <p>The component says which objects drive which joints and produces their world matrices; this
 * turns them into a palette and submits the geometry. The split follows what each half is for: the
 * binding is structure the server also has (a hit query against an animated body reads exactly those
 * matrices), the palette is a GPU upload.
 *
 * <p>Like Unity's SkinnedMeshRenderer, the component's own transform is ignored: vertices are
 * authored in the rig's space, so the draw happens at the tree root and the bones carry the rest.
 */
public final class SkinnedMeshDrawer implements IComponentDrawer<SkinnedMeshRendererComponent> {

    public static final SkinnedMeshDrawer INSTANCE = new SkinnedMeshDrawer();

    private static final Matrix4f AT_ROOT = new Matrix4f();

    private SkinnedMeshDrawer() {}

    @Override
    public void draw(SkinnedMeshRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        Mesh mesh = component.mesh();
        if (mesh == null || owner == null) {
            return;
        }
        // from inside its own body (doc 67), with what it hides from there collapsed
        Matrix4f[] bones = component.boneMatrices(context.firstPerson());
        if (bones == null) {
            // unbound, or not skinned at all: draw it where its object sits (the component logs the binding problem)
            MeshDrawing.draw(context, component, owner.transform().localToWorld(), null);
            return;
        }
        SkinPalette palette = SkinPalettePool.forMesh(mesh);
        palette.update(bones);
        // the palette is already in tree-root space, and so is the pose stack
        MeshDrawing.draw(context, component, AT_ROOT, palette);
    }

    /**
     * Unreal's {@code USkinnedMeshComponent::CalcMeshBound}: its pose source's physics asset's bodies set to Consider
     * for Bounds — every body, with Consider All Bodies For Bounds — each where its bone is now
     * ({@code UPhysicsAsset::CalcAABB}); or, with Use Fixed Skel Bounds or none of them on this mesh's joints, the
     * mesh's own box as imported, moved as far as its root bone has moved from its bind pose. Unbound, where its
     * object sits, as it is drawn then.
     */
    @Override
    public boolean bounds(SkinnedMeshRendererComponent component, RenderBox out) {
        var owner = component.owner();
        Mesh mesh = component.mesh();
        if (mesh == null || owner == null) {
            return true;
        }
        float[] box = mesh.bounds();
        Matrix4f[] bones = component.boneMatrices();
        if (bones == null) {
            out.add(owner.transform().localToWorld(), box[0], box[1], box[2], box[3], box[4], box[5]);
            return true;
        }
        addCloth(component, out);
        if (!component.useFixedSkelBounds()) {
            PoseSourceComponent source = owner.root().getComponentInChildren(PoseSourceComponent.class);
            PhysicsAsset asset = source == null ? null : source.physics().physicsAsset();
            if (asset != null
                    && SkinBounds.addBodies(mesh, asset, bones, component.considerAllBodiesForBounds(), out)) {
                return true;
            }
        }
        SkinBounds.addMoved(component, mesh, bones, out);
        return true;
    }

    /**
     * Where its cloth's particles are, the tree's root space, as a cloth's bounds come from its simulated positions:
     * a cape flying out past the body's bodies would otherwise be culled at the screen's edge (doc 72 §4.7). Where they
     * last were while it sleeps out of view: drawing it there is what wakes it.
     */
    private static void addCloth(SkinnedMeshRendererComponent component, RenderBox out) {
        ClothInstance cloth = component.clothInstance();
        if (cloth == null || !cloth.hasBounds()) {
            return;
        }
        float[] box = cloth.bounds();
        out.add(AT_ROOT, box[0], box[1], box[2], box[3], box[4], box[5]);
    }
}

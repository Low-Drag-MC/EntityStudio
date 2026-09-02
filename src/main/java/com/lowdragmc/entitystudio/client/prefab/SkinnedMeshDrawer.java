package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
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

    private SkinnedMeshDrawer() {
    }

    @Override
    public void draw(SkinnedMeshRendererComponent component, PrefabRenderContext context) {
        var owner = component.owner();
        Mesh mesh = component.mesh();
        if (mesh == null || owner == null) {
            return;
        }
        Matrix4f[] bones = component.boneMatrices();
        if (bones == null) {
            // unbound, or not skinned at all: draw it where its object sits. The component has
            // already said so once in the log — that is a binding fact, not a drawing one
            MeshDrawing.draw(context, component, owner.transform().localToWorld(), null);
            return;
        }
        SkinPalette palette = SkinPalettePool.forMesh(mesh);
        palette.update(bones);
        // the palette is already in tree-root space, and so is the pose stack
        MeshDrawing.draw(context, component, AT_ROOT, palette);
    }
}

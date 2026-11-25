package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.mesh.MeshViewerView;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import com.lowdragmc.lowdraglib2.client.scene.FBOWorldSceneRenderer;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.File;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Project container for {@link Mesh} assets (.esmesh payloads). Import-only; no add menu. A double-click opens the
 * read-only viewer ({@link MeshViewerView}), wherever the mesh lives.
 */
public class MeshResource extends Resource<Mesh> {
    public static final MeshResource INSTANCE = new MeshResource();

    @Override
    public IGuiTexture getIcon() {
        return Icons.MESH;
    }

    @Override
    public String getName() {
        return "es_mesh";
    }

    @Override
    public Tag serializeResource(Mesh mesh, HolderLookup.Provider provider) {
        return MeshCodec.write(mesh);
    }

    @Override
    public Mesh deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return MeshCodec.read(compound);
        }
        return new Mesh("empty", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, new float[3], new float[] {0, 1, 0}, new float[2], null, null, null, new int[0])
        });
    }

    /**
     * Tiles are FBO pictures of the mesh (Photon MeshResource pattern), framed and drawn once (assets are immutable)
     * and loaded as they come on screen, off the render thread ({@link MeshThumbnails}).
     */
    @Override
    public ResourceProviderContainer<Mesh> createResourceProviderContainer(IResourceProvider<Mesh> provider) {
        var container = new ResourceProviderContainer<>(provider) {
            /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
            @Override
            protected void onFilesDropped(UIEvent event) {
                if (!ModelImportDialog.acceptDrop(this, event)) {
                    super.onFilesDropped(event);
                }
            }
        };
        // drag a mesh tile onto a renderer's mesh field (AssetRefConfigurator) to assign it
        container.setOnDragProvider(provider::getResource);
        container.setOnMenu((c, menu) -> ModelImportDialog.importMenu(c, menu, ImportedKind.MESH));
        // a mesh opens to be looked at, never edited: in any folder, the read-only ones included
        container.setCanOpen(path -> true);
        container.setOnEdit((c, path) -> {
            Mesh mesh = c.resourceProvider.getResource(path);
            var editor = c.getEditor();
            if (mesh != null && editor != null) {
                MeshViewerView.open(editor, path, mesh);
            }
        });
        // Nothing decoded here: building the panel builds every tile at once, and this used to read every mesh in the
        // library before the panel showed anything
        container.setUiSupplier(path -> {
            var thumbnail = MeshThumbnails.of(
                    provider, path, MeshCodec::read, MeshResource::frameCamera, MeshResource::drawMeshPreview);
            return new UIElement()
                    .layout(layout -> {
                        layout.widthPercent(100);
                        layout.heightPercent(100);
                    })
                    .style(style -> style.backgroundTexture(thumbnail))
                    // FBO renderers are expensive GPU resources: release with the tile
                    .addEventListener(UIEvents.REMOVED, e -> thumbnail.release());
        });
        return RegisteredFolders.decorate(container);
    }

    /** Mesh files, and model files, whose geometry the import dialog writes out as meshes. */
    @Override
    public boolean canImportFile(File file) {
        return super.canImportFile(file) || ModelImport.canImport(file);
    }

    @Override
    public void importFile(ResourceImportContext<Mesh> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.MESH);
        } else {
            super.importFile(context);
        }
    }

    /** Frames the camera from the mesh positions' bounding box (Photon's framing math). */
    private static void frameCamera(FBOWorldSceneRenderer fboRenderer, Mesh mesh) {
        var min = new Vector3f(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
        var max = new Vector3f(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
        boolean empty = true;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            float[] positions = mesh.submesh(s).positions();
            for (int p = 0; p + 2 < positions.length; p += 3) {
                min.min(new Vector3f(positions[p], positions[p + 1], positions[p + 2]));
                max.max(new Vector3f(positions[p], positions[p + 1], positions[p + 2]));
                empty = false;
            }
        }
        if (empty) {
            min.set(0, 0, 0);
            max.set(1, 1, 1);
        }
        var center = new Vector3f((min.x + max.x) / 2f, (min.y + max.y) / 2f, (min.z + max.z) / 2f);
        var zoom = (float) (3.5
                * Math.sqrt(Math.max(Math.max(Math.max(max.x - min.x + 1, max.y - min.y + 1), max.z - min.z + 1), 1)));
        fboRenderer.setCameraLookAt(center, zoom, Math.toRadians(-135), Math.toRadians(25));
    }

    /**
     * Wireframe preview: a mesh asset is pure geometry (no material data lives on it), so its tile shows exactly
     * that, the edges.
     */
    private static void drawMeshPreview(Mesh mesh) {
        var bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
        var consumer = bufferSource.getBuffer(RenderType.lines());
        var pose = new PoseStack().last();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] positions = submesh.positions();
            int[] indices = submesh.indices();
            for (int i = 0; i < indices.length; i += 3) {
                emitEdge(consumer, pose, positions, indices[i], indices[i + 1]);
                emitEdge(consumer, pose, positions, indices[i + 1], indices[i + 2]);
                emitEdge(consumer, pose, positions, indices[i + 2], indices[i]);
            }
        }
        bufferSource.endBatch();
    }

    private static void emitEdge(VertexConsumer consumer, PoseStack.Pose pose, float[] positions, int a, int b) {
        float ax = positions[a * 3], ay = positions[a * 3 + 1], az = positions[a * 3 + 2];
        float bx = positions[b * 3], by = positions[b * 3 + 1], bz = positions[b * 3 + 2];
        Vector3f direction = new Vector3f(bx - ax, by - ay, bz - az);
        if (direction.lengthSquared() < 1e-12f) {
            direction.set(0, 1, 0);
        } else {
            direction.normalize();
        }
        consumer.addVertex(pose, ax, ay, az)
                .setColor(255, 255, 255, 255)
                .setNormal(pose, direction.x, direction.y, direction.z);
        consumer.addVertex(pose, bx, by, bz)
                .setColor(255, 255, 255, 255)
                .setNormal(pose, direction.x, direction.y, direction.z);
    }
}

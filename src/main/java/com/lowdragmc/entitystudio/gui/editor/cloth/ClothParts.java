package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The parts of a mesh as the cloth editor names them — a part is a submesh, called by the material the model gave it
 * where the import recorded one — and what a cloth is previewed on when nobody chose.
 */
final class ClothParts {

    private ClothParts() {}

    @Nullable
    static Mesh mesh(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? null : AssetLookup.findByRef(MeshResource.INSTANCE, ref);
    }

    /** "Part 2 · Cape · 117 vertices", with what keeps it from being cloth said after. */
    static Component label(String meshRef, Mesh mesh, int part) {
        SubMesh submesh = mesh.submesh(part);
        String[] names = PrefabBuilder.slotNames(meshRef, mesh.name());
        int slot = submesh.materialSlot();
        String material = slot >= 0 && slot < names.length ? names[slot] : "";
        Component text = material.isEmpty()
                ? Component.translatable("es.cloth.part", part + 1, submesh.vertexCount())
                : Component.translatable("es.cloth.part.named", part + 1, material, submesh.vertexCount());
        return submesh.isSkinned()
                ? text
                : Component.empty().append(text).append(Component.translatable("es.cloth.part.not_skinned"));
    }

    /** The model a mesh was imported with, when it came out of one, as a preview subject; none otherwise. */
    static PreviewSubject subjectFor(String meshRef) {
        return PreviewSubjects.sourceWithGeometry(PreviewSubjects.cacheUuidOf(IResourcePath.parse(meshRef)));
    }

    /**
     * A prefab of the library that draws the mesh, as a preview subject — the character the cloth is for, with its
     * materials and its animation: one that already wears a cloth on it first; none when no prefab draws it.
     */
    static PreviewSubject prefabFor(String meshRef) {
        PreviewSubject found = PreviewSubject.NONE;
        for (ResourceLocation id : PrefabLoader.list()) {
            ESObject template = PreviewRig.prefabTemplate(id.toString());
            if (template == null) {
                continue;
            }
            for (SkinnedMeshRendererComponent renderer :
                    template.getComponentsInChildren(SkinnedMeshRendererComponent.class, new ArrayList<>())) {
                if (ClothPreviewPanel.sameMesh(renderer.meshName(), meshRef)) {
                    if (!renderer.clothRef().isEmpty()) {
                        return PreviewSubject.prefab(id.toString());
                    }
                    if (found.isEmpty()) {
                        found = PreviewSubject.prefab(id.toString());
                    }
                }
            }
        }
        return found;
    }

    /**
     * A skeleton every bone of the mesh is in, to show the mesh alone on: the one whose name is the mesh's if there is
     * such, else the first the library lists; {@code ""} when none has them all.
     */
    static String skeletonFor(Mesh mesh) {
        Set<String> joints = new HashSet<>();
        for (int i = 0; i < mesh.skinJointCount(); i++) {
            joints.add(mesh.skinJointName(i));
        }
        if (joints.isEmpty()) {
            return "";
        }
        String found = "";
        for (var entry : AssetLookup.listRefs(SkeletonResource.INSTANCE)) {
            Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, entry.getKey());
            if (skeleton == null || !knowsAll(skeleton, joints)) {
                continue;
            }
            if (AssetLookup.displayName(entry.getKey()).equals(mesh.name())) {
                return entry.getKey();
            }
            if (found.isEmpty()) {
                found = entry.getKey();
            }
        }
        return found;
    }

    private static boolean knowsAll(Skeleton skeleton, Set<String> joints) {
        for (String joint : joints) {
            if (skeleton.indexOf(joint) < 0) {
                return false;
            }
        }
        return true;
    }
}

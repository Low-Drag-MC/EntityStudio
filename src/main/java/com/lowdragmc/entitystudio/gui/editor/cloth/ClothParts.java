package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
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
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The parts of a mesh as the cloth editor names them — a part is a submesh, called by the material the model gave it
 * where the import recorded one — which of them can be cloth, whether two references are one mesh, and what a cloth is
 * previewed on when nobody chose.
 */
public final class ClothParts {

    private ClothParts() {}

    @Nullable
    static Mesh mesh(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? null : AssetLookup.findByRef(MeshResource.INSTANCE, ref);
    }

    /**
     * Whether two references name the same mesh, as the runtime matches a cloth to its renderer (it compares the meshes
     * they resolve to): one picked from the panel's registered folder is spelled {@code built-in(registered:<id>)}, one
     * written in Java the bare id; a path and a name can also be the one mesh.
     */
    static boolean sameMesh(@Nullable String a, @Nullable String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (sameMeshRef(a, b)) {
            return true;
        }
        Mesh ma = mesh(a);
        return ma != null && ma == mesh(b);
    }

    /** {@link #sameMesh} by spelling alone: what needs no library. */
    static boolean sameMeshRef(String a, String b) {
        if (a.equals(b) || RegistryRefs.bareId(a).equals(RegistryRefs.bareId(b))) {
            return true;
        }
        // only a reference in the path form parses; asking about a bare name would wake the path registry for nothing
        if (!a.endsWith(")") || !b.endsWith(")")) {
            return false;
        }
        IResourcePath pa = IResourcePath.parse(a), pb = IResourcePath.parse(b);
        return pa != null && pa.equals(pb);
    }

    /**
     * "Cape · Part 2 · 117 vertices": the material the model gave the part first, the one thing that tells parts apart,
     * so a narrow selector cuts the count rather than the name. What keeps it from being cloth is said after; a part the
     * mesh no longer has is named as missing.
     */
    public static Component label(String meshRef, Mesh mesh, int part) {
        if (part < 0 || part >= mesh.submeshCount()) {
            return Component.translatable("es.cloth.part.missing", part + 1);
        }
        SubMesh submesh = mesh.submesh(part);
        String[] names = PrefabBuilder.slotNames(meshRef, mesh.name());
        int slot = submesh.materialSlot();
        String material = slot >= 0 && slot < names.length ? names[slot] : "";
        Component text = material.isEmpty()
                ? Component.translatable("es.cloth.part", part + 1, submesh.vertexCount())
                : Component.translatable("es.cloth.part.named", material, part + 1, submesh.vertexCount());
        ClothAsset.PartProblem problem = ClothAsset.partProblem(mesh, part);
        return problem == null
                ? text
                : Component.empty()
                        .append(text)
                        .append(Component.translatable(
                                problem == ClothAsset.PartProblem.NOT_SKINNED
                                        ? "es.cloth.part.not_skinned"
                                        : "es.cloth.part.no_triangles"));
    }

    /** The parts of {@code mesh} that can be cloth: weighted to bones, with triangles. */
    static List<Integer> clothParts(Mesh mesh) {
        List<Integer> parts = new ArrayList<>();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (ClothAsset.partProblem(mesh, s) == null) {
                parts.add(s);
            }
        }
        return parts;
    }

    /** Why {@code part} cannot be cloth, as the New Cloth dialog says it; null when it can. */
    @Nullable
    static Component whyNotCloth(Mesh mesh, int part) {
        ClothAsset.PartProblem problem = ClothAsset.partProblem(mesh, part);
        if (problem == null) {
            return null;
        }
        return switch (problem) {
            case MISSING -> Component.translatable("es.cloth.new.why.no_part");
            case NOT_SKINNED -> Component.translatable("es.cloth.new.why.part_not_skinned", part + 1);
            case NO_TRIANGLES -> Component.translatable("es.cloth.new.why.part_empty", part + 1);
        };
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
                if (sameMesh(renderer.meshName(), meshRef)) {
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

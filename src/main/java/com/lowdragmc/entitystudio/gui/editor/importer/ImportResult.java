package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The decoupled asset group produced by one import (design doc 02 §3). The editor commits these into project resources
 * (UUID assignment, prefab generation, texture placement); the importer itself is a pure conversion with no side
 * effects.
 *
 * @param meshMaterials per mesh (by its name), the material name each of the mesh's own slots is filled with, in slot
 *                      order. A mesh's slots are numbered from zero for that mesh alone, as Unity's and Unreal's are:
 *                      a file whose second mesh uses the file's third material gives that mesh one slot, not three
 * @param physics       the physics asset made for the skeleton (the file's own as the importer reads it, or the one
 *                      {@link ImportPhysics} fits), or null
 * @param meshGroups    per mesh (by its name), the node it sits under; a mesh not in it is under none (a format with
 *                      no hierarchy, OBJ, says nothing)
 * @param meshNodes     per mesh (by its name), the name of the node that carries it, as the file's converter finds it: a
 *                      modelling tool shows its author that name, and the mesh's own is often another. Gone once
 *                      meshes are merged or picked
 */
public record ImportResult(
        @Nullable Skeleton skeleton,
        List<Mesh> meshes,
        List<MaterialData> materials,
        List<ImportedTexture> textures,
        List<Clip> clips,
        Map<String, List<String>> meshMaterials,
        List<ImportIssue> issues,
        @Nullable PhysicsAsset physics,
        Map<String, MeshGroup> meshGroups,
        Map<String, String> meshNodes) {
    /** Without the nodes' names. */
    public ImportResult(
            @Nullable Skeleton skeleton,
            List<Mesh> meshes,
            List<MaterialData> materials,
            List<ImportedTexture> textures,
            List<Clip> clips,
            Map<String, List<String>> meshMaterials,
            List<ImportIssue> issues,
            @Nullable PhysicsAsset physics,
            Map<String, MeshGroup> meshGroups) {
        this(skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics, meshGroups, Map.of());
    }

    /** What a file holds, before a physics asset is made for it. */
    public ImportResult(
            @Nullable Skeleton skeleton,
            List<Mesh> meshes,
            List<MaterialData> materials,
            List<ImportedTexture> textures,
            List<Clip> clips,
            Map<String, List<String>> meshMaterials,
            List<ImportIssue> issues) {
        this(skeleton, meshes, materials, textures, clips, meshMaterials, issues, null, Map.of());
    }

    /** An import with any ERROR issue produces no usable assets. */
    public boolean success() {
        return issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
    }

    /** The node the mesh called {@code name} sits under. */
    public MeshGroup groupOf(String name) {
        return meshGroups.getOrDefault(name, MeshGroup.ROOT);
    }

    public ImportResult withPhysics(@Nullable PhysicsAsset physics) {
        return new ImportResult(
                skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics, meshGroups, meshNodes);
    }

    public ImportResult withIssues(List<ImportIssue> issues) {
        return new ImportResult(
                skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics, meshGroups, meshNodes);
    }

    /** With these meshes, each under the name of one there was: what is known of a name stays. */
    public ImportResult withMeshes(List<Mesh> meshes) {
        return new ImportResult(
                skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics, meshGroups, meshNodes);
    }

    public static ImportResult failure(List<ImportIssue> issues) {
        return new ImportResult(null, List.of(), List.of(), List.of(), List.of(), Map.of(), issues);
    }
}

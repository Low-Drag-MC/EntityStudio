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
 * The decoupled asset group produced by one import (design doc 02 §3). The editor commits
 * these into project resources (UUID assignment, prefab generation, texture placement);
 * the importer itself is a pure conversion and produces no side effects.
 *
 * @param meshMaterials per mesh (by its name), the material name each of the mesh's <b>own</b>
 *                      slots is filled with, in slot order. A mesh's slots are numbered from zero
 *                      for that mesh alone, as Unity's and Unreal's are; a file whose second mesh
 *                      uses the file's third material gives that mesh one slot, not three
 * @param physics       the physics asset made for the skeleton — the file's own as the importer reads it, or the one
 *                      {@link ImportPhysics} fits — or null
 */
public record ImportResult(
        @Nullable Skeleton skeleton,
        List<Mesh> meshes,
        List<MaterialData> materials,
        List<ImportedTexture> textures,
        List<Clip> clips,
        Map<String, List<String>> meshMaterials,
        List<ImportIssue> issues,
        @Nullable PhysicsAsset physics) {
    /** What a file holds, before a physics asset is made for it. */
    public ImportResult(
            @Nullable Skeleton skeleton,
            List<Mesh> meshes,
            List<MaterialData> materials,
            List<ImportedTexture> textures,
            List<Clip> clips,
            Map<String, List<String>> meshMaterials,
            List<ImportIssue> issues) {
        this(skeleton, meshes, materials, textures, clips, meshMaterials, issues, null);
    }

    /** An import with any ERROR issue produces no usable assets. */
    public boolean success() {
        return issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
    }

    public ImportResult withPhysics(@Nullable PhysicsAsset physics) {
        return new ImportResult(skeleton, meshes, materials, textures, clips, meshMaterials, issues, physics);
    }

    public static ImportResult failure(List<ImportIssue> issues) {
        return new ImportResult(null, List.of(), List.of(), List.of(), List.of(), Map.of(), issues);
    }
}

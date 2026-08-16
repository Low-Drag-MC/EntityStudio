package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The decoupled asset group produced by one import (design doc 02 §3). The editor commits
 * these into project resources (UUID assignment, prefab generation, texture placement);
 * the importer itself is a pure conversion and produces no side effects.
 */
public record ImportResult(
        @Nullable Skeleton skeleton,
        List<Mesh> meshes,
        List<MaterialData> materials,
        List<ImportedTexture> textures,
        List<Clip> clips,
        List<ImportIssue> issues
) {
    /** An import with any ERROR issue produces no usable assets. */
    public boolean success() {
        return issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
    }

    public static ImportResult failure(List<ImportIssue> issues) {
        return new ImportResult(null, List.of(), List.of(), List.of(), List.of(), issues);
    }
}

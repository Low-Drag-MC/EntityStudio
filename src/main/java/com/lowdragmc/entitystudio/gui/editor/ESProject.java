package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PrefabResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import com.lowdragmc.lowdraglib2.editor.resource.ColorsResource;
import com.lowdragmc.lowdraglib2.editor.resource.Resources;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import lombok.Getter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;

/**
 * The EntityStudio editor project — a <b>prefab document</b>: the object tree
 * ({@link ESObject} hierarchy with components) that this .esproj edits and persists.
 * Assets (meshes, materials, clips, source models) are NOT project data — they live in the
 * global resource library ({@code sources/} + {@code cache/<uuid>/}, see SourceCache) and
 * the prefab's components reference them by name.
 */
public class ESProject implements IProject {
    public static final int VERSION = 1;
    public static final ProjectType TYPE = ProjectType.of(IGuiTexture.EMPTY, "es_project", ".esproj", ESProject::new);

    @Getter
    private final Resources resources;
    /** The prefab document this project edits: a generic object tree with components. */
    @Getter
    private ESObject prefabRoot = new ESObject("Root");

    public ESProject() {
        // TODO(M2 后续): Prefab；(M5) Mask
        this.resources = Resources.of(
                SourceModelResource.INSTANCE,
                SkeletonResource.INSTANCE,
                MeshResource.INSTANCE,
                MaterialResource.INSTANCE,
                ClipResource.INSTANCE,
                BlendSpaceResource.INSTANCE,
                PrefabResource.INSTANCE,
                AnimationBlueprintResource.INSTANCE,
                ColorsResource.INSTANCE
        );
    }

    /** Points the project at an opened prefab's tree (design doc 17). */
    public void setPrefabRoot(ESObject root) {
        this.prefabRoot = root;
    }

    @Override
    public String getVersion() {
        return "%d.0".formatted(VERSION);
    }

    @Override
    public ProjectType getProjectType() {
        return TYPE;
    }

    @Override
    public CompoundTag getMetadata() {
        var meta = IProject.super.getMetadata();
        meta.putInt("version_num", VERSION);
        return meta;
    }

    @Override
    public CompoundTag serializeProject(@NotNull HolderLookup.Provider provider) {
        CompoundTag data = new CompoundTag();
        data.put("prefab", prefabRoot.serialize());
        return data;
    }

    @Override
    public void deserializeProject(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        if (nbt.contains("prefab")) {
            prefabRoot = ESObject.deserialize(nbt.getCompound("prefab"));
        } else {
            prefabRoot = new ESObject("Root");
        }
    }

    @Override
    public void deserializeNBT(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        // version_num is stamped in the metadata from day one; once VERSION moves past 1 the
        // DataFixer chain hooks in here (Photon FXProject pattern, design doc 03 §6)
        deserializeProject(provider, nbt.getCompound("data"));
    }

}

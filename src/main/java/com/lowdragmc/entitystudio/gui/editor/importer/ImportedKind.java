package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of asset one model import produces, and what the editor does with each: the cache folder it is parsed
 * into, the resource type that lists it, and how a value becomes the file that resource type reads. One list for the
 * cache providers, the cache writer and the source panel's drawer, since an import writes in two places: a source's
 * cache and a folder of separate assets.
 */
public enum ImportedKind {
    SKELETON("skeleton"),
    MESH("mesh"),
    MATERIAL("material"),
    ANIMATION("animation"),
    /** Made only when the settings ask; see {@link ImportPhysics}. */
    PHYSICS("physics");

    /** The sub-folder of {@code cache/<uuid>/} this kind is parsed into. */
    public final String folder;

    ImportedKind(String folder) {
        this.folder = folder;
    }

    /** The resource type assets of this kind are listed, opened and dragged as. */
    public Resource<?> resource() {
        return switch (this) {
            case SKELETON -> SkeletonResource.INSTANCE;
            case MESH -> MeshResource.INSTANCE;
            case MATERIAL -> MaterialResource.INSTANCE;
            case ANIMATION -> ClipResource.INSTANCE;
            case PHYSICS -> PhysicsAssetResource.INSTANCE;
        };
    }

    /** {@code .es_animation.nbt} and the like: the resource type's own. */
    public String extension() {
        return resource().getFileExtension();
    }

    /** The heading this kind's assets are listed under. */
    public String titleKey() {
        return switch (this) {
            case SKELETON -> "es.import.kind.skeleton";
            case MESH -> "es.import.kind.mesh";
            case MATERIAL -> "es.import.kind.material";
            case ANIMATION -> "es.import.kind.animation";
            case PHYSICS -> "es.import.kind.physics";
        };
    }

    @Nullable
    public static ImportedKind byFolder(String folder) {
        for (ImportedKind kind : values()) {
            if (kind.folder.equals(folder)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * What an import holds of this kind, by the name each is written under, in conversion order. The skeleton has no
     * name of its own and is written under the source file's, and so is the physics asset made for it.
     */
    public List<String> names(ImportResult result, String baseName) {
        return assets(result, baseName).stream().map(Map.Entry::getKey).toList();
    }

    /** {@link #names} with the assets themselves. */
    public List<Map.Entry<String, Object>> assets(ImportResult result, String baseName) {
        List<Map.Entry<String, Object>> assets = new ArrayList<>();
        switch (this) {
            case SKELETON -> {
                if (result.skeleton() != null) {
                    assets.add(Map.entry(baseName, result.skeleton()));
                }
            }
            case MESH -> result.meshes().forEach(mesh -> assets.add(Map.entry(mesh.name(), mesh)));
            case MATERIAL -> result.materials().forEach(material -> assets.add(Map.entry(material.name(), material)));
            case ANIMATION -> result.clips().forEach(clip -> assets.add(Map.entry(clip.name(), clip)));
            case PHYSICS -> {
                if (result.physics() != null) {
                    assets.add(Map.entry(baseName, result.physics()));
                }
            }
        }
        return assets;
    }

    /** The payload a resource file of this kind carries under {@code data}. */
    public Tag encode(Object asset) {
        return switch (this) {
            case SKELETON -> SkeletonCodec.write((Skeleton) asset);
            case MESH -> MeshCodec.write((Mesh) asset);
            case MATERIAL -> MaterialCodec.write((Material) asset);
            case ANIMATION -> ClipCodec.write((Clip) asset);
            case PHYSICS -> PhysicsAssetCodec.write((PhysicsAsset) asset);
        };
    }

    /** The asset in a resource file's {@code data}. */
    public Object decode(CompoundTag data) {
        return switch (this) {
            case SKELETON -> SkeletonCodec.read(data);
            case MESH -> MeshCodec.read(data);
            case MATERIAL -> MaterialCodec.read(data);
            case ANIMATION -> ClipCodec.read(data);
            case PHYSICS -> PhysicsAssetCodec.read(data);
        };
    }

    /**
     * Writes an asset as a resource file in {@code FileResourceProvider}'s on-disk wrapper, {@code {type, data}}, which
     * every reader in the library takes without knowing who wrote it.
     */
    public void write(File file, Object asset) throws IOException {
        NbtIo.write(wrapped(file, asset), file.toPath());
    }

    /** {@link #write} into a source's cache, which is made again from its file: not waited on to reach the disk. */
    void writeCached(File file, Object asset) throws IOException {
        NbtFiles.writeUnsynced(wrapped(file, asset), file.toPath());
    }

    private CompoundTag wrapped(File file, Object asset) throws IOException {
        if (AssetFile.refusesWrite(file)) {
            throw new IOException("read-only: " + file);
        }
        File parent = file.getParentFile();
        // asked again after mkdirs: a write beside this one may have made it in between
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("cannot create " + parent);
        }
        CompoundTag wrapper = new CompoundTag();
        wrapper.putString("type", resource().getName());
        wrapper.put("data", encode(asset));
        return wrapper;
    }
}

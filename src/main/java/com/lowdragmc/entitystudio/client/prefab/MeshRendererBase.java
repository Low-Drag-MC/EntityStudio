package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawHelper;
import com.lowdragmc.entitystudio.client.render.SkinnedDrawCall;
import com.lowdragmc.entitystudio.client.render.SkinnedMeshBuffers;
import com.lowdragmc.entitystudio.client.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.core.material.AlphaMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Arrays;

/**
 * What the two renderer components share: a mesh reference, an explicit per-slot material
 * assignment, and the draw itself. Only "where does the geometry sit, and is it deformed" differs
 * between them, and that is exactly what subclasses supply.
 *
 * <p>Materials are the only source of truth for rendering (Unity {@code sharedMaterials}
 * semantics): an unassigned slot renders visibly unassigned rather than silently falling back to
 * whatever the mesh file happened to carry.
 */
public abstract class MeshRendererBase extends ESComponent implements IPrefabRenderer {

    private String meshName = "";
    private String[] materials = new String[0];

    @Nullable
    private Mesh resolvedMesh;
    private MaterialData[] resolvedMaterials = new MaterialData[0];
    @Nullable
    private String resolvedFor;
    /** False while an assigned material slot has not resolved yet — keeps the retry alive. */
    private boolean materialsResolved;
    private final AssetRetry retry = new AssetRetry();

    private final CpuSkinner skinner = new CpuSkinner();

    /** How many submeshes have been skinned on the CPU because the GPU path was unavailable. */
    private static int cpuSkinFallbacks;

    public static int cpuSkinFallbackCount() {
        return cpuSkinFallbacks;
    }

    /**
     * The mesh this renderer draws, as an asset <b>reference</b>: a serialized {@code IResourcePath}
     * ({@code file(...)}), or a bare display name in a tree written before that was the case.
     */
    public String meshName() {
        return meshName;
    }

    /** One reference per material slot, in slot order. Unassigned slots are empty strings. */
    public String[] materials() {
        return materials.clone();
    }

    public void setMeshName(String meshName) {
        String value = meshName == null ? "" : meshName;
        if (value.equals(this.meshName)) {
            return;
        }
        this.meshName = value;
        invalidate();
    }

    public void setMaterials(String[] materials) {
        this.materials = materials.clone();
        invalidate();
    }

    /**
     * The resolved mesh, or null while the reference does not resolve.
     *
     * <p>Resolves on demand rather than reporting whatever the last update left behind. The
     * inspector and {@code rebindByName} both ask for the mesh outside of a draw, and a component
     * that has not been drawn yet would otherwise answer null — no material rows, no joint names to
     * bind against.
     */
    @Nullable
    public Mesh mesh() {
        resolve();
        return resolvedMesh;
    }

    /** Drops the resolved mesh/material references; the next update re-resolves. */
    public void invalidate() {
        resolvedFor = null;
        materialsResolved = false;
        retry.reset();
    }

    /**
     * Resolution runs on the update, and on demand from {@link #mesh()} — never only on the draw.
     *
     * <p>Off the draw alone, a component that is not currently being drawn would never resolve —
     * and an inspector with no material rows is the first thing you notice.
     */
    @Override
    public void updateFrame(float partialTicks) {
        resolve();
    }

    protected void resolve() {
        boolean same = meshName.equals(resolvedFor);
        // materialsResolved, not just "the mesh resolved": the library indexes providers on its own
        // schedule, so a material can still be missing on the pass that first finds the mesh — and
        // latching it to null there means an unassigned-looking slot that never repairs itself
        if (same && ((resolvedMesh != null && materialsResolved) || meshName.isEmpty())) {
            return;
        }
        if (same && retry.waiting()) {
            return;   // unresolved: retry, but not on every call
        }
        resolvedFor = meshName;
        resolvedMesh = PrefabAssets.mesh(meshName);
        if (resolvedMesh == null) {
            retry.failed();
            resolvedMaterials = new MaterialData[0];
            return;
        }
        // the materials array tracks the mesh's slot count (padding with unassigned, keeping edits)
        if (materials.length != resolvedMesh.materialSlotCount()) {
            String[] resized = new String[resolvedMesh.materialSlotCount()];
            Arrays.fill(resized, "");
            System.arraycopy(materials, 0, resized, 0, Math.min(materials.length, resized.length));
            materials = resized;
        }
        resolvedMaterials = new MaterialData[materials.length];
        materialsResolved = true;
        for (int slot = 0; slot < materials.length; slot++) {
            if (materials[slot] != null && !materials[slot].isEmpty()) {
                resolvedMaterials[slot] = PrefabAssets.material(materials[slot]);
                if (resolvedMaterials[slot] == null) {
                    materialsResolved = false;
                }
            }
        }
        if (materialsResolved) {
            retry.resolved();
        } else {
            retry.failed();
        }
    }


    // ---- drawing ----

    /**
     * Draws every submesh at {@code matrix}, deforming by {@code palette} when there is one.
     *
     * @param palette null for rigid geometry; otherwise the bone matrices for this mesh, already
     *                refreshed for this frame
     */
    protected void drawMesh(PrefabRenderContext context, Matrix4f matrix, @Nullable SkinPalette palette) {
        Mesh mesh = resolvedMesh;
        if (mesh == null) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.mulPose(matrix);
        PoseStack.Pose pose = poseStack.last();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            MaterialData material = submesh.materialSlot() < resolvedMaterials.length
                    ? resolvedMaterials[submesh.materialSlot()] : null;

            ResourceLocation texture = MissingTextureAtlasSprite.getLocation();
            float r = 1, g = 1, b = 1, a = 1;
            boolean translucent = false;
            if (material != null) {
                if (!material.baseColorTex().isEmpty()) {
                    texture = ESTextureCache.get(material.baseColorTex());
                }
                float[] baseColor = material.baseColor();
                r = baseColor[0];
                g = baseColor[1];
                b = baseColor[2];
                a = baseColor[3];
                translucent = material.alphaMode() == AlphaMode.BLEND;
            }

            boolean skinned = palette != null && submesh.isSkinned();
            var gpuMesh = SkinnedMeshBuffers.get(submesh);
            if (skinned && gpuMesh != null && context.allowInstancing() && InstanceBatcher.isAvailable()) {
                // instanced path: queue it, and the whole crowd goes out in one call per mesh at
                // the end of the entity pass
                StudioProfiler.beginSubmit();
                InstanceBatcher.enqueue(submesh, texture, translucent, pose.pose(), palette,
                        r, g, b, a, context.packedLight(), SkinnedDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                continue;
            }
            if (skinned && gpuMesh != null) {
                StudioProfiler.beginSubmit();
                boolean drawn = SkinnedDrawCall.draw(gpuMesh, palette, pose, texture, r, g, b, a,
                        context.packedLight(), SkinnedDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                if (drawn) {
                    StudioProfiler.countDraw();
                    continue;
                }
            }

            VertexConsumer consumer = context.bufferSource().getBuffer(translucent
                    ? RenderType.entityTranslucentCull(texture)
                    : RenderType.entityCutoutNoCull(texture));
            // the two halves are separated because they are fixed by different work: skinning moves
            // to the vertex shader, re-submission is fixed by uploading the mesh once
            if (skinned) {
                // the GPU path was expected and did not happen: either the shader failed to load or
                // the mesh has no uploaded buffer. Correct, but an order of magnitude slower, and
                // silent — so it is counted, and the editor scenarios assert the count stays zero.
                cpuSkinFallbacks++;
                StudioProfiler.beginSkin();
                skinner.skin(submesh, palette);
                StudioProfiler.endSkin();
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh,
                        skinner.positions(), skinner.normals(), r, g, b, a);
                StudioProfiler.endSubmit();
            } else {
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh, r, g, b, a);
                StudioProfiler.endSubmit();
            }
            StudioProfiler.countDraw();
        }
        poseStack.popPose();
    }

    // ---- inspector / serialization ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(InspectorFields.assetRef("entitystudio.renderer.mesh",
                InspectorFields.AssetKind.MESH,
                () -> meshName,
                name -> {
                    setMeshName(name);
                    // the material rows track the NEW mesh's slot table -> rebuild the inspector
                    InspectorRefresh.request();
                }));
        resolve();   // size the materials array to the current mesh's slots
        for (int slot = 0; slot < materials.length; slot++) {
            int s = slot;
            father.addConfigurators(InspectorFields.assetRef("Material " + s,
                    InspectorFields.AssetKind.MATERIAL,
                    () -> s < materials.length ? materials[s] : "",
                    name -> {
                        if (s < materials.length) {
                            materials[s] = name;
                            invalidate();
                        }
                    }));
        }
    }

    @Override
    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putString("mesh", meshName);
        ListTag list = new ListTag();
        for (String material : materials) {
            list.add(StringTag.valueOf(material == null ? "" : material));
        }
        tag.put("materials", list);
        return tag;
    }

    @Override
    public void deserialize(CompoundTag tag) {
        meshName = tag.getString("mesh");
        ListTag list = tag.getList("materials", Tag.TAG_STRING);
        materials = new String[list.size()];
        for (int i = 0; i < materials.length; i++) {
            materials[i] = list.getString(i);
        }
        invalidate();
    }
}

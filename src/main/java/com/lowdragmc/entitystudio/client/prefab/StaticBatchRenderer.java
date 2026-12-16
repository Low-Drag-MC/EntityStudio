package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What draws one block of a static batch (doc 86): a mesh renderer on an object of no tree, its mesh the block and the
 * rest its parts' key, so the block takes every way a renderer is drawn — instanced, under a shader pack, into its
 * shadow, lit per vertex.
 */
final class StaticBatchRenderer extends MeshRendererComponent {

    private final StaticBatchKey key;
    private final BoundsSettings bounds;

    @Nullable
    private Mesh mesh;

    /** @param key its parts', the light sampling worked out for them: per vertex or at one point */
    StaticBatchRenderer(StaticBatchKey key) {
        this.key = key;
        this.bounds = key.bounds();
        new ESObject("static_batch").addComponent(this);
    }

    void setMesh(@Nullable Mesh mesh) {
        this.mesh = mesh;
    }

    @Nullable
    @Override
    public Mesh mesh() {
        return mesh;
    }

    @Nullable
    @Override
    public Material materialForSlot(int slot) {
        return key.material();
    }

    @Override
    public List<Material> overlaysForSlot(int slot) {
        return key.overlays();
    }

    @Override
    public boolean castsShadow() {
        return key.castShadow();
    }

    @Override
    public LightSampling lightSampling() {
        return key.sampling();
    }

    @Nullable
    @Override
    public float[] customPrimitiveDataForDraw() {
        return key.customData();
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return key.thirdPerson();
    }

    @Override
    public FirstPersonRender firstPersonRender() {
        return key.firstPerson();
    }

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }
}

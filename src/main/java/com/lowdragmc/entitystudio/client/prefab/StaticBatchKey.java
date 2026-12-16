package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Everything a static part is drawn with besides its geometry (doc 86): parts of one key draw alike and may be merged.
 * Materials by identity, as what a renderer resolved them to; the rest by value.
 *
 * @param customData its custom primitive data as drawn, or null for none
 */
record StaticBatchKey(
        Material material,
        List<Material> overlays,
        boolean castShadow,
        LightSampling sampling,
        @Nullable float[] customData,
        ThirdPersonRender thirdPerson,
        FirstPersonRender firstPerson,
        boolean neverCulled,
        boolean neverDistanceCull,
        float maxDrawDistance,
        float minDrawDistance) {

    StaticBatchKey {
        overlays = List.copyOf(overlays);
        customData = customData == null ? null : customData.clone();
    }

    static StaticBatchKey of(
            Material material,
            List<Material> overlays,
            boolean castShadow,
            LightSampling sampling,
            @Nullable float[] customData,
            ThirdPersonRender thirdPerson,
            FirstPersonRender firstPerson,
            BoundsSettings bounds) {
        return new StaticBatchKey(
                material,
                overlays,
                castShadow,
                sampling,
                customData,
                thirdPerson,
                firstPerson,
                bounds.neverCulled,
                bounds.neverDistanceCull,
                bounds.maxDrawDistance,
                bounds.minDrawDistance);
    }

    StaticBatchKey withSampling(LightSampling sampling) {
        return new StaticBatchKey(
                material,
                overlays,
                castShadow,
                sampling,
                customData,
                thirdPerson,
                firstPerson,
                neverCulled,
                neverDistanceCull,
                maxDrawDistance,
                minDrawDistance);
    }

    /** The culling a block of this key is drawn by, as its parts were. */
    BoundsSettings bounds() {
        BoundsSettings settings = new BoundsSettings(maxDrawDistance);
        settings.minDrawDistance = minDrawDistance;
        settings.neverCulled = neverCulled;
        settings.neverDistanceCull = neverDistanceCull;
        return settings;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof StaticBatchKey that) || that.overlays.size() != overlays.size()) {
            return false;
        }
        for (int i = 0; i < overlays.size(); i++) {
            if (overlays.get(i) != that.overlays.get(i)) {
                return false;
            }
        }
        return material == that.material
                && castShadow == that.castShadow
                && sampling == that.sampling
                && Arrays.equals(customData, that.customData)
                && thirdPerson == that.thirdPerson
                && firstPerson == that.firstPerson
                && neverCulled == that.neverCulled
                && neverDistanceCull == that.neverDistanceCull
                && Float.compare(maxDrawDistance, that.maxDrawDistance) == 0
                && Float.compare(minDrawDistance, that.minDrawDistance) == 0;
    }

    @Override
    public int hashCode() {
        int hash = System.identityHashCode(material);
        for (Material overlay : overlays) {
            hash = hash * 31 + System.identityHashCode(overlay);
        }
        hash = hash * 31 + (castShadow ? 1 : 0);
        hash = hash * 31 + sampling.hashCode();
        hash = hash * 31 + Arrays.hashCode(customData);
        hash = hash * 31 + thirdPerson.hashCode();
        hash = hash * 31 + firstPerson.hashCode();
        hash = hash * 31 + (neverCulled ? 1 : 0) + (neverDistanceCull ? 2 : 0);
        hash = hash * 31 + Float.hashCode(maxDrawDistance);
        return hash * 31 + Float.hashCode(minDrawDistance);
    }
}

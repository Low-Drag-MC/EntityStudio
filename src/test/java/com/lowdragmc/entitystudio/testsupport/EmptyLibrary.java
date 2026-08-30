package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A library that answers nothing — enough to be a tree's environment, and a distinct identity per
 * tree.
 *
 * <p>There is no zero-argument way to build a {@link com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance}
 * on purpose: a tree with no library resolves nothing, and the one thing worse than saying so is
 * defaulting to a global one. So every test that needs a tree needs one of these, and three of them
 * had grown copies of the same sixty lines — which is how a stub comes to answer differently in one
 * test than in another for no reason anybody chose.
 *
 * <p>Extend it to answer one thing (see {@code prefabTemplate}); override nothing to answer nothing.
 */
public class EmptyLibrary implements PrefabAssets.Resolver {

    @Nullable
    @Override
    public Mesh mesh(String ref) {
        return null;
    }

    @Nullable
    @Override
    public MaterialData material(String ref) {
        return null;
    }

    @Nullable
    @Override
    public Clip clip(String ref) {
        return null;
    }

    @Nullable
    @Override
    public Skeleton skeleton(String ref) {
        return null;
    }

    @Nullable
    @Override
    public BlendSpace blendSpace(String ref) {
        return null;
    }

    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.animgraph.BlendProfile blendProfile(String ref) {
        return null;
    }

    @Nullable
    @Override
    public CompoundTag blueprintIr(String ref) {
        return null;
    }

    @Nullable
    @Override
    public CompoundTag blueprintEventGraph(String ref) {
        return null;
    }

    @Nullable
    @Override
    public ESObject prefabTemplate(ResourceLocation ref) {
        return null;
    }

    /** A library holding exactly one template, so instantiating it is a real deep copy. */
    public static final class SingleTemplate extends EmptyLibrary {
        private final ResourceLocation ref;
        private final ESObject template;

        public SingleTemplate(ResourceLocation ref, ESObject template) {
            this.ref = ref;
            this.template = template;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation lookup) {
            return this.ref.equals(lookup) ? template : null;
        }
    }
}

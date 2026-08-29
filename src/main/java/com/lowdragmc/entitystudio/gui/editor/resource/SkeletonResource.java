package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Project container for {@link Skeleton} assets (.esskel payloads). Import-only; no add menu. */
public class SkeletonResource extends Resource<Skeleton> {
    public static final SkeletonResource INSTANCE = new SkeletonResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SKELETON;
    }

    @Override
    public String getName() {
        return "es_skeleton";
    }

    @Override
    public Tag serializeResource(Skeleton skeleton, HolderLookup.Provider provider) {
        return SkeletonCodec.write(skeleton);
    }

    @Override
    public Skeleton deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return SkeletonCodec.read(compound);
        }
        return new Skeleton(new Joint[]{new Joint("Root", -1)}, new LocalPose(1));
    }

    @Override
    public ResourceProviderContainer<Skeleton> createResourceProviderContainer(IResourceProvider<Skeleton> provider) {
        return super.createResourceProviderContainer(provider)
                .setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(ESIcons.SKELETON_BG)));
    }
}

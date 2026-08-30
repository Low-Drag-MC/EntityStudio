package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.blendprofile.BlendProfileProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.BlendProfileCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Project container for {@link BlendProfile} assets — Unreal's blend profiles and blend masks, which
 * it keeps <b>on the Skeleton</b> ({@code Skeleton.h:526}) and this project keeps as an asset of
 * their own.
 *
 * <p>The difference is forced, not stylistic: {@code es_skeleton} here is an import product living
 * in {@code cache/&lt;uuid&gt;/}, and {@code SourceCache.ensureParsed} deletes that whole folder and
 * regenerates it whenever the source model or its import settings change. Anything an author wrote
 * in there would disappear at the next re-import with nothing to show for it. So a profile is
 * standalone and names its bones the way every other authored asset here does — by name, resolved
 * against whatever skeleton it is bound to.
 *
 * <p>Standalone also buys the thing it exists for. A layered blend's inline branch filter is
 * per-node; two weapon layers wanting one upper-body mask had to write it out twice, and a change
 * reached one of them.
 */
public class BlendProfileResource extends Resource<BlendProfile> {
    public static final BlendProfileResource INSTANCE = new BlendProfileResource();

    protected BlendProfileResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLEND_PROFILE;
    }

    @Override
    public String getName() {
        return "es_blendprofile";
    }

    @Override
    public Tag serializeResource(BlendProfile value, HolderLookup.Provider provider) {
        return BlendProfileCodec.write(value);
    }

    @Override
    public BlendProfile deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? BlendProfileCodec.read(tag)
                : BlendProfile.empty("empty", BlendProfileMode.BLEND_MASK);
    }

    @Override
    public ResourceProviderContainer<BlendProfile> createResourceProviderContainer(
            IResourceProvider<BlendProfile> provider) {
        return new BlendProfileProviderContainer(provider);
    }
}

package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveAssetContainer;
import com.lowdragmc.entitystudio.runtime.curve.CurveCodec;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The Curve asset: Unreal's {@code UCurveFloat}, as a browsable library resource (doc 52 §4.18.6, doc 53). One float
 * curve, a shape kept to be copied into a curve field (Photon's curve library), with the built-in presets beside the
 * saved ones.
 */
public class CurveResource extends Resource<CurveFloat> {

    public static final CurveResource INSTANCE = new CurveResource();

    protected CurveResource() {}

    /**
     * The built-in shapes ({@link CurvePresets}), read-only: what a curve field copies in, or a copy of one is made
     * from.
     */
    @Override
    public void buildBuiltin(BuiltinResourceProvider<CurveFloat> provider) {
        for (CurvePresets.Preset preset : CurvePresets.ALL) {
            CurveFloat asset = new CurveFloat();
            asset.floatCurve.set(preset.curve().get());
            provider.addResource(preset.name(), asset);
        }
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CURVE;
    }

    @Override
    public String getName() {
        return CurveCodec.TYPE;
    }

    /** Double-click opens the curve in its own tab ({@link CurveAssetContainer}). */
    @Override
    public ResourceProviderContainer<CurveFloat> createResourceProviderContainer(
            IResourceProvider<CurveFloat> provider) {
        return new CurveAssetContainer(provider);
    }

    @Override
    public Tag serializeResource(CurveFloat value, HolderLookup.Provider provider) {
        return CurveCodec.write(value);
    }

    @Override
    public CurveFloat deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? CurveCodec.read(tag) : new CurveFloat();
    }
}

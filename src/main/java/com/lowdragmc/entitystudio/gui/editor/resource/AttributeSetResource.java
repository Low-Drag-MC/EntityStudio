package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.AttributeSetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The attribute set asset — {@code .es_attribute_set.nbt} files.
 *
 * <p>The second of the two routes doc 33 §8 Q2 settled on. Java's
 * ({@link AttributeSets#define}) is for the sets the framework itself reasons about — an execution
 * that deals damage has to know which attribute health <i>is</i>. This one is for a game's own
 * numbers, and is the answer to the loudest complaint about Unreal's version, where an attribute is
 * a C++ member and adding one to a shipped game is a code change.
 *
 * <p>⚠️⚠️ <b>Read = registered.</b> Both ways a set enters the library come through here, and both
 * declare it — so a set saved in this session is grantable without a restart, exactly as a tag table
 * is ({@code TagTableResource} says the same thing at more length, and for the same reason).
 */
public class AttributeSetResource extends Resource<AttributeSetDocument> {

    public static final AttributeSetResource INSTANCE = new AttributeSetResource();

    protected AttributeSetResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ATTRIBUTE_SET;
    }

    @Override
    public String getName() {
        return AttributeSetCodec.TYPE;
    }

    /**
     * <b>The sets registered in Java, offered as built-ins</b> — {@code es:vitals}, {@code es:combat},
     * {@code es:vanilla} and whatever a mod adds.
     *
     * <p>⚠️⚠️ These are the three sitting in an Ability System's field <b>by default</b>, so before
     * this the one field an author is most likely to open first could not offer the values already
     * in it. See {@code EffectResource.buildBuiltin}.
     */
    @Override
    public void buildBuiltin(ResourceInstance<AttributeSetDocument> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>("registered", instance, () -> {
            Map<String, AttributeSetDocument> entries = new LinkedHashMap<>();
            for (AttributeSetDef def : AttributeSets.all()) {
                entries.put(def.id(), AttributeSetDocument.of(def));
            }
            return entries;
        }));
    }

    @Override
    public ResourceProviderContainer<AttributeSetDocument> createResourceProviderContainer(
            IResourceProvider<AttributeSetDocument> provider) {
        return new InputAssetContainer<>(provider, getIcon(), ESIcons.ATTRIBUTE_SET_BG,
                AttributeSetDocument::new, AttributeSetDocument::copy);
    }

    @Override
    public Tag serializeResource(AttributeSetDocument value, HolderLookup.Provider provider) {
        return AttributeSetCodec.write(value.toDef(""));
    }

    @Override
    public AttributeSetDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new AttributeSetDocument();
        }
        return AttributeSetDocument.of(AttributeSetCodec.read("", tag));
    }
}

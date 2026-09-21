package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The gameplay ability asset — {@code .es_ability.nbt} files.
 *
 * <p><b>Deliberately a plain {@link Resource} over {@code CompoundTag}, NOT a {@code GraphResource}</b>
 * — the same choice the Animation Blueprint makes, and now for the same reason. An ability is a
 * <b>document</b>: a graph <i>and</i> the class defaults around it (tags, cost, cooldown). The stock
 * graph editor can only show the graph, so double-clicking one opens {@link AbilityEditorView}'s two
 * panes instead ({@link AbilityResourceProviderContainer}).
 *
 * <p>⚠️ It <i>was</i> a {@code GraphResource} for one commit, with the class defaults as options on
 * the {@code Activate Ability} node. That put an asset's properties on a node an author can delete,
 * and put them somewhere Unreal does not: its are class defaults, shown in a Details panel beside
 * the graph.
 *
 * <p>Keeping the stored value a raw tag also keeps the library lazy — decoding every ability's node
 * graph on each resource refresh would be both slow and pointless.
 *
 * <p>⚠️ As with an effect, the ability's <b>id is the file's name</b>: renaming the asset renames
 * the ability and nothing inside has to be kept in agreement.
 */
public class AbilityResource extends Resource<CompoundTag> {

    public static final AbilityResource INSTANCE = new AbilityResource();

    protected AbilityResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLUEPRINT;
    }

    @Override
    public String getName() {
        return AbilityCodec.TYPE;
    }

    /**
     * <b>The abilities registered in Java, offered as built-ins</b> — {@code GameplayAbilities}.
     *
     * <p>See {@code EffectResource.buildBuiltin}: the two routes belong in one library so that the
     * fields naming them can be the ordinary resource row.
     *
     * <p>⚠️ An ability written in Java <b>has no graph</b> — its body is a {@code GameplayAbility}
     * class — so what lands here is its settings and nothing else. That is what an author needs to
     * see: the tags it owns, the tags it blocks, what it costs. Opening one shows an empty canvas,
     * which is the truth about it.
     */
    @Override
    public void buildBuiltin(ResourceInstance<CompoundTag> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>("registered", instance, () -> {
            Map<String, CompoundTag> entries = new LinkedHashMap<>();
            for (String id : GameplayAbilities.all()) {
                AbilityDef def = GameplayAbilities.def(id);
                if (def != null) {
                    entries.put(id, AbilityCodec.write(def));
                }
            }
            return entries;
        }));
    }

    @Override
    public Tag serializeResource(CompoundTag value, HolderLookup.Provider provider) {
        return value;
    }

    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag : new CompoundTag();
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return new AbilityResourceProviderContainer(provider);
    }
}

package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import net.minecraft.nbt.CompoundTag;

/**
 * NBT form of an {@link AbilityDef} — the {@code data} of an {@code es_ability} asset file.
 *
 * <pre>
 *   graph: &lt;graph model NBT&gt;     (omitted when the ability has no body)
 * </pre>
 *
 * <p>⚠️ <b>The graph is nested under a key rather than being the payload itself.</b> It costs one
 * compound today and buys the thing the ability asset is about to need: the gates — tags, cost,
 * cooldown, instancing — are the ability's, not the graph's, and they sit beside it here. A payload
 * that <i>was</i> the graph would have had to grow a wrapper later, which is a file format change
 * for every ability anybody had made.
 *
 * <p>As with an effect, the ability's <b>id is its file name</b> and is not in the payload.
 */
public final class AbilityCodec {

    public static final String TYPE = "es_ability";
    /** Where the graph model lives inside the payload — read by the resource and the runtime alike. */
    public static final String GRAPH = "graph";

    private AbilityCodec() {
    }

    public static CompoundTag write(AbilityDef ability) {
        CompoundTag tag = new CompoundTag();
        if (ability.hasGraph()) {
            tag.put(GRAPH, ability.graph());
        }
        return tag;
    }

    /** @param id the asset's own name — see the class note */
    public static AbilityDef read(String id, CompoundTag tag) {
        return new AbilityDef(id, tag.getCompound(GRAPH));
    }
}

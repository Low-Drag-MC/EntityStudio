package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;

/**
 * A component this installation has no class for, holding its data untouched.
 *
 * <p>Loading used to drop such a component and its payload, harmless only while nothing writes the tree back. Once the
 * server had trees, a server without some client-side type would save a prefab with that component deleted, data loss
 * with no error; so would a world loaded once without an add-on installed.
 *
 * <p>So an unknown type becomes one of these. It does nothing, draws nothing, ticks nothing, and writes back exactly
 * the bytes it read under the type string it read them under; put the add-on back and the component returns. Not
 * registered in {@link ESComponents}: it is not a type but what stands in for one.
 */
public final class UnknownComponent extends ESComponent {

    private final String actualType;
    private CompoundTag payload = new CompoundTag();

    public UnknownComponent(String actualType) {
        this.actualType = actualType;
    }

    /**
     * The type it stands in for, so a round trip writes the original string back; its own name here would rename the
     * component on save, the same data loss one step later.
     */
    @Override
    public String type() {
        return actualType;
    }

    @Override
    public CompoundTag serialize() {
        return payload.copy();
    }

    @Override
    public void deserialize(CompoundTag tag) {
        payload = tag.copy();
        // a server's stand-in for a client-only kind holds the client's slot, and says on and off as it does
        readSwitches(tag);
    }
}

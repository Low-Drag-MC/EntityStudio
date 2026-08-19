package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;

/**
 * A component this installation has no class for, holding its data untouched.
 *
 * <p>Loading used to drop such a component <b>and discard its payload</b>, which is only harmless
 * while nothing ever writes the tree back. It stopped being harmless the moment the server got
 * trees: a server without some client-side type would read a prefab, keep everything it understood,
 * and save a file with that component deleted — data loss with no error, on a path nobody would
 * think to test. The same applies to a world loaded once without an add-on installed.
 *
 * <p>So an unknown type becomes one of these instead. It does nothing, draws nothing, ticks nothing,
 * and writes back exactly the bytes it read, under exactly the type string it read them under. Put
 * the add-on back and the component returns.
 *
 * <p>It is deliberately not registered in {@link ESComponents}: it is not a type, it is what stands
 * in for one.
 */
public final class UnknownComponent extends ESComponent {

    private final String actualType;
    private CompoundTag payload = new CompoundTag();

    public UnknownComponent(String actualType) {
        this.actualType = actualType;
    }

    /**
     * The type it is standing in for — so a round trip writes the original string back.
     *
     * <p>Reporting its own name here would rename the component on save, which is the same data loss
     * one step later.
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
    }
}

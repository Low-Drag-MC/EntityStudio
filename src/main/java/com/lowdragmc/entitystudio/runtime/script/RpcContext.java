package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a script's rpc entry is entered with — the {@link ScriptContext#extra(Class) extra} of that run.
 *
 * @param kind   which kind of call this is
 * @param values the call's arguments, in the order the entry declares them; empty for an entry that
 *               declares none, which carries nothing
 * @param sender for a server call that came over the wire, the player who sent it; null otherwise
 * @param local  whether the call never left this machine
 */
public record RpcContext(RpcKind kind, Object[] values, @Nullable Entity sender, boolean local) {

    /** The nth argument, or null past the end — a graph and a wire can disagree by a reload. */
    @Nullable
    public Object value(int index) {
        return index >= 0 && index < values.length ? values[index] : null;
    }
}

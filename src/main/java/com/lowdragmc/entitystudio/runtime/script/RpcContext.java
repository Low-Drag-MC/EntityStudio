package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a script's rpc entry is entered with — the {@link ScriptContext#extra(Class) extra} of that run.
 *
 * @param kind   which kind of call this is
 * @param values the call's arguments, in the order the entry declares them. An entry that declares
 *               none has the one compound the call was always made with — see {@link #args()}
 * @param sender for a server call that came over the wire, the player who sent it; null otherwise
 * @param local  whether the call never left this machine
 */
public record RpcContext(RpcKind kind, Object[] values, @Nullable Entity sender, boolean local) {

    /**
     * The undeclared call's one compound — what every rpc carried before an entry could declare its
     * parameters, and what one that declares none still carries. Empty for a typed call, whose
     * values are in {@link #values()} under the names the entry gave them.
     */
    public CompoundTag args() {
        return values.length > 0 && values[0] instanceof CompoundTag tag ? tag : new CompoundTag();
    }

    /** The nth argument, or null past the end — a graph and a wire can disagree by a reload. */
    @Nullable
    public Object value(int index) {
        return index >= 0 && index < values.length ? values[index] : null;
    }
}

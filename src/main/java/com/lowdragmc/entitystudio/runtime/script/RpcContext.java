package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a script's rpc entry is entered with — the {@link ScriptContext#extra(Class) extra} of that run.
 *
 * @param kind   which kind of call this is
 * @param args   the compound the caller built; a blueprint call carries its arguments as one
 *               compound rather than as typed pins (doc 24 §9)
 * @param sender for a server call that came over the wire, the player who sent it; null otherwise
 * @param local  whether the call never left this machine
 */
public record RpcContext(RpcKind kind, CompoundTag args, @Nullable Entity sender, boolean local) {
}

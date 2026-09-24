package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Who attacked, and as what</b> — the half of a {@link Hit} that is the attack's rather than the
 * meeting's (doc 41 §7.4), fixed when the attack starts and the same for every hit it produces.
 *
 * @param attacker          whose attack; null for a tree riding nothing, which produces no hits in practice
 * @param attackerTree      its tree, for a handler that wants a component or a variable
 * @param name              the attack's name — a window's Name, {@code Light}, {@code Heavy}; what
 *                          {@code On Hit} filters on
 * @param windowId          which activation — one id from a window's begin to its end
 * @param montageInstanceId which montage play produced it, or {@code 0}
 * @param actions           what a hit does once it has landed ({@link AttackActions})
 * @param authority         whether this was decided where it may count — the server. A client's own
 *                          sweep produces hits too, marked false, for what it may do on its own: a
 *                          spark, a sound, a frame of hit-stop (doc 32 §3.5)
 */
public record AttackInfo(@Nullable Entity attacker, @Nullable PrefabInstance attackerTree, String name,
                         int windowId, int montageInstanceId, AttackActions actions, boolean authority) {

    public AttackInfo {
        name = name == null ? "" : name;
        actions = actions == null ? new AttackActions() : actions;
    }
}

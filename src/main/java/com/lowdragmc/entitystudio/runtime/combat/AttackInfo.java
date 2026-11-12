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
 *                          {@code On Hit} filters on. Empty for a vanilla hit
 * @param windowId          which activation — one id from a window's begin to its end
 * @param montageInstanceId which montage play produced it, or {@code 0}
 * @param actions           what a hit does once it has landed ({@link AttackActions})
 * @param authority         whether this was decided where it may count — the server. A client's own
 *                          sweep produces hits too, marked false, for what it may do on its own: a
 *                          spark, a sound, a frame of hit-stop (doc 32 §3.5)
 * @param causer            what struck — the arrow, for a vanilla projectile; the attacker for a swing.
 *                          Unreal's {@code DamageCauser}
 * @param vanilla           whether Minecraft's own aiming produced it — an arrow, a snowball, a player's
 *                          swing — rather than an attack of ours (doc 41 §6.3)
 * @param hitsAllies        whether the attack was told to strike its attacker's teammates too — its Hit Allies: the
 *                          damage its hits deal gets through to a teammate ({@code TeamDamageGate}, doc 52 §4.19.20)
 */
public record AttackInfo(
        @Nullable Entity attacker,
        @Nullable PrefabInstance attackerTree,
        String name,
        int windowId,
        int montageInstanceId,
        AttackActions actions,
        boolean authority,
        @Nullable Entity causer,
        boolean vanilla,
        boolean hitsAllies) {

    public AttackInfo {
        name = name == null ? "" : name;
        actions = actions == null ? new AttackActions() : actions;
    }

    /** An attack of ours: struck by the attacker itself. */
    public AttackInfo(
            @Nullable Entity attacker,
            @Nullable PrefabInstance attackerTree,
            String name,
            int windowId,
            int montageInstanceId,
            AttackActions actions,
            boolean authority) {
        this(attacker, attackerTree, name, windowId, montageInstanceId, actions, authority, false);
    }

    /** An attack of ours, saying whether it strikes allies too. */
    public AttackInfo(
            @Nullable Entity attacker,
            @Nullable PrefabInstance attackerTree,
            String name,
            int windowId,
            int montageInstanceId,
            AttackActions actions,
            boolean authority,
            boolean hitsAllies) {
        this(
                attacker,
                attackerTree,
                name,
                windowId,
                montageInstanceId,
                actions,
                authority,
                attacker,
                false,
                hitsAllies);
    }

    /**
     * What Minecraft's own aiming did: {@code attacker} is responsible, {@code causer} struck — the same
     * entity for a swing. No window, no actions; decided where {@code causer} is.
     */
    public static AttackInfo vanilla(@Nullable Entity attacker, Entity causer) {
        return new AttackInfo(
                attacker, null, "", 0, 0, new AttackActions(), !causer.level().isClientSide(), causer, true, false);
    }
}

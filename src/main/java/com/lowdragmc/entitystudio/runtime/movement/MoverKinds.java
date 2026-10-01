package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffectType;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;

/**
 * <b>The movement registries a script picks a kind from</b> — a modifier ({@code Queue Movement Modifier}) and an
 * instant effect ({@code Queue Instant Movement Effect}): the kind searched on the node, its {@code @ScriptProperty}
 * settings the pins ({@link KindExpansion}). A kind a mod registers in either is on the node with no edit here.
 */
public final class MoverKinds {

    private MoverKinds() {
    }

    /** From common setup, both sides. */
    public static void register() {
        KindExpansion.register(MovementModifier.class, MovementModifiers::ids, id -> {
            MovementModifierType<?> type = MovementModifiers.byId(id);
            return type == null ? null : type::create;
        });
        KindExpansion.register(InstantMoveEffect.class, InstantMoveEffects::ids, id -> {
            InstantMoveEffectType<?> type = InstantMoveEffects.byId(id);
            return type == null ? null : type::create;
        });
    }
}

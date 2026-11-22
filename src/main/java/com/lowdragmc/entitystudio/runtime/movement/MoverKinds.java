package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffectType;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;

/**
 * The movement registries a script picks a kind from: a modifier ({@code Queue Movement Modifier}) and an instant
 * effect ({@code Queue Instant Movement Effect}). The kind is searched on the node and its {@code @ScriptProperty}
 * settings become the pins ({@link KindExpansion}); a kind a mod registers appears with no edit here.
 */
public final class MoverKinds {

    private MoverKinds() {}

    /** From common setup, both sides. */
    public static void register() {
        KindExpansion.register(MovementModifier.class, MovementModifiers::ids, id -> {
            MovementModifierType<?> type = MovementModifiers.isInternal(id) ? null : MovementModifiers.byId(id);
            return type == null ? null : type::create;
        });
        KindExpansion.register(InstantMoveEffect.class, InstantMoveEffects::ids, id -> {
            InstantMoveEffectType<?> type = InstantMoveEffects.byId(id);
            return type == null ? null : type::create;
        });
    }
}

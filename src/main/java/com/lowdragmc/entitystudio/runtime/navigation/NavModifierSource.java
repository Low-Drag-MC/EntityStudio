package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * <b>Something whose navigation modifier goes where it goes</b> (doc 60 §3.1) — a {@code nav_modifier} on a body, a
 * dynamic obstacle: asked every tick by its level's navigation ({@link NavigationSystem#addModifierSource}), which
 * builds again what its box moved off and onto. Unreal refreshes a modifier whenever its actor moves.
 */
public interface NavModifierSource {

    /** Its modifier now, or null for none. */
    @Nullable
    NavModifier modifier();

    /** False once it is gone: its modifier is taken away, and it is asked no more. */
    boolean isValid();

    /** {@code modifier} as {@code body}'s, while {@code running} says so and the body is in the level it is in now. */
    static NavModifierSource of(Entity body, BooleanSupplier running, Supplier<NavModifier> modifier) {
        Level level = body.level();
        return new NavModifierSource() {
            @Nullable
            @Override
            public NavModifier modifier() {
                return modifier.get();
            }

            @Override
            public boolean isValid() {
                return running.getAsBoolean() && !body.isRemoved() && body.level() == level;
            }
        };
    }
}

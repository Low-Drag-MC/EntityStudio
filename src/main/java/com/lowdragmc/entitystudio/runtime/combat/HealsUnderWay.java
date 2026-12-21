package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * The effect whose heal is being given right now, for whoever hears Minecraft's heal to ask whose it is: Minecraft's
 * own heal carries no healer. Set by every way an effect heals a living body — through its ability system, or parked
 * on a body without one — and only while it does.
 *
 * <p>Per thread: in a single player game the client's copy of a body may heal while the server's does. What was under
 * way before is put back after, so a heal heard while another is under way still names the right healer.
 */
public final class HealsUnderWay {

    /** A heal under way: the body it heals and the effect healing it. */
    private record UnderWay(LivingEntity body, EffectSpec spec) {}

    private static final ThreadLocal<UnderWay> CURRENT = new ThreadLocal<>();

    private HealsUnderWay() {}

    /** Heals {@code body} by {@code amount} as {@code spec}'s heal. */
    public static void heal(LivingEntity body, float amount, EffectSpec spec) {
        UnderWay before = CURRENT.get();
        CURRENT.set(new UnderWay(body, spec));
        try {
            body.heal(amount);
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }

    /**
     * The effect whose heal of {@code body} is under way on this thread, or null — null too for another body's heal
     * heard inside it, which is not that effect's.
     */
    @Nullable
    public static EffectSpec of(Entity body) {
        UnderWay now = CURRENT.get();
        return now != null && now.body() == body ? now.spec() : null;
    }
}

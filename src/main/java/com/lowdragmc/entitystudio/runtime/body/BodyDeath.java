package com.lowdragmc.entitystudio.runtime.body;

import net.minecraft.world.damagesource.DamageSource;

/**
 * <b>A component that has a say in its body's death</b> (doc 52 §4.18.7). Unreal has no death of its own — each project
 * writes one, as Lyra's {@code ULyraHealthComponent} does — and this is the framework's: every component on a dying body that
 * implements it is told, the framework's own and any other mod's alike ({@link BodyDeaths}).
 *
 * <p>The ability system marks the body dead and tells its abilities; an AI controller lets the body go.
 */
public interface BodyDeath {

    /**
     * When a part hears of the death: what reacts to it first, then what lets the body go — so a death ability, or a tree
     * waiting on the death, has heard it before the controller steering the body lets go, whatever order the prefab puts
     * them in (Lyra's controller lets go once the death has finished).
     */
    enum Phase {
        REACT,
        LET_GO
    }

    /** The body this is on has died — on the server, once nothing has refused the death. */
    default void onBodyDied(DamageSource source) {
    }

    /** When this hears of the death. */
    default Phase deathPhase() {
        return Phase.REACT;
    }

    /**
     * Whether the body must stay in the world a while longer, dead — a death animation still playing. Asked each tick from
     * when Minecraft would take the body away, until nothing says so or {@link BodyDeaths#MAX_HOLD_TICKS} have passed.
     */
    default boolean holdsBody() {
        return false;
    }
}

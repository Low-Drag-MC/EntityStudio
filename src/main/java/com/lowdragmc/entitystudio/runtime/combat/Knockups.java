package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * A body thrown straight up and landing where it rose from — what an effect's knock-up component asks for, on
 * one of our bodies and a vanilla mob alike ({@link TemporaryMovers} lends the mob a mover for the flight).
 *
 * <p>A {@link JumpToMove} rather than an impulse: a path, so the height is the one the author typed whatever the body's
 * gravity, weight or air friction, and the flight lasts exactly {@link #flightSeconds} — what the built-in knock-up's
 * airborne state is timed by.
 */
public final class Knockups {

    /** Minecraft's fall, 0.08 blocks a tick each tick, in seconds: the arc is timed as a thrown body would fall. */
    private static final float GRAVITY = 32f;

    private Knockups() {}

    /**
     * Whether Minecraft keeps {@code body} out of harm's way — its Invulnerable flag, a creative or spectating player —
     * and so out of an effect's shove or throw as well. Minecraft's own shove comes inside the {@code hurt()} that
     * refuses such a body; an effect's moves it with no {@code hurt()} at all, so it has to ask.
     */
    public static boolean keptFromHarm(Entity body) {
        return body.isInvulnerable() || body instanceof Player player && player.getAbilities().invulnerable;
    }

    /** How long a throw of {@code height} blocks is in the air — up and down again under Minecraft's gravity. */
    public static float flightSeconds(float height) {
        return height > 0f ? 2f * (float) Math.sqrt(2f * height / GRAVITY) : 0f;
    }

    /**
     * Throws {@code body} up {@code height} blocks. The server's: a client's guess would be undone by the next correction.
     *
     * @return whether a throw started
     */
    public static boolean launch(Entity body, float height) {
        if (!(height > 0f) || body.level() == null || body.level().isClientSide()) {
            return false;
        }
        return TemporaryMovers.start(body, JumpToMove.of(0f, height, flightSeconds(height)));
    }
}

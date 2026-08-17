package com.lowdragmc.entitystudio.core.movement;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The modes one kind of mover can be in.
 *
 * <p>Per mover-kind rather than global: a dragon knowing how to glide should not mean a zombie does.
 * A subclass builds its own table and adds to it, which is the whole extension story — no id
 * budget, no central switch, and no edit to this package.
 *
 * <p>Addressed by string id, never by index: a registration-order index would differ between client
 * and server whenever mods load in a different order, and the failure would be an entity silently
 * simulating as something else.
 */
public final class ModeTable {

    private final Map<String, MovementMode> modes = new LinkedHashMap<>();
    private String startingMode = MovementModes.FALLING;

    public ModeTable put(MovementMode mode) {
        modes.put(mode.id(), mode);
        return this;
    }

    /** Replaces one id's implementation, keeping every transition that names it. */
    public ModeTable replace(String id, MovementMode mode) {
        modes.put(id, mode);
        return this;
    }

    public ModeTable starting(String id) {
        startingMode = id;
        return this;
    }

    /**
     * Where a fresh mover begins.
     *
     * <p>Falls back to the first mode registered when the named one is not in this table. The
     * default is {@code es:falling}, which is right for anything with legs and wrong for everything
     * else, so a table that forgets {@link #starting} would otherwise point at a mode it does not
     * have — and a mover pointing at a mode it does not have does not move, does not throw and does
     * not log. That was survivable while only the character level built tables; it stopped being so
     * when the level below opened {@code buildModes} to movers with no floor.
     */
    public String startingMode() {
        if (modes.containsKey(startingMode)) {
            return startingMode;
        }
        return modes.isEmpty() ? MovementModes.NONE : modes.keySet().iterator().next();
    }

    /**
     * @return the mode, or null when nothing registered that id — which the solver treats as "stay
     *         where you are" rather than throwing, because a mount referring to a mode this
     *         installation does not have should degrade, not crash the tick
     */
    public MovementMode get(String id) {
        return modes.get(id);
    }

    public boolean has(String id) {
        return modes.containsKey(id);
    }

    public Iterable<String> ids() {
        return modes.keySet();
    }

    public int size() {
        return modes.size();
    }
}

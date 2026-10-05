package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>Something a body can or cannot do</b>, as navigation asks it — swim, climb, open a door (doc 50 §5.10). Ground
 * that needs one ({@link NavArea#requires}) is ground a body without it is never sent onto, whatever filter its move
 * is asked with: a hard limit of the body, as Unreal's navigation data per kind of agent is; what a body prefers is its
 * filter's business. Registered with {@link NavCapabilities}; the built-in ones are what a nav mover's ticks say.
 */
public final class NavCapability {

    private final String id;
    private final int bit;

    NavCapability(String id, int bit) {
        this.id = id;
        this.bit = bit;
    }

    /** The registry id, {@code namespace:path} — {@code entitystudio:swim}. */
    public String id() {
        return id;
    }

    /** Its bit in an agent's {@link NavAgent#capabilities}. */
    public int bit() {
        return bit;
    }

    /** The lang key of its display name: {@code es.nav_capability.<namespace>.<path>}. */
    public String langKey() {
        return "es.nav_capability." + id.replace(':', '.');
    }

    @Override
    public String toString() {
        return id;
    }
}

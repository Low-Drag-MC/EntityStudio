package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of {@link NavCapability}s (doc 50 §5.10): the built-in six — what a nav mover's ticks say, and the bits
 * {@link NavAgent} has always had — then whatever an add-on registers from common setup, a bit each, 32 at most. Ground
 * an add-on adds can then need its own capability ({@link NavArea.Builder#requires}).
 *
 * <p>Registering an id twice gives back the first; there is no unregistering — a bit stands for one capability for as
 * long as the game runs.
 */
public final class NavCapabilities {

    private static final Map<String, NavCapability> BY_ID = new ConcurrentHashMap<>();
    private static final List<NavCapability> ORDERED = new CopyOnWriteArrayList<>();

    /** Opens a door a hand can open — not an iron one. With {@link #PASS_DOORS}, as vanilla's {@code canOpenDoors}. */
    public static final NavCapability OPEN_DOORS = register("entitystudio:open_doors");
    /** Opens a fence gate. */
    public static final NavCapability OPEN_GATES = register("entitystudio:open_gates");
    /** Walks through a door that is open. Vanilla's {@code canPassDoors}, on by default there too. */
    public static final NavCapability PASS_DOORS = register("entitystudio:pass_doors");
    /** Swims across deep water, at its surface. */
    public static final NavCapability SWIM = register("entitystudio:swim");
    /** Climbs ladders, vines and scaffolding. */
    public static final NavCapability CLIMB = register("entitystudio:climb");
    /** Walks along the bottom of water too deep to keep its head out. */
    public static final NavCapability WALK_UNDERWATER = register("entitystudio:walk_underwater");
    /**
     * Flies: while its mover flies, its ways are through the air, not on the ground (doc 59) — on the ground while it
     * walks, as Unreal's navigation goes by how the body moves now; when it takes off or lands is its game's to say.
     */
    public static final NavCapability FLY = register("entitystudio:fly");
    /** Dives: while its mover swims, its ways are through the water, up and down as much as along (doc 59 §11). */
    public static final NavCapability DIVE = register("entitystudio:dive");

    private NavCapabilities() {
    }

    /**
     * Registers a capability, or gives back the one already under {@code id}.
     *
     * @throws IllegalArgumentException for an id that is not {@code namespace:path}
     * @throws IllegalStateException    past the 32nd — an agent's capabilities are an {@code int}
     */
    public static synchronized NavCapability register(String id) {
        NavCapability existing = BY_ID.get(id);
        if (existing != null) {
            return existing;
        }
        if (!NavIds.valid(id)) {
            throw new IllegalArgumentException("navigation capability '" + id + "': not a namespace:path id");
        }
        if (ORDERED.size() >= Integer.SIZE) {
            throw new IllegalStateException("navigation capability '" + id + "': there are " + Integer.SIZE
                    + " already, the most an agent can have");
        }
        NavCapability capability = new NavCapability(id, ORDERED.size());
        ORDERED.add(capability);
        BY_ID.put(id, capability);
        return capability;
    }

    @Nullable
    public static NavCapability byId(String id) {
        return BY_ID.get(id);
    }

    /** Every capability, in registration order — the built-in ones first. */
    public static Collection<NavCapability> all() {
        return Collections.unmodifiableList(ORDERED);
    }

    /** The bits of {@code capabilities}, for {@link NavAgent#capabilities} or {@link NavArea#requires}. */
    public static int bits(NavCapability... capabilities) {
        int bits = 0;
        for (NavCapability capability : capabilities) {
            bits |= 1 << capability.bit();
        }
        return bits;
    }
}

package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/**
 * Whatever is currently holding the controls of an entity, as far as a mover needs to know about it.
 *
 * <p><b>Why the dependency is inverted.</b> A mover has to ask "is somebody driving this?" before it
 * simulates a tick, because a driver decides <i>how many times</i> the mover runs and not merely what
 * it runs with — a burst of three arrived inputs is three ticks, or the two ends stop agreeing about
 * how much time passed. But movement must not know what a possession, a player controller or an AI
 * is; those are gameplay, and they are the layer that changes. So movement declares the hole and the
 * gameplay side fills it, exactly as {@code core} does with {@code EventGraphRunner}.
 *
 * <p>A list rather than one slot: possession and a player controller are different answers to the
 * same question and will exist at once. The first one that claims the entity wins, and the order is
 * registration order — which is deliberate rather than clever, because "who is in charge" being
 * decided by load order would be worse than by a rule somebody wrote down.
 */
public final class MoveDrivers {

    /** Takes over one tick of a mover, or declines. */
    @FunctionalInterface
    public interface Driver {
        /**
         * @return true when this driver has simulated the mover for this tick — including having
         * decided to simulate it zero times, which is a real answer while it waits for input.
         * False means "not mine", and the next driver, or the mover itself, gets the tick.
         */
        boolean drive(Entity entity, MovementComponent mover);
    }

    private static final List<Driver> DRIVERS = new ArrayList<>(2);

    private MoveDrivers() {
    }

    public static int count() { return DRIVERS.size(); }

    public static void register(Driver driver) {
        DRIVERS.add(driver);
    }

    /** @return true when something drove the mover, so the caller must not tick it again. */
    public static boolean drive(Entity entity, MovementComponent mover) {
        // indexed: this runs for every mover every tick, and the list has one or two entries
        for (int i = 0; i < DRIVERS.size(); i++) {
            if (DRIVERS.get(i).drive(entity, mover)) {
                return true;
            }
        }
        return false;
    }
}

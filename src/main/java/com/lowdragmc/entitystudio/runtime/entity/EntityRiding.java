package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Who rides whom, told to whoever listens (doc 90 §7): a passenger getting on or off, an entity getting on or off
 * something, the one driving changing. Any entity, a vanilla boat or horse too.
 *
 * <p>Seen, not hooked: vanilla's {@code EntityMountEvent} is posted before it is known whether the mount succeeds, a
 * client's riding arrives as a whole new passenger list, and a passenger list is replaced, never edited, on every
 * change. So a watched entity is looked at once a level tick, after every entity has ticked, on each side, and told
 * what differs from what it was last told: within a tick of the change, and a passenger that got on and off within
 * one tick is not told at all. A listener joining one with a change still untold has it told then, to those already
 * listening, so every listener starts from how it rides as it joins.
 *
 * @implNote Unreal's nearest is a pawn's {@code ReceiveControllerChangedDelegate} — ES has no possession: a controller
 *     travels with its body, and the only thing that changes who drives an entity is someone getting on it.
 */
public final class EntityRiding {

    private EntityRiding() {}

    /** One entity riding another — the same pair whichever side of it is listened to. */
    public record Passenger(Entity vehicle, Entity passenger) {}

    /** One entity riding another, told to the rider. */
    public record Riding(Entity rider, Entity vehicle) {}

    /** The entity driving {@code vehicle} changed: either may be null — nobody drove it, nobody does. */
    public record DriverChanged(Entity vehicle, @Nullable Entity previous, @Nullable Entity current) {}

    /**
     * Something got on this entity. One that was already riding it when the script started is told once, right
     * after Begin Play.
     */
    public static final ESEvent<Entity, Passenger> ON_PASSENGER_ADDED = passengerEvent(
                    "es:entity/passenger_added", "es.event.entity.passenger_added")
            .subscriber((vehicle, listener) -> Body.of(vehicle).onPassengerAdded(listener::accept))
            .replay(
                    vehicle -> {
                        List<Entity> riders = vehicle.getPassengers();
                        List<Passenger> open = new ArrayList<>(riders.size());
                        for (Entity rider : riders) {
                            open.add(new Passenger(vehicle, rider));
                        }
                        return open;
                    },
                    (vehicle, told) -> {
                        Seen seen = toldOf(vehicle);
                        return seen != null
                                ? seen.passengers.contains(told.passenger())
                                : told.passenger().getVehicle() == vehicle;
                    })
            .build();

    /** Something got off this entity: dismounted, thrown off, removed. */
    public static final ESEvent<Entity, Passenger> ON_PASSENGER_REMOVED = passengerEvent(
                    "es:entity/passenger_removed", "es.event.entity.passenger_removed")
            .subscriber((vehicle, listener) -> Body.of(vehicle).onPassengerRemoved(listener::accept))
            .closes(ON_PASSENGER_ADDED)
            .build();

    /**
     * This entity got on something. If it was already riding when the script started, that is told once, right after
     * Begin Play.
     */
    public static final ESEvent<Entity, Riding> ON_STARTED_RIDING = ridingEvent(
                    "es:entity/started_riding", "es.event.entity.started_riding")
            .subscriber((rider, listener) -> Body.of(rider).onStartedRiding(listener::accept))
            .replay(
                    rider -> {
                        Entity vehicle = rider.getVehicle();
                        return vehicle == null ? List.of() : List.of(new Riding(rider, vehicle));
                    },
                    (rider, told) -> {
                        Seen seen = toldOf(rider);
                        return (seen != null ? seen.vehicle : rider.getVehicle()) == told.vehicle();
                    })
            .build();

    /** This entity got off what it rode: dismounted, thrown off, the vehicle removed. */
    public static final ESEvent<Entity, Riding> ON_STOPPED_RIDING = ridingEvent(
                    "es:entity/stopped_riding", "es.event.entity.stopped_riding")
            .subscriber((rider, listener) -> Body.of(rider).onStoppedRiding(listener::accept))
            .closes(ON_STARTED_RIDING)
            .build();

    /**
     * The entity driving this one changed: someone took the reins, got off, or another passenger became the driver.
     * Who drives is the entity's own rule ({@code getControllingPassenger}): a saddled horse's player, a boat's first
     * passenger. If someone was already driving when the script started, that is told once, right after Begin Play,
     * from nobody.
     */
    public static final ESEvent<Entity, DriverChanged> ON_DRIVER_CHANGED = ESEvent.builder(
                    "es:entity/driver_changed", "es.event.entity.driver_changed", Entity.class, DriverChanged.class)
            .docs("es.event.entity.driver_changed")
            .category("es.event.category.riding")
            .providedBy("es.event.provider.entity")
            .side(ESEvent.Side.BOTH)
            .subscriber((vehicle, listener) -> Body.of(vehicle).onDriverChanged(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("vehicle", Entity.class, "es.event.param.vehicle", DriverChanged::vehicle)
            .param("previous", Entity.class, "es.event.param.previous_driver", DriverChanged::previous)
            .param("current", Entity.class, "es.event.param.driver", DriverChanged::current)
            .replay(
                    vehicle -> {
                        Entity driver = vehicle.getControllingPassenger();
                        return driver == null ? List.of() : List.of(new DriverChanged(vehicle, null, driver));
                    },
                    (vehicle, told) -> {
                        Seen seen = toldOf(vehicle);
                        return (seen != null ? seen.driver : vehicle.getControllingPassenger()) == told.current();
                    })
            .build();

    private static ESEvent.Builder<Entity, Passenger> passengerEvent(String id, String key) {
        return ESEvent.builder(id, key, Entity.class, Passenger.class)
                .docs(key)
                .category("es.event.category.riding")
                .providedBy("es.event.provider.entity")
                .side(ESEvent.Side.BOTH)
                .locator(ESEventLocators.hostEntity())
                .param("vehicle", Entity.class, "es.event.param.vehicle", Passenger::vehicle)
                .param("passenger", Entity.class, "es.event.param.passenger", Passenger::passenger);
    }

    private static ESEvent.Builder<Entity, Riding> ridingEvent(String id, String key) {
        return ESEvent.builder(id, key, Entity.class, Riding.class)
                .docs(key)
                .category("es.event.category.riding")
                .providedBy("es.event.provider.entity")
                .side(ESEvent.Side.BOTH)
                .locator(ESEventLocators.hostEntity())
                .param("rider", Entity.class, "es.event.param.rider", Riding::rider)
                .param("vehicle", Entity.class, "es.event.param.vehicle", Riding::vehicle);
    }

    // ---- watching ----

    /** What a watched entity's listeners were last told of. */
    private static final class Seen {
        List<Entity> passengers;

        @Nullable
        Entity vehicle;

        @Nullable
        Entity driver;

        Seen(Entity entity) {
            passengers = entity.getPassengers();
            vehicle = entity.getVehicle();
            driver = entity.getControllingPassenger();
        }

        boolean differs(Entity entity) {
            return entity.getPassengers() != passengers
                    || entity.getVehicle() != vehicle
                    || entity.getControllingPassenger() != driver;
        }
    }

    /**
     * How {@code entity} rides as its listeners were last told; null when it is not watched. A replay still owed after
     * Begin Play is judged by it, not by how it rides now: the tick tells an end only of what it told, so one got off
     * since the script subscribed would otherwise be told off without on, and one off and on again told neither.
     */
    @Nullable
    private static Seen toldOf(Entity entity) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(entity.level());
        Watch watch = runtime == null ? null : runtime.riding;
        return watch == null ? null : watch.seen.get(entity);
    }

    /** One level's watched entities. Held by its {@link ESLevelRuntime}, made on the first. */
    static final class Watch {
        private final Reference2ObjectOpenHashMap<Entity, Seen> seen = new Reference2ObjectOpenHashMap<>();
    }

    /**
     * Keeps an eye on {@code entity}'s riding while somebody listens, from how it rides now: what was so before is
     * not a change (the events that replay tell it themselves). Called before a listener is added: one watched already
     * with a change the tick has yet to tell has it told now, to those listening already, so the one joining starts
     * from how it rides as it joins too — a script would otherwise hear it twice, from its replay and from the tick.
     */
    public static void watch(Entity entity) {
        if (entity.isRemoved()) {
            return;
        }
        ESLevelRuntime runtime = ESLevelRuntime.of(entity.level());
        Watch watch = runtime.riding;
        if (watch == null) {
            runtime.riding = watch = new Watch();
        }
        Seen seen = watch.seen.get(entity);
        if (seen == null) {
            watch.seen.put(entity, new Seen(entity));
            return;
        }
        BodyEvents events = Body.events(entity);
        if (events != null && seen.differs(entity)) {
            tell(entity, seen, events, false);
        }
    }

    /**
     * Tells every watched entity of {@code level} what changed in its riding, after every entity has ticked. One gone
     * or moved to another level is told what changed as it went, then forgotten: a player arriving somewhere is
     * watched there from how it arrives.
     */
    static void tick(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        Watch watch = runtime == null ? null : runtime.riding;
        if (watch == null || watch.seen.isEmpty()) {
            return;
        }
        // over a copy: a listener may start watching another, or stop riding something watched
        List<Map.Entry<Entity, Seen>> entries = null;
        for (Map.Entry<Entity, Seen> entry : watch.seen.entrySet()) {
            Entity entity = entry.getKey();
            if (entry.getValue().differs(entity) || entity.isRemoved() || entity.level() != level) {
                if (entries == null) {
                    entries = new ArrayList<>(2);
                }
                entries.add(Map.entry(entity, entry.getValue()));
            }
        }
        if (entries == null) {
            return;
        }
        for (Map.Entry<Entity, Seen> entry : entries) {
            Entity entity = entry.getKey();
            if (watch.seen.get(entity) != entry.getValue()) {
                continue; // forgotten and watched again by a listener already told this tick
            }
            BodyEvents events = Body.events(entity);
            boolean gone = entity.isRemoved() || entity.level() != level;
            if (gone || events == null || !listens(events)) {
                watch.seen.remove(entity);
            }
            if (events != null) {
                tell(entity, entry.getValue(), events, gone);
            }
        }
    }

    static boolean listens(BodyEvents events) {
        return !events.passengerAdded.isEmpty()
                || !events.passengerRemoved.isEmpty()
                || !events.startedRiding.isEmpty()
                || !events.stoppedRiding.isEmpty()
                || !events.driverChanged.isEmpty();
    }

    /**
     * What changed since {@code seen}, which is brought up to date before anybody is told. One {@code gone} — removed,
     * or moved to another level — is told only that it left everything it had: a player arriving elsewhere is watched
     * there from how it arrives, and told there what it gets on.
     */
    private static void tell(Entity entity, Seen seen, BodyEvents events, boolean gone) {
        List<Entity> before = seen.passengers;
        List<Entity> after = gone ? List.of() : entity.getPassengers();
        Entity wasRiding = seen.vehicle;
        Entity riding = gone ? null : entity.getVehicle();
        Entity wasDriver = seen.driver;
        Entity driver = gone ? null : entity.getControllingPassenger();
        seen.passengers = after;
        seen.vehicle = riding;
        seen.driver = driver;

        if (before != after) {
            for (Entity passenger : before) {
                if (!after.contains(passenger)) {
                    events.passengerRemoved.broadcast(new Passenger(entity, passenger));
                }
            }
        }
        if (wasRiding != riding && wasRiding != null) {
            events.stoppedRiding.broadcast(new Riding(entity, wasRiding));
        }
        if (before != after) {
            for (Entity passenger : after) {
                if (!before.contains(passenger)) {
                    events.passengerAdded.broadcast(new Passenger(entity, passenger));
                }
            }
        }
        if (wasRiding != riding && riding != null) {
            events.startedRiding.broadcast(new Riding(entity, riding));
        }
        if (wasDriver != driver) {
            events.driverChanged.broadcast(new DriverChanged(entity, wasDriver, driver));
        }
    }
}

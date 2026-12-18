package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.EntityRiding;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * One entity's delegates — Unreal's actor-level events (doc 41 §6.1), behind {@link Body}'s {@code onXxx} methods.
 * Made on the first subscription, in the body's attachment, and never written to disk: a listener is a live object,
 * and an entity nobody listens to carries none of this.
 *
 * <p>Public for the code that sends these — the overlap pipeline, {@code HitEvents}, {@code DamageEvents}. Listen
 * through {@link Body}.
 */
public final class BodyEvents {

    /** Entity level: the first pair between this entity and another began. */
    public final MulticastDelegate<Overlap> beginOverlap = new MulticastDelegate<>();
    /** Entity level: the last pair between this entity and another ended. */
    public final MulticastDelegate<Overlap> endOverlap = new MulticastDelegate<>();
    /** Volume level, for every volume this entity carries. */
    public final MulticastDelegate<Overlap> componentBeginOverlap = new MulticastDelegate<>();

    public final MulticastDelegate<Overlap> componentEndOverlap = new MulticastDelegate<>();
    /** This entity's attacks found something. */
    public final MulticastDelegate<Hit> hit = new MulticastDelegate<>();
    /** Somebody's attack found this entity. */
    public final MulticastDelegate<Hit> takeHit = new MulticastDelegate<>();

    public final MulticastDelegate<DamageEvents.Incoming> damageIncoming = new MulticastDelegate<>();
    /** Damage that landed somewhere — Unreal's {@code OnTakePointDamage}. */
    public final MulticastDelegate<DamageEvents.Info> pointDamage = new MulticastDelegate<>();
    /** A blast's — Unreal's {@code OnTakeRadialDamage}. */
    public final MulticastDelegate<DamageEvents.Info> radialDamage = new MulticastDelegate<>();

    public final MulticastDelegate<DamageEvents.Info> anyDamage = new MulticastDelegate<>();
    /** Damage this entity dealt — Unreal's {@code InstigatedAnyDamage}, which it sends to the controller. */
    public final MulticastDelegate<DamageEvents.Info> instigatedAnyDamage = new MulticastDelegate<>();

    /** This entity left play ({@link EntityLifecycle#ON_END_PLAY}). */
    public final MulticastDelegate<EntityLifecycle.EndPlay> endPlay = new MulticastDelegate<>();

    public final MulticastDelegate<EntityLifecycle.Destroyed> destroyed = new MulticastDelegate<>();
    public final MulticastDelegate<EntityLifecycle.MountBuilt> mountBuilt = new MulticastDelegate<>();
    public final MulticastDelegate<EntityLifecycle.MountReleased> mountReleased = new MulticastDelegate<>();
    public final MulticastDelegate<EntityLifecycle.MountChanged> mountChanged = new MulticastDelegate<>();

    /** Riding ({@link EntityRiding}): this entity as the vehicle. */
    public final MulticastDelegate<EntityRiding.Passenger> passengerAdded = new MulticastDelegate<>();

    public final MulticastDelegate<EntityRiding.Passenger> passengerRemoved = new MulticastDelegate<>();
    public final MulticastDelegate<EntityRiding.DriverChanged> driverChanged = new MulticastDelegate<>();
    /** This entity as the rider. */
    public final MulticastDelegate<EntityRiding.Riding> startedRiding = new MulticastDelegate<>();

    public final MulticastDelegate<EntityRiding.Riding> stoppedRiding = new MulticastDelegate<>();

    /** Whether {@link #endPlay} has been told: an entity ends once, whichever way is first to say so. */
    public boolean endPlayTold;

    /**
     * Posts one of ours to the NeoForge bus, as isolated as the delegates are. NeoForge's {@code EventBus.post} logs a
     * listener that threw and then rethrows it: unguarded, another mod's bug would abort the rest of a delivery — a
     * window's effect never landing on a body it already counted as hit, a zombie's melee crashing inside
     * {@code hurt()}.
     */
    public static void post(Event event) {
        try {
            NeoForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] a listener threw on {}", event, e);
        }
    }
}

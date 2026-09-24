package com.lowdragmc.entitystudio.runtime.combat;

import net.neoforged.bus.api.Event;

/**
 * <b>Every arrival of damage, on the NeoForge bus</b>, as {@link DamageEvents} reads it — with what
 * produced it ({@link DamageEvents.Info#origin()}) and the attack behind it
 * ({@link DamageEvents.Info#hit()}), which Minecraft's own {@code LivingIncomingDamageEvent} /
 * {@code LivingDamageEvent.Post} do not carry. For an addon or a debug overlay; one body's damage is
 * subscribed on the body ({@code Body#onAnyDamage}). Server only.
 */
public abstract class EsDamageEvent extends Event {

    /** Before it happens; refuse it with {@link DamageEvents.Incoming#cancel()}. */
    public static final class Incoming extends EsDamageEvent {
        private final DamageEvents.Incoming incoming;

        public Incoming(DamageEvents.Incoming incoming) {
            this.incoming = incoming;
        }

        public DamageEvents.Incoming incoming() {
            return incoming;
        }
    }

    /** After, when the health bar already says it. */
    public static final class Post extends EsDamageEvent {
        private final DamageEvents.Info info;

        public Post(DamageEvents.Info info) {
            this.info = info;
        }

        public DamageEvents.Info info() {
            return info;
        }
    }
}

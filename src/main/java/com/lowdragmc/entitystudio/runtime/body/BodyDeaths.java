package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * A body's death, told to what is on it (doc 52 §4.18.7): each {@link BodyDeath} on the dying body hears it — those
 * that react first, then those that let the body go ({@link BodyDeath.Phase}) — and any one of them may keep the dead body in
 * the world a while: Minecraft takes it away a second after it died ({@code LivingEntity.tickDeath}), which a death animation
 * outlasts.
 *
 * <p>At most {@link #MAX_HOLD_TICKS} past that second: a death ability that never ends must not leave a body behind for
 * good. Only {@code tickDeath} as {@code LivingEntity} has it is held — a body that writes its own (the ender dragon's) dies
 * its own way. A part that throws is said once and gone past: the others are told all the same.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class BodyDeaths {

    /** How long past Minecraft's second a dead body may be held, at most: 30 s. */
    public static final int MAX_HOLD_TICKS = 600;
    /** Minecraft's: a dead body is taken away on the tick its {@code deathTime} reaches this. */
    private static final int VANILLA_DEATH_TICKS = 20;

    /**
     * The bodies told already. Minecraft's {@code die} sends its event before its own once-only check (and a player's
     * has none), so a body that died inside a hit — an effect taking the last of its health from that hit's own events —
     * is sent it again by the hit. A body dies once: a player's respawn is a new one.
     */
    private static final Set<LivingEntity> TOLD = Collections.newSetFromMap(new WeakHashMap<>());

    private BodyDeaths() {}

    /**
     * The last to hear of the death, so that a death another mod refuses — a revive, a second life — is no death here: a
     * refused one never arrives.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity body = event.getEntity();
        if (body.level().isClientSide() || !TOLD.add(body)) {
            return;
        }
        // gathered first, as what one part does on hearing it may change the trees; one switched off or gone by
        // the time its turn comes is not told
        List<BodyDeath> parts = ESEntityRuntime.findAll(body, BodyDeath.class, new ArrayList<>());
        for (BodyDeath.Phase phase : BodyDeath.Phase.values()) {
            for (BodyDeath part : parts) {
                if (part.deathPhase() == phase && !(part instanceof ESComponent component && !component.isActive())) {
                    tell(part, event.getSource());
                }
            }
        }
    }

    private static void tell(BodyDeath part, DamageSource source) {
        try {
            part.onBodyDied(source);
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "body-death-" + part.getClass().getName() + "-"
                            + e.getClass().getName(),
                    e,
                    "{} threw on hearing its body die; the rest were told all the same",
                    part.getClass().getName());
        }
    }

    /**
     * Whether the dead {@code body} stays this tick rather than being taken away — on the server, from the tick Minecraft
     * would take it, while anything on it holds it and for no longer than {@link #MAX_HOLD_TICKS}.
     */
    public static boolean holds(LivingEntity body) {
        if (body.level().isClientSide()
                || body.deathTime < VANILLA_DEATH_TICKS - 1
                || body.deathTime >= VANILLA_DEATH_TICKS - 1 + MAX_HOLD_TICKS) {
            return false;
        }
        for (BodyDeath part : ESEntityRuntime.findAll(body, BodyDeath.class, new ArrayList<>())) {
            try {
                if (part.holdsBody()) {
                    return true;
                }
            } catch (RuntimeException e) {
                WarnOnce.warn(
                        "body-hold-" + part.getClass().getName() + "-"
                                + e.getClass().getName(),
                        e,
                        "{} threw on being asked whether it holds its dead body; taken as no",
                        part.getClass().getName());
            }
        }
        return false;
    }
}
